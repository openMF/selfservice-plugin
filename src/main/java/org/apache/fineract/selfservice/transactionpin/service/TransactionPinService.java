/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;
import org.apache.fineract.selfservice.stepup.exception.StepUpException;
import org.apache.fineract.selfservice.stepup.service.StepUpSettingsProvider;
import org.apache.fineract.selfservice.transactionpin.data.TransactionPinAdminResultData;
import org.apache.fineract.selfservice.transactionpin.data.TransactionPinResultData;
import org.apache.fineract.selfservice.transactionpin.data.TransactionPinStatusData;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionAuthorizationChallenge;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionAuthorizationChallengeRepository;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionAuthorizationGrant;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionAuthorizationGrantRepository;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionAuthorizationStatus;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionPinCredential;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionPinCredentialRepository;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionPinHistory;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionPinHistoryRepository;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionPinStatus;
import org.apache.fineract.selfservice.transactionpin.event.TransactionPinEvent;
import org.apache.fineract.selfservice.transactionpin.exception.TransactionPinException;
import org.apache.fineract.selfservice.transactionpin.security.TransactionPinHasher;
import org.apache.fineract.selfservice.transactionpin.security.TransactionPinStrengthPolicy;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lifecycle of the transaction PIN: enrolment, change, recovery and verification.
 *
 * <p>The PIN is only ever an input: it is hashed or compared and then dropped. It is never
 * persisted in clear, logged, returned, or put into an exception. There is deliberately no method
 * (and no endpoint) that answers "is this PIN correct?" on its own: {@link #verify} is reached only
 * through a step-up challenge that is bound to one operation, and its result is a single-use grant
 * for that operation.
 *
 * <p>The PIN is effective only while step-up is enabled for the tenant: the challenge, the grant
 * and the guard are the step-up framework's.
 */
@Service
@RequiredArgsConstructor
public class TransactionPinService {

  /**
   * Outcome of checking a PIN against the user's credential: {@code LOCKED} means the PIN was
   * already locked and was not checked; a wrong PIN that reaches the limit is {@code REJECTED} with
   * no failures remaining.
   */
  public enum Outcome {
    ACCEPTED,
    REJECTED,
    LOCKED
  }

  /**
   * @param failuresRemaining wrong PINs left (only meaningful when rejected)
   * @param retryAfterSeconds seconds until the lock ends (only meaningful when locked)
   */
  public record Verification(Outcome outcome, int failuresRemaining, long retryAfterSeconds) {
    public boolean accepted() {
      return outcome == Outcome.ACCEPTED;
    }
  }

  private static final List<TransactionAuthorizationStatus> OPEN =
      List.of(
          TransactionAuthorizationStatus.PENDING,
          TransactionAuthorizationStatus.AWAITING_ADDITIONAL_FACTOR);

  private final TransactionPinCredentialRepository credentialRepository;
  private final TransactionPinHistoryRepository historyRepository;
  private final TransactionPinSettingsProvider settingsProvider;
  private final StepUpSettingsProvider stepUpSettingsProvider;
  private final TransactionPinHasher hasher;
  private final TransactionPinBindingResolver bindingResolver;
  private final TransactionAuthorizationChallengeRepository challengeRepository;
  private final TransactionAuthorizationGrantRepository grantRepository;
  private final TransactionDateUtil transactionDateUtil;
  private final ApplicationEventPublisher eventPublisher;

  // ---------------------------------------------------------------------------------------------
  // Policy (used by the step-up challenge service and guard)
  // ---------------------------------------------------------------------------------------------

  /** Current tenant policy. */
  public TransactionPinSettings settings() {
    return settingsProvider.current();
  }

  /** Version of the user's PIN credential; a grant is only valid under the version it had. */
  @Transactional(readOnly = true)
  public Optional<Long> currentCredentialVersion(final Long userId) {
    return credentialRepository
        .findByAppUserId(userId)
        .map(TransactionPinCredential::getCredentialVersion);
  }

  /** {@code true} when step-up and the PIN are both on for the tenant. */
  public boolean isActiveForTenant() {
    return stepUpSettingsProvider.current().enabled() && settings().enabled();
  }

  /** {@code true} when {@code action} must be authorised with a PIN challenge. */
  public boolean requiresPin(final StepUpAction action) {
    return stepUpSettingsProvider.current().enabled() && settings().requiresPin(action);
  }

  /**
   * {@code true} when the PIN makes {@code action} a protected step-up action: the actions that
   * need the PIN, and the management of the PIN itself whenever the PIN is on.
   */
  public boolean protects(final StepUpAction action) {
    if (!isActiveForTenant()) {
      return false;
    }
    return action.managesTransactionPin() || settings().requiresPin(action);
  }

  /**
   * {@code true} when every operation also needs a code of the authenticator app; an SMS or e-mail
   * code is not enough then.
   */
  public boolean requiresAuthenticator() {
    return isActiveForTenant() && settings().authenticatorAlways();
  }

  /**
   * Why an additional (possession) factor is required on top of the PIN, or empty when it is not:
   * {@code authenticator.required} (tenant policy), {@code amount.threshold} (AC-11), {@code
   * amount.daily.threshold} (the day's total with this operation) or {@code recent.recovery}
   * (post-recovery restriction).
   *
   * <p>When the daily total matters the PIN row is locked, so the total cannot change before the
   * caller's transaction ends (see {@link #recordAuthorizedAmount}). The lock comes before any
   * other check: consuming a grant must lock the PIN row before the grant, like a PIN change does,
   * or the two could deadlock.
   */
  @Transactional
  public Optional<String> additionalFactorReason(
      final Long userId, final StepUpAction action, final BigDecimal amount) {
    final TransactionPinSettings settings = settings();
    final boolean countsToday = settings.countsTowardsDailyTotal(action, amount);
    final BigDecimal authorizedToday =
        countsToday
            ? credentialRepository
                .findByAppUserIdForUpdate(userId)
                .map(credential -> credential.dailyAmountOn(now().toLocalDate()))
                .orElse(BigDecimal.ZERO)
            : BigDecimal.ZERO;
    if (settings.authenticatorAlways()) {
      return Optional.of("authenticator.required");
    }
    if (settings.amountNeedsAdditionalFactor(amount)) {
      return Optional.of("amount.threshold");
    }
    if (countsToday && settings.dailyTotalNeedsAdditionalFactor(authorizedToday.add(amount))) {
      return Optional.of("amount.daily.threshold");
    }
    if (settings.postResetRestrictionHours() > 0) {
      final Optional<TransactionPinCredential> credential =
          credentialRepository.findByAppUserId(userId);
      if (credential.isPresent()
          && credential.get().getResetAt() != null
          && credential
              .get()
              .getResetAt()
              .plusHours(settings.postResetRestrictionHours())
              .isAfter(now())) {
        return Optional.of("recent.recovery");
      }
    }
    return Optional.empty();
  }

  /**
   * Adds the real amount of an operation whose authorization was just consumed to the user's daily
   * total. Runs in the caller's transaction: if the operation rolls back, so does the total.
   */
  @Transactional
  public void recordAuthorizedAmount(
      final Long userId, final StepUpAction action, final BigDecimal amount) {
    if (!settings().countsTowardsDailyTotal(action, amount)) {
      return;
    }
    credentialRepository
        .findByAppUserIdForUpdate(userId)
        .ifPresent(
            credential -> {
              credential.addDailyAmount(amount, now().toLocalDate());
              credentialRepository.saveAndFlush(credential);
            });
  }

  /**
   * Refuses to start a PIN challenge when the PIN cannot be used: not enrolled, locked, waiting for
   * a reset, disabled, or the server pepper is missing.
   *
   * <p>It runs inside the caller's transaction, which commits despite a refusal. Without the same
   * {@code noRollbackFor} here that commit fails and the refusal reaches the client as a 500.
   */
  @Transactional(readOnly = true, noRollbackFor = StepUpException.class)
  public void requireUsable(final Long userId) {
    final TransactionPinSettings settings = settings();
    if (!settings.enabled()) {
      throw TransactionPinException.featureDisabled();
    }
    final TransactionPinCredential credential =
        credentialRepository
            .findByAppUserId(userId)
            .orElseThrow(TransactionPinException::notEnrolled);
    final LocalDateTime now = now();
    switch (credential.status(now)) {
      case RESET_REQUIRED -> throw TransactionPinException.resetRequired();
      case DISABLED -> throw TransactionPinException.pinDisabled();
      case TEMPORARILY_LOCKED ->
          throw TransactionPinException.locked(secondsUntil(now, credential.getLockedUntil()));
      default -> {
        // usable
      }
    }
    if (!hasher.hasPepper(credential.getPepperVersion())) {
      throw TransactionPinException.misconfigured();
    }
  }

  // ---------------------------------------------------------------------------------------------
  // Status
  // ---------------------------------------------------------------------------------------------

  @Transactional(readOnly = true)
  public TransactionPinStatusData status(final Long userId) {
    final TransactionPinSettings settings = settings();
    final boolean enabled = stepUpSettingsProvider.current().enabled() && settings.enabled();
    final LocalDateTime now = now();
    final Optional<TransactionPinCredential> credential =
        credentialRepository.findByAppUserId(userId);
    final TransactionPinStatus status =
        credential.map(c -> c.status(now)).orElse(TransactionPinStatus.NOT_ENROLLED);
    final Integer attemptsRemaining =
        credential
            .map(
                c ->
                    c.getLockedUntil() != null && !c.isLocked(now)
                        ? settings.maxAttempts()
                        : c.attemptsRemaining(settings.maxAttempts()))
            .orElse(null);
    final Long retryAfter =
        status == TransactionPinStatus.TEMPORARILY_LOCKED
            ? secondsUntil(now, credential.get().getLockedUntil())
            : null;
    final String restrictedUntil =
        credential
            .map(TransactionPinCredential::getResetAt)
            .filter(r -> settings.postResetRestrictionHours() > 0)
            .map(r -> r.plusHours(settings.postResetRestrictionHours()))
            .filter(until -> until.isAfter(now))
            .map(LocalDateTime::toString)
            .orElse(null);
    return new TransactionPinStatusData(
        enabled,
        status.name(),
        TransactionPinStrengthPolicy.PIN_LENGTH,
        settings.maxAttempts(),
        attemptsRemaining,
        retryAfter,
        enabled
            ? settings.protectedActions().stream().map(Enum::name).sorted().toList()
            : List.of(),
        settings.additionalFactorThreshold(),
        settings.additionalFactorDailyThreshold(),
        settings.additionalFactorDailyThreshold() == null
            ? null
            : credential.map(c -> c.dailyAmountOn(now.toLocalDate())).orElse(BigDecimal.ZERO),
        restrictedUntil,
        settings.challengeTtlSeconds(),
        settings.grantTtlSeconds(),
        StepUpAction.MANAGE_TRANSACTION_PIN.name(),
        StepUpAction.RESET_TRANSACTION_PIN.name(),
        enabled && settings.authenticatorAlways());
  }

  // ---------------------------------------------------------------------------------------------
  // Verify (only through a step-up challenge)
  // ---------------------------------------------------------------------------------------------

  /**
   * Checks a PIN for a step-up challenge. The counter is per user, under a row lock, so concurrent
   * guesses and new challenges can never exceed the limit. A malformed value counts as a wrong PIN
   * (no format oracle).
   *
   * <p>Called from {@code StepUpChallengeService#verify}, which runs with {@code noRollbackFor =
   * StepUpException.class}: the failure saved here survives the exception thrown for it.
   */
  @Transactional(noRollbackFor = StepUpException.class)
  public Verification verify(
      final Long userId, final String pin, final Long challengeId, final String ipAddress) {
    final TransactionPinSettings settings = settings();
    if (!settings.enabled()) {
      throw TransactionPinException.featureDisabled();
    }
    final LocalDateTime now = now();
    final TransactionPinCredential credential =
        credentialRepository
            .findByAppUserIdForUpdate(userId)
            .orElseThrow(TransactionPinException::notEnrolled);
    requireNotBlockedByState(credential);
    final boolean lockEnded = credential.getLockedUntil() != null && !credential.isLocked(now);
    credential.releaseExpiredLock(now);
    if (lockEnded) {
      publish(TransactionPinEvent.Type.UNLOCKED, userId, challengeId, null, now, ipAddress);
    }
    if (credential.isLocked(now)) {
      credentialRepository.saveAndFlush(credential);
      publish(
          TransactionPinEvent.Type.BLOCKED_WHILE_LOCKED, userId, challengeId, null, now, ipAddress);
      return new Verification(Outcome.LOCKED, 0, secondsUntil(now, credential.getLockedUntil()));
    }
    if (!hasher.hasPepper(credential.getPepperVersion())) {
      // Never count a failure the user did not make.
      throw TransactionPinException.misconfigured();
    }

    final String binding = bindingResolver.forUser(userId);
    final boolean correct =
        TransactionPinStrengthPolicy.isWellFormed(pin)
            && hasher.matches(pin, binding, credential.getPinHash(), credential.getPepperVersion());
    if (!correct) {
      final boolean locked =
          credential.registerFailure(now, settings.maxAttempts(), settings.lockoutSeconds());
      credentialRepository.saveAndFlush(credential);
      publish(
          locked ? TransactionPinEvent.Type.LOCKED : TransactionPinEvent.Type.VERIFICATION_FAILED,
          userId,
          challengeId,
          TransactionPinStrengthPolicy.isWellFormed(pin) ? "pin.mismatch" : "pin.malformed",
          now,
          ipAddress);
      // A failure that reaches the limit is still REJECTED (it is counted on the challenge too);
      // LOCKED means the PIN was already locked and nothing was checked.
      return locked
          ? new Verification(Outcome.REJECTED, 0, settings.lockoutSeconds())
          : new Verification(
              Outcome.REJECTED, credential.attemptsRemaining(settings.maxAttempts()), 0);
    }

    credential.registerSuccess();
    if (hasher.needsRehash(credential.getPinHash(), credential.getPepperVersion())
        && hasher.isConfigured()) {
      final TransactionPinHasher.HashedPin upgraded = hasher.hash(pin, binding);
      credential.replaceHash(upgraded.encoded(), upgraded.pepperVersion());
      publish(TransactionPinEvent.Type.REHASHED, userId, challengeId, null, now, ipAddress);
    }
    credentialRepository.saveAndFlush(credential);
    publish(TransactionPinEvent.Type.VERIFIED, userId, challengeId, null, now, ipAddress);
    return new Verification(Outcome.ACCEPTED, settings.maxAttempts(), 0);
  }

  // ---------------------------------------------------------------------------------------------
  // Enrol / change / recover (the caller has consumed the step-up grant first)
  // ---------------------------------------------------------------------------------------------

  /**
   * First PIN of a user (FR-01).
   *
   * @param authorize consumes the {@code MANAGE_TRANSACTION_PIN} grant (SMS, e-mail or
   *     authenticator). It runs inside this transaction after the cheap checks, so a weak PIN never
   *     burns the user's verification code.
   */
  @Transactional
  public TransactionPinResultData enroll(
      final Long userId,
      final String pin,
      final String confirmation,
      final String ipAddress,
      final Runnable authorize) {
    requireEnabledAndConfigured();
    final LocalDateTime now = now();
    validateCandidate(
        userId, pin, confirmation, now, ipAddress, TransactionPinEvent.Type.ENROLLMENT_REJECTED);
    final Optional<TransactionPinCredential> existing =
        credentialRepository.findByAppUserIdForUpdate(userId);
    if (existing.isPresent()) {
      publish(
          TransactionPinEvent.Type.ENROLLMENT_REJECTED,
          userId,
          null,
          "already.enrolled",
          now,
          ipAddress);
      if (existing.get().getState() == TransactionPinCredential.State.RESET_REQUIRED) {
        throw TransactionPinException.resetRequired();
      }
      throw TransactionPinException.alreadyEnrolled();
    }
    authorize.run();

    final TransactionPinHasher.HashedPin hashed = hasher.hash(pin, bindingResolver.forUser(userId));
    final TransactionPinCredential credential =
        TransactionPinCredential.enroll(userId, hashed.encoded(), hashed.pepperVersion(), now);
    try {
      credentialRepository.saveAndFlush(credential);
    } catch (DataIntegrityViolationException e) {
      // Two enrolments raced: there was no row to lock, so the unique constraint decided.
      publish(
          TransactionPinEvent.Type.ENROLLMENT_REJECTED,
          userId,
          null,
          "already.enrolled",
          now,
          ipAddress);
      throw TransactionPinException.alreadyEnrolled();
    }
    publish(TransactionPinEvent.Type.ENROLLED, userId, null, null, now, ipAddress);
    return new TransactionPinResultData(credential.status(now).name(), now.toString());
  }

  /**
   * Change with the current PIN (FR-06). A wrong current PIN counts against the same per-user limit
   * as a transfer, and each try needs a fresh verification code, so this is never a free PIN
   * oracle. Open PIN challenges and grants are cancelled.
   *
   * @param authorize consumes the {@code MANAGE_TRANSACTION_PIN} grant; it runs after the new PIN
   *     passed the format and strength rules and before the current PIN is checked
   */
  @Transactional(noRollbackFor = StepUpException.class)
  public TransactionPinResultData change(
      final Long userId,
      final String currentPin,
      final String newPin,
      final String confirmation,
      final String ipAddress,
      final Runnable authorize) {
    final TransactionPinSettings settings = requireEnabledAndConfigured();
    final LocalDateTime now = now();
    validateCandidate(
        userId, newPin, confirmation, now, ipAddress, TransactionPinEvent.Type.CHANGE_REJECTED);
    TransactionPinCredential credential =
        credentialRepository
            .findByAppUserIdForUpdate(userId)
            .orElseThrow(TransactionPinException::notEnrolled);
    requireNotBlockedByState(credential);
    credential.releaseExpiredLock(now);
    if (credential.isLocked(now)) {
      publish(
          TransactionPinEvent.Type.BLOCKED_WHILE_LOCKED, userId, null, "change", now, ipAddress);
      throw TransactionPinException.locked(secondsUntil(now, credential.getLockedUntil()));
    }
    if (!hasher.hasPepper(credential.getPepperVersion())) {
      throw TransactionPinException.misconfigured();
    }
    authorize.run();
    // Consuming the verification code clears the persistence context. The PIN is loaded again,
    // under
    // the lock this transaction already holds, so both saves below work on its current version.
    credential =
        credentialRepository
            .findByAppUserIdForUpdate(userId)
            .orElseThrow(TransactionPinException::notEnrolled);
    final String binding = bindingResolver.forUser(userId);
    final boolean currentOk =
        TransactionPinStrengthPolicy.isWellFormed(currentPin)
            && hasher.matches(
                currentPin, binding, credential.getPinHash(), credential.getPepperVersion());
    if (!currentOk) {
      final boolean locked =
          credential.registerFailure(now, settings.maxAttempts(), settings.lockoutSeconds());
      credentialRepository.saveAndFlush(credential);
      publish(
          locked ? TransactionPinEvent.Type.LOCKED : TransactionPinEvent.Type.CHANGE_REJECTED,
          userId,
          null,
          TransactionPinEvent.CURRENT_PIN_MISMATCH,
          now,
          ipAddress);
      if (locked) {
        throw TransactionPinException.locked(settings.lockoutSeconds());
      }
      throw TransactionPinException.invalid(credential.attemptsRemaining(settings.maxAttempts()));
    }
    credential.registerSuccess();
    credentialRepository.saveAndFlush(credential);

    if (hasher.matches(newPin, binding, credential.getPinHash(), credential.getPepperVersion())) {
      publish(
          TransactionPinEvent.Type.CHANGE_REJECTED,
          userId,
          null,
          "same.as.current",
          now,
          ipAddress);
      throw TransactionPinException.sameAsCurrent();
    }
    requireNotInHistory(
        userId,
        newPin,
        binding,
        settings,
        now,
        ipAddress,
        TransactionPinEvent.Type.CHANGE_REJECTED);

    replace(credential, newPin, binding, settings, now);
    credential.markChanged(now);
    credentialRepository.saveAndFlush(credential);
    invalidateAuthorizations(userId);
    publish(TransactionPinEvent.Type.CHANGED, userId, null, null, now, ipAddress);
    return new TransactionPinResultData(credential.status(now).name(), now.toString());
  }

  /**
   * Recovery of a forgotten PIN (FR-07). The caller must have consumed a {@code
   * RESET_TRANSACTION_PIN} grant obtained over SMS, e-mail or the authenticator app: the session or
   * the password alone are never enough. Clears the lock, cancels open PIN challenges and grants
   * and starts the post-recovery restriction.
   *
   * @param authorize consumes the {@code RESET_TRANSACTION_PIN} grant, after the cheap checks
   */
  @Transactional(noRollbackFor = StepUpException.class)
  public TransactionPinResultData recover(
      final Long userId,
      final String newPin,
      final String confirmation,
      final String ipAddress,
      final Runnable authorize) {
    final TransactionPinSettings settings = requireEnabledAndConfigured();
    final LocalDateTime now = now();
    validateCandidate(
        userId, newPin, confirmation, now, ipAddress, TransactionPinEvent.Type.RECOVERY_REJECTED);
    final TransactionPinCredential credential =
        credentialRepository
            .findByAppUserIdForUpdate(userId)
            .orElseThrow(TransactionPinException::notEnrolled);
    if (credential.getState() == TransactionPinCredential.State.DISABLED) {
      publish(TransactionPinEvent.Type.RECOVERY_REJECTED, userId, null, "disabled", now, ipAddress);
      throw TransactionPinException.pinDisabled();
    }
    authorize.run();
    final String binding = bindingResolver.forUser(userId);
    if (hasher.hasPepper(credential.getPepperVersion())
        && hasher.matches(
            newPin, binding, credential.getPinHash(), credential.getPepperVersion())) {
      publish(TransactionPinEvent.Type.RECOVERY_REJECTED, userId, null, "reused", now, ipAddress);
      throw TransactionPinException.reused(settings.historySize());
    }
    requireNotInHistory(
        userId,
        newPin,
        binding,
        settings,
        now,
        ipAddress,
        TransactionPinEvent.Type.RECOVERY_REJECTED);

    replace(credential, newPin, binding, settings, now);
    credential.markRecovered(now);
    credentialRepository.saveAndFlush(credential);
    invalidateAuthorizations(userId);
    publish(TransactionPinEvent.Type.RECOVERED, userId, null, null, now, ipAddress);
    return new TransactionPinResultData(credential.status(now).name(), now.toString());
  }

  // ---------------------------------------------------------------------------------------------
  // Staff
  // ---------------------------------------------------------------------------------------------

  /**
   * Changes the state of a user's PIN for a staff member. Every change voids the open challenges
   * and unused grants. It works while the tenant has the PIN switched off, so a compromised PIN can
   * be blocked at any time. The event carries the staff member, never their address.
   *
   * @throws TransactionPinException {@code not.enrolled} without a PIN, or {@code disabled} when a
   *     reset is required of a disabled PIN (enable it first)
   */
  @Transactional
  public TransactionPinAdminResultData administer(
      final Long userId, final TransactionPinAdminCommand command, final Long staffId) {
    final TransactionPinCredential credential =
        credentialRepository
            .findByAppUserIdForUpdate(userId)
            .orElseThrow(TransactionPinException::notEnrolled);
    final LocalDateTime now = now();
    final TransactionPinCredential.State before = credential.getState();
    final boolean changes =
        switch (command) {
          case REQUIRE_RESET -> {
            if (before == TransactionPinCredential.State.DISABLED) {
              throw TransactionPinException.pinDisabled();
            }
            yield before != TransactionPinCredential.State.RESET_REQUIRED;
          }
          case DISABLE -> before != TransactionPinCredential.State.DISABLED;
          case ENABLE -> before == TransactionPinCredential.State.DISABLED;
        };
    if (!changes) {
      return new TransactionPinAdminResultData(credential.status(now).name(), false);
    }
    if (command == TransactionPinAdminCommand.DISABLE) {
      credential.markDisabled();
    } else {
      credential.markResetRequired();
    }
    credentialRepository.saveAndFlush(credential);
    invalidateAuthorizations(userId);
    publish(command.event(), userId, null, "staff." + staffId, now, null);
    return new TransactionPinAdminResultData(credential.status(now).name(), true);
  }

  // ---------------------------------------------------------------------------------------------
  // Helpers
  // ---------------------------------------------------------------------------------------------

  /** The policy, or a refusal when the PIN cannot be set up or changed for this tenant. */
  public TransactionPinSettings requireEnabledAndConfigured() {
    if (!isActiveForTenant()) {
      throw TransactionPinException.featureDisabled();
    }
    if (!hasher.isConfigured()) {
      throw TransactionPinException.misconfigured();
    }
    return settings();
  }

  private static void requireNotBlockedByState(final TransactionPinCredential credential) {
    switch (credential.getState()) {
      case RESET_REQUIRED -> throw TransactionPinException.resetRequired();
      case DISABLED -> throw TransactionPinException.pinDisabled();
      default -> {
        // active
      }
    }
  }

  private void validateCandidate(
      final Long userId,
      final String pin,
      final String confirmation,
      final LocalDateTime now,
      final String ipAddress,
      final TransactionPinEvent.Type rejection) {
    if (!TransactionPinStrengthPolicy.isWellFormed(pin)) {
      publish(rejection, userId, null, "format", now, ipAddress);
      throw TransactionPinException.malformed();
    }
    if (!pin.equals(confirmation)) {
      publish(rejection, userId, null, "confirmation.mismatch", now, ipAddress);
      throw TransactionPinException.confirmationMismatch();
    }
    final Optional<TransactionPinStrengthPolicy.Weakness> weakness =
        TransactionPinStrengthPolicy.check(pin);
    if (weakness.isPresent()) {
      publish(rejection, userId, null, "weak." + weakness.get().code(), now, ipAddress);
      throw TransactionPinException.weak(weakness.get().code());
    }
  }

  private void requireNotInHistory(
      final Long userId,
      final String pin,
      final String binding,
      final TransactionPinSettings settings,
      final LocalDateTime now,
      final String ipAddress,
      final TransactionPinEvent.Type rejection) {
    if (settings.historySize() == 0) {
      return;
    }
    final List<TransactionPinHistory> history =
        historyRepository.findByAppUserIdOrderByCreatedAtDescIdDesc(userId);
    for (int i = 0; i < Math.min(settings.historySize(), history.size()); i++) {
      final TransactionPinHistory previous = history.get(i);
      if (hasher.hasPepper(previous.getPepperVersion())
          && hasher.matches(pin, binding, previous.getPinHash(), previous.getPepperVersion())) {
        publish(rejection, userId, null, "reused", now, ipAddress);
        throw TransactionPinException.reused(settings.historySize());
      }
    }
  }

  /** Moves the current hash into the history (trimmed to its size) and stores the new one. */
  private void replace(
      final TransactionPinCredential credential,
      final String newPin,
      final String binding,
      final TransactionPinSettings settings,
      final LocalDateTime now) {
    final Long userId = credential.getAppUserId();
    if (settings.historySize() > 0) {
      historyRepository.save(
          TransactionPinHistory.of(
              userId, credential.getPinHash(), credential.getPepperVersion(), now));
      final List<TransactionPinHistory> history =
          historyRepository.findByAppUserIdOrderByCreatedAtDescIdDesc(userId);
      if (history.size() > settings.historySize()) {
        historyRepository.deleteAll(
            new ArrayList<>(history.subList(settings.historySize(), history.size())));
      }
    }
    final TransactionPinHasher.HashedPin hashed = hasher.hash(newPin, binding);
    credential.replaceHash(hashed.encoded(), hashed.pepperVersion());
  }

  /** Voids every unused grant and open challenge of the user (PIN changed or recovered). */
  private void invalidateAuthorizations(final Long userId) {
    grantRepository.revokeIssued(
        userId,
        TransactionAuthorizationGrant.Status.ISSUED,
        TransactionAuthorizationGrant.Status.REVOKED);
    final List<TransactionAuthorizationChallenge> open =
        challengeRepository.findByUserAndStatusIn(userId, OPEN);
    for (final TransactionAuthorizationChallenge challenge : open) {
      challenge.supersede();
    }
    if (!open.isEmpty()) {
      challengeRepository.saveAll(open);
    }
  }

  private LocalDateTime now() {
    return transactionDateUtil.getCurrentTenantLocalDateTime();
  }

  private static long secondsUntil(final LocalDateTime from, final LocalDateTime until) {
    if (until == null) {
      return 1L;
    }
    return Math.max(1L, Duration.between(from, until).toSeconds() + 1);
  }

  private void publish(
      final TransactionPinEvent.Type type,
      final Long userId,
      final Long challengeId,
      final String reason,
      final LocalDateTime now,
      final String ipAddress) {
    eventPublisher.publishEvent(
        new TransactionPinEvent(type, userId, challengeId, reason, now, ipAddress));
  }
}
