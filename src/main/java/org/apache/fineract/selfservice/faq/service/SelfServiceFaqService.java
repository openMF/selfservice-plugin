/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.faq.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.apache.fineract.selfservice.faq.data.FaqCatalogData;
import org.apache.fineract.selfservice.faq.data.FaqEventType;
import org.apache.fineract.selfservice.faq.data.FaqItemData;
import org.apache.fineract.selfservice.faq.data.FaqStatsData;
import org.apache.fineract.selfservice.faq.data.FaqStatsData.QuestionUsage;
import org.apache.fineract.template.domain.Template;
import org.apache.fineract.template.domain.TemplateEntity;
import org.apache.fineract.template.domain.TemplateRepository;
import org.apache.fineract.template.domain.TemplateType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Frequently asked questions of the self-service channels, read from the tenant's {@code
 * m_template} rows (see {@link FaqCatalog}), and their anonymous usage statistics.
 */
@Service
@Slf4j
public class SelfServiceFaqService {

  /** Usage events older than this are deleted (at most once a day per tenant and node). */
  static final int RETENTION_DAYS = 400;

  private final TemplateRepository templateRepository;
  private final FaqEventRepository eventRepository;
  private final FaqEventThrottle throttle;
  private final Map<String, LocalDate> lastPurge = new ConcurrentHashMap<>();
  private final Set<String> pendingPurges = ConcurrentHashMap.newKeySet();

  @Autowired
  public SelfServiceFaqService(
      final TemplateRepository templateRepository, final FaqEventRepository eventRepository) {
    this(templateRepository, eventRepository, new FaqEventThrottle());
  }

  SelfServiceFaqService(
      final TemplateRepository templateRepository,
      final FaqEventRepository eventRepository,
      final FaqEventThrottle throttle) {
    this.templateRepository = templateRepository;
    this.eventRepository = eventRepository;
    this.throttle = throttle;
  }

  /** The published questions of {@code channel} in the language of {@code locale}. */
  @Transactional(readOnly = true)
  public FaqCatalogData catalog(final String channel, final String locale) {
    final String language = FaqCatalog.language(locale);
    return new FaqCatalogData(channel, language, items(channel, language));
  }

  private List<FaqItemData> items(final String channel, final String language) {
    // Same storage as the notification templates (entity CLIENT, type SMS): see
    // SelfServiceTemplateService.
    final List<Template> templates =
        templateRepository.findByEntityAndType(TemplateEntity.CLIENT, TemplateType.SMS);
    final List<FaqCatalog.Entry> entries = new ArrayList<>(templates.size());
    for (final Template t : templates) {
      entries.add(new FaqCatalog.Entry(t.getName(), t.getText()));
    }
    return FaqCatalog.build(entries, channel, language);
  }

  /**
   * Records one usage event. Returns false when it was not stored: unknown question, empty search
   * or the user went over the throttle. Never fails the caller's help screen for that.
   *
   * @param faqKey question key ({@code <CHANNEL>_<n>}); required except for searches
   * @param rawQuery what the person typed (searches only); normalized and anonymized here
   */
  @Transactional
  public boolean record(
      final String tenant,
      final Long userId,
      final String channel,
      final FaqEventType type,
      final String faqKey,
      final String rawQuery,
      final Integer resultCount,
      final String locale) {
    Integer number = null;
    String query = null;
    if (type.needsQuestion()) {
      number = publishedNumber(channel, faqKey);
      if (number == null) {
        return false;
      }
    } else {
      query = FaqQueryNormalizer.normalize(rawQuery);
      if (query == null) {
        return false;
      }
    }
    if (!throttle.tryAcquire(tenant, userId)) {
      log.debug("FAQ usage event dropped: user over the throttle");
      return false;
    }
    final LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
    eventRepository.insert(
        channel,
        type,
        number,
        query,
        type == FaqEventType.SEARCH ? resultCount : null,
        FaqCatalog.language(locale),
        now);
    purgeOncePerDay(tenant, now);
    return true;
  }

  /** The number of a published question of {@code channel}, or null. */
  private Integer publishedNumber(final String channel, final String faqKey) {
    if (faqKey == null || !faqKey.startsWith(channel + "_")) {
      return null;
    }
    final String suffix = faqKey.substring(channel.length() + 1);
    if (!suffix.matches("\\d{1,4}")) {
      return null;
    }
    final int number = Integer.parseInt(suffix);
    return items(channel, null).stream().anyMatch(i -> i.getNumber() == number) ? number : null;
  }

  private void purgeOncePerDay(final String tenant, final LocalDateTime now) {
    final LocalDate today = now.toLocalDate();
    if (today.equals(lastPurge.get(tenant)) || !pendingPurges.add(tenant)) {
      return;
    }
    boolean releaseOnCompletion = false;
    try {
      if (today.equals(lastPurge.get(tenant))) {
        return;
      }
      final int removed = eventRepository.deleteOlderThan(now.minusDays(RETENTION_DAYS));
      // The delete participates in the caller's transaction. A failed or rolled-back purge must
      // remain eligible for retry on the next event.
      if (TransactionSynchronizationManager.isSynchronizationActive()) {
        TransactionSynchronizationManager.registerSynchronization(
            new TransactionSynchronization() {
              @Override
              public void afterCommit() {
                markPurged(tenant, today);
              }

              @Override
              public void afterCompletion(final int status) {
                pendingPurges.remove(tenant);
              }
            });
        releaseOnCompletion = true;
      } else {
        markPurged(tenant, today);
      }
      if (removed > 0) {
        log.info("Removed {} FAQ usage events older than {} days", removed, RETENTION_DAYS);
      }
    } finally {
      if (!releaseOnCompletion) {
        pendingPurges.remove(tenant);
      }
    }
  }

  private void markPurged(final String tenant, final LocalDate day) {
    lastPurge.merge(tenant, day, (previous, next) -> previous.isAfter(next) ? previous : next);
  }

  /**
   * Usage of {@code channel} in the last {@code days} days (UTC), top {@code limit} of each list.
   */
  @Transactional(readOnly = true)
  public FaqStatsData stats(final String channel, final int days, final int limit) {
    final LocalDateTime from = LocalDateTime.now(ZoneOffset.UTC).minusDays(days);
    final Map<Integer, FaqItemData> published =
        items(channel, null).stream()
            .collect(Collectors.toMap(FaqItemData::getNumber, Function.identity(), (a, b) -> a));
    final List<QuestionUsage> questions = new ArrayList<>();
    for (final FaqEventRepository.QuestionCounts c :
        eventRepository.questionCounts(channel, from, limit)) {
      final FaqItemData item = published.get(c.number());
      questions.add(
          new QuestionUsage(
              FaqCatalog.key(channel, c.number()),
              c.number(),
              item == null ? null : item.getQuestion(),
              c.views(),
              c.helpful(),
              c.notHelpful()));
    }
    return new FaqStatsData(
        channel,
        days,
        from,
        questions,
        eventRepository.searches(channel, from, limit, false),
        eventRepository.searches(channel, from, limit, true));
  }
}
