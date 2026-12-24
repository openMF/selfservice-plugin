/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.service;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.random.RandomGenerator;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.selfservice.activity.domain.ActivityOutcome;
import org.apache.fineract.selfservice.activity.domain.ActivityType;
import org.apache.fineract.selfservice.activity.service.ActivityLogService;
import org.apache.fineract.selfservice.support.domain.SupportFolio;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileChange;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileChange.Status;
import org.apache.fineract.selfservice.transactionprofile.domain.TransactionProfile;
import org.apache.fineract.selfservice.transactionprofile.exception.ProfileException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Updates the transaction profile of a client: checks it, asks for the authorization, keeps the
 * previous and the new values, puts the new ones in force (or leaves them for a review) and has the
 * monitoring told.
 */
@Service
@RequiredArgsConstructor
public class ProfileService {

  public static final String FOLIO_PREFIX = "PRF";

  private static final Duration DAY = Duration.ofDays(1);
  private static final Duration QUARTER = Duration.ofDays(90);

  private final RandomGenerator random = new SecureRandom();

  private final ProfileRepository repository;
  private final ProfileCatalogRepository catalogRepository;
  private final ProfileSettingsProvider settingsProvider;
  private final ProfileSyncService syncService;
  private final ActivityLogService activityLogService;
  private final TransactionDateUtil transactionDateUtil;
  private final TransactionTemplate transactionTemplate;

  /** Who sends a declaration, and from where. */
  public record Sender(Long clientId, Long userId, String channel, String ip) {}

  /** Whether this call stored the change, or an earlier one with the same request id did. */
  private record Stored(ProfileChange change, boolean first) {}

  /**
   * @param requestId repeating it returns the first change, so a client that lost the answer can
   *     safely send it again
   * @param authorize checks and uses up the authorization of the person for these exact values, and
   *     says which one it was. It runs last, so a refused update never spends it
   */
  public ProfileChange update(
      final Sender sender,
      final String requestId,
      final TransactionProfile updated,
      final String declarationVersion,
      final Supplier<String> authorize) {
    final ProfileSettings settings = requireEnabled();
    final Stored stored =
        transactionTemplate.execute(
            status -> store(sender, requestId, updated, declarationVersion, settings, authorize));
    if (stored.first()) {
      record(stored.change(), false);
      syncIfOn(settings);
    }
    return stored.change();
  }

  /**
   * Registers what a client declared outside the digital channels, for example when the account was
   * opened. It takes effect at once: whoever registers it already validated it.
   */
  public ProfileChange register(
      final Long clientId,
      final Long staffId,
      final String channel,
      final String requestId,
      final TransactionProfile updated) {
    final ProfileSettings settings = requireEnabled();
    final Stored stored =
        transactionTemplate.execute(
            status -> {
              if (!repository.lockClient(clientId)) {
                throw ProfileException.notFound();
              }
              final Optional<ProfileChange> repeated =
                  repository.findByRequestId(clientId, requestId);
              if (repeated.isPresent()) {
                return new Stored(repeated.get(), false);
              }
              final TransactionProfile previous = checkChange(clientId, updated);
              final ProfileChange change =
                  repository.insert(
                      new ProfileChange(
                          null,
                          folio(),
                          requestId,
                          clientId,
                          null,
                          staffId,
                          channel,
                          Status.APPLIED,
                          previous,
                          updated,
                          List.of(),
                          "STAFF",
                          null,
                          tenantNow(),
                          utcNow(),
                          null),
                      null,
                      settings.monitoring().isPresent());
              apply(change, change.createdAt());
              return new Stored(change, true);
            });
    if (stored.first()) {
      syncIfOn(settings);
    }
    return stored.change();
  }

  /** Approves or rejects a change that was waiting for a review. */
  public ProfileChange decide(
      final String folio, final boolean approve, final Long staffId, final String note) {
    final ProfileChange decided =
        transactionTemplate.execute(
            status -> {
              final ProfileChange change =
                  Optional.ofNullable(folio)
                      .filter(SupportFolio::isValid)
                      .flatMap(repository::findByFolio)
                      .orElseThrow(ProfileException::notFound);
              repository.lockClient(change.clientId());
              final LocalDateTime now = tenantNow();
              final Status outcome = approve ? Status.APPLIED : Status.REJECTED;
              if (!repository.decide(change.id(), outcome, staffId, note, now, utcNow())) {
                throw ProfileException.notPending();
              }
              if (approve) {
                apply(change, now);
              }
              return repository.findById(change.id()).orElseThrow();
            });
    record(decided, true);
    syncIfOn(settingsProvider.current());
    return decided;
  }

