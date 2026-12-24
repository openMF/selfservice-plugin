/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.chat.service;

import java.io.IOException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.random.RandomGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.selfservice.activity.domain.ActivityOutcome;
import org.apache.fineract.selfservice.activity.domain.ActivityType;
import org.apache.fineract.selfservice.activity.service.ActivityLogService;
import org.apache.fineract.selfservice.chat.domain.ChatConversation;
import org.apache.fineract.selfservice.chat.exception.ChatException;
import org.apache.fineract.selfservice.support.domain.SupportDelivery.Target;
import org.apache.fineract.selfservice.support.domain.SupportFolio;
import org.apache.fineract.selfservice.support.domain.SupportRequest;
import org.apache.fineract.selfservice.support.domain.SupportTopic;
import org.apache.fineract.selfservice.support.service.SupportDeliveryService;
import org.apache.fineract.selfservice.support.service.SupportRequestRepository;
import org.apache.fineract.selfservice.support.service.SupportSettingsProvider;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Starts the chats of the users: opens the conversation in Chatwoot, gives it a folio, writes it in
 * the activity history and leaves its event ready for the CRM, with the retries of the contact
 * requests.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ChatService {

  private static final Duration RATE_WINDOW = Duration.ofHours(1);

  private final RandomGenerator random = new SecureRandom();

  private final ChatwootClient chatwoot;
  private final ChatConversationRepository conversations;
  private final ChatSettingsProvider settingsProvider;
  private final SupportRequestRepository requests;
  private final SupportSettingsProvider supportSettingsProvider;
  private final SupportDeliveryService deliveryService;
  private final ActivityLogService activityLogService;
  private final TransactionDateUtil transactionDateUtil;
  private final TransactionTemplate transactionTemplate;

  /**
   * @param requestId chosen by the client: repeating it returns the first conversation
   */
  public ChatConversation start(
      final Long userId,
      final Long clientId,
      final SupportRequest.Contact person,
      final String requestId,
      final String channel,
      final String language) {
    final Optional<ChatConversation> repeated = findByRequestId(userId, requestId);
    if (repeated.isPresent()) {
      return repeated.get();
    }
    final ChatSettings settings = settingsProvider.current();
    if (!settings.enabled()) {
      throw ChatException.disabled();
    }
    // Whole seconds: MySQL rounds a DATETIME.
    final LocalDateTime utc = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS);
    if (conversations.countSince(userId, utc.minus(RATE_WINDOW)) >= settings.maxPerHour()) {
      throw ChatException.rateLimited(RATE_WINDOW.toSeconds());
    }
    final LocalDateTime tenantNow =
        transactionDateUtil.getCurrentTenantLocalDateTime().truncatedTo(ChronoUnit.SECONDS);
    final String folio = SupportFolio.next(SupportTopic.CHAT, tenantNow.toLocalDate(), random);
    final ChatwootClient.Opened opened = open(settings, userId, person, folio);

    final SupportRequest request =
        new SupportRequest(
            null,
            folio,
            requestId,
            userId,
            clientId,
            SupportTopic.CHAT,
            channel,
            language,
            SupportTopic.CHAT.label(language),
            "",
            person,
            tenantNow,
            utc);
    final Set<Target> targets =
        supportSettingsProvider.current().crm().isPresent()
            ? EnumSet.of(Target.CRM)
            : EnumSet.noneOf(Target.class);
    final Long id;
    try {
      id =
          transactionTemplate.execute(
              status -> {
                final Long stored = requests.insert(request, targets);
                conversations.insert(
                    stored, settings.inbox(), opened.sourceId(), opened.conversationId());
                return stored;
              });
    } catch (DuplicateKeyException e) {
      // The same request arrived twice at once: the first one wins.
      return findByRequestId(userId, requestId).orElseThrow(() -> e);
    }
    activityLogService.record(
        ActivityType.CHAT_STARTED,
        ActivityOutcome.SUCCESS,
        userId,
        clientId,
        Map.of("folio", folio));
    if (!targets.isEmpty()) {
      deliveryService.deliverSoon(id);
    }
    return new ChatConversation(
        id, folio, settings.inbox(), opened.sourceId(), opened.conversationId(), tenantNow);
  }

  /** The chat to go on with, if the user started one lately. Chatwoot knows if it has ended. */
  public Optional<ChatConversation> latest(final Long userId, final ChatSettings settings) {
    return conversations.findLatest(
        userId, LocalDateTime.now(ZoneOffset.UTC).minusHours(settings.resumeHours()));
  }

  public ChatConversation find(final Long userId, final String folio) {
    return Optional.ofNullable(folio)
        .filter(SupportFolio::isValid)
        .flatMap(valid -> conversations.findByFolio(userId, valid))
        .orElseThrow(ChatException::notFound);
  }

  private Optional<ChatConversation> findByRequestId(final Long userId, final String requestId) {
    return requests
        .findByRequestId(userId, requestId)
        .flatMap(request -> conversations.findByRequest(request.id()));
  }

  private ChatwootClient.Opened open(
      final ChatSettings settings,
      final Long userId,
      final SupportRequest.Contact person,
      final String folio) {
    try {
      final String tenant = ThreadLocalContextUtil.getTenant().getTenantIdentifier();
      return chatwoot.open(settings, "selfservice-" + tenant + "-" + userId, person, folio);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw ChatException.unavailable();
    } catch (IOException e) {
      log.warn("Could not open a chat: {} {}", e.getClass().getSimpleName(), e.getMessage());
      throw ChatException.unavailable();
    }
  }
}
