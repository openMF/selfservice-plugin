/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.support.service;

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
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.selfservice.activity.domain.ActivityOutcome;
import org.apache.fineract.selfservice.activity.domain.ActivityType;
import org.apache.fineract.selfservice.activity.service.ActivityLogService;
import org.apache.fineract.selfservice.support.domain.SupportDelivery.Target;
import org.apache.fineract.selfservice.support.domain.SupportFolio;
import org.apache.fineract.selfservice.support.domain.SupportRequest;
import org.apache.fineract.selfservice.support.domain.SupportTopic;
import org.apache.fineract.selfservice.support.exception.SupportException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Receives a request: stores it with its folio, writes it in the activity history of the person and
 * leaves the e-mails and the CRM event ready to go. The answer does not wait for them.
 */
@Service
@RequiredArgsConstructor
public class SupportRequestService {

  private static final Duration RATE_WINDOW = Duration.ofHours(1);
  private static final int FOLIO_TRIES = 3;

  private final RandomGenerator random = new SecureRandom();

  private final SupportRequestRepository repository;
  private final SupportSettingsProvider settingsProvider;
  private final SupportDeliveryService deliveryService;
  private final ActivityLogService activityLogService;
  private final TransactionDateUtil transactionDateUtil;
  private final TransactionTemplate transactionTemplate;

  /** The id of the request just stored, or the earlier request with the same request id. */
  private record Stored(Long id, SupportRequest earlier) {}

  /** What the person wrote, already validated. */
  public record Draft(
      String requestId,
      SupportTopic topic,
      String channel,
      String language,
      String subject,
      String message) {}

  /**
   * @return the stored request; the first one when {@code requestId} was already used, so a client
   *     that did not get the answer can safely send it again
   */
  public SupportRequest submit(
      final Long userId,
      final Long clientId,
      final SupportRequest.Contact contact,
      final Draft draft) {
    final Optional<SupportRequest> repeated = repository.findByRequestId(userId, draft.requestId());
    if (repeated.isPresent()) {
      return repeated.get();
    }
    final SupportSettings settings = settingsProvider.current();
    if (settings.emailOf(draft.topic()).isEmpty()) {
      throw SupportException.unavailable();
    }
    // Whole seconds: MySQL rounds a DATETIME, and a first attempt in the future would not be due.
    final LocalDateTime utc = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS);

    final Set<Target> targets = EnumSet.of(Target.AREA_EMAIL);
    if (settings.acknowledgeCustomer() && contact.email() != null) {
      targets.add(Target.CUSTOMER_EMAIL);
    }
    if (settings.crm().isPresent()) {
      targets.add(Target.CRM);
    }

    for (int i = 1; ; i++) {
      final SupportRequest request = build(userId, clientId, contact, draft, utc);
      try {
        final Stored stored = store(request, targets, settings.maxPerHour());
        if (stored.earlier() != null) {
          return stored.earlier();
        }
        activityLogService.record(
            ActivityType.SUPPORT_REQUEST_SENT,
            ActivityOutcome.SUCCESS,
            userId,
            clientId,
            Map.of("folio", request.folio(), "topic", request.topic().name()));
        deliveryService.deliverSoon(stored.id());
        return request;
      } catch (DuplicateKeyException e) {
        // Very unlikely: the folio was taken.
        if (i >= FOLIO_TRIES) {
          throw e;
        }
      }
    }
  }

  /** Looks, counts and stores in one step, also when requests of the user arrive at once. */
  private Stored store(
      final SupportRequest request, final Set<Target> targets, final int maxPerHour) {
    final Long userId = request.userId();
    return transactionTemplate.execute(
        status -> {
          repository.lockUser(userId);
          final Optional<SupportRequest> earlier =
              repository.findByRequestId(userId, request.requestId());
          if (earlier.isPresent()) {
            return new Stored(null, earlier.get());
          }
          if (repository.countSince(userId, request.createdAtUtc().minus(RATE_WINDOW))
              >= maxPerHour) {
            throw SupportException.rateLimited(RATE_WINDOW.toSeconds());
          }
          return new Stored(repository.insert(request, targets), null);
        });
  }

  /** A request of the user by its folio. */
  public SupportRequest find(final Long userId, final String folio) {
    return Optional.ofNullable(folio)
        .filter(SupportFolio::isValid)
        .flatMap(valid -> repository.findByFolio(userId, valid))
        .filter(request -> request.topic() != SupportTopic.CHAT)
        .orElseThrow(SupportException::notFound);
  }

  public boolean isDelivered(final SupportRequest request) {
    return repository.isDelivered(request.id());
  }

  private SupportRequest build(
      final Long userId,
      final Long clientId,
      final SupportRequest.Contact contact,
      final Draft draft,
      final LocalDateTime utc) {
    final LocalDateTime tenantNow =
        transactionDateUtil.getCurrentTenantLocalDateTime().truncatedTo(ChronoUnit.SECONDS);
    return new SupportRequest(
        null,
        SupportFolio.next(draft.topic(), tenantNow.toLocalDate(), random),
        draft.requestId(),
        userId,
        clientId,
        draft.topic(),
        draft.channel(),
        draft.language(),
        draft.subject(),
        draft.message(),
        contact,
        tenantNow,
        utc);
  }
}