  private Stored store(
      final Sender sender,
      final String requestId,
      final TransactionProfile updated,
      final String declarationVersion,
      final ProfileSettings settings,
      final Supplier<String> authorize) {
    final Long clientId = sender.clientId();
    repository.lockClient(clientId);
    final Optional<ProfileChange> repeated = repository.findByRequestId(clientId, requestId);
    if (repeated.isPresent()) {
      return new Stored(repeated.get(), false);
    }
    final TransactionProfile previous = checkChange(clientId, updated);
    final LocalDateTime utc = utcNow();
    if (repository.countSince(clientId, utc.minus(DAY)) >= settings.maxPerDay()) {
      throw ProfileException.rateLimited(DAY.toSeconds());
    }
    final List<String> reasons =
        ProfileReviewRules.evaluate(
            previous,
            updated,
            repository.countSince(clientId, utc.minus(QUARTER)),
            catalogRepository.load(),
            settings);
    final boolean hold = !reasons.isEmpty() && settings.holdForReview();
    final String authentication = authorize.get();
    final ProfileChange change =
        repository.insert(
            new ProfileChange(
                null,
                folio(),
                requestId,
                clientId,
                sender.userId(),
                null,
                sender.channel(),
                hold ? Status.PENDING_REVIEW : Status.APPLIED,
                previous,
                updated,
                reasons,
                authentication,
                declarationVersion,
                tenantNow(),
                utc,
                null),
            sender.ip(),
            settings.monitoring().isPresent());
    if (!hold) {
      apply(change, change.createdAt());
    }
    return new Stored(change, true);
  }

  private void apply(final ProfileChange change, final LocalDateTime tenantNow) {
    repository.apply(
        change, catalogRepository.load().monthlyIncome(change.updated()).orElse(null), tenantNow);
  }

  /** The profile in force; refuses a change while another waits, and one that changes nothing. */
  private TransactionProfile checkChange(final Long clientId, final TransactionProfile updated) {
    repository
        .findPending(clientId)
        .ifPresent(
            pending -> {
              throw ProfileException.pending(pending.folio());
            });
    final TransactionProfile previous =
        repository.findCurrent(clientId).map(ProfileRepository.Current::profile).orElse(null);
    if (updated.equals(previous)) {
      throw ProfileException.unchanged();
    }
    return previous;
  }

  private ProfileSettings requireEnabled() {
    final ProfileSettings settings = settingsProvider.current();
    if (!settings.enabled()) {
      throw ProfileException.disabled();
    }
    return settings;
  }

  private void record(final ProfileChange change, final boolean byStaff) {
    if (change.userId() == null) {
      return;
    }
    final ActivityType type =
        switch (change.status()) {
          case APPLIED -> ActivityType.TRANSACTION_PROFILE_UPDATED;
          case PENDING_REVIEW -> ActivityType.TRANSACTION_PROFILE_IN_REVIEW;
          case REJECTED -> ActivityType.TRANSACTION_PROFILE_REJECTED;
        };
    final Map<String, Object> details = Map.of("folio", change.folio());
    if (byStaff) {
      activityLogService.recordWithoutAddress(
          type, ActivityOutcome.SUCCESS, change.userId(), change.clientId(), details);
    } else {
      activityLogService.record(
          type, ActivityOutcome.SUCCESS, change.userId(), change.clientId(), details);
    }
  }

  private void syncIfOn(final ProfileSettings settings) {
    if (settings.monitoring().isPresent()) {
      syncService.syncSoon();
    }
  }

  private String folio() {
    return SupportFolio.next(FOLIO_PREFIX, tenantNow().toLocalDate(), random);
  }

  // Whole seconds: MySQL rounds a DATETIME.
  private LocalDateTime tenantNow() {
    return transactionDateUtil.getCurrentTenantLocalDateTime().truncatedTo(ChronoUnit.SECONDS);
  }

  private static LocalDateTime utcNow() {
    return LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS);
  }
}
