/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.service;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.selfservice.account.service.HeldTransferAmountReader;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;
import org.apache.fineract.selfservice.stepup.exception.StepUpException;
import org.apache.fineract.selfservice.stepup.service.StepUpChallengeService;
import org.apache.fineract.selfservice.stepup.service.StepUpCrypto;
import org.apache.fineract.selfservice.stepup.service.StepUpPayloadHasher;
import org.apache.fineract.selfservice.transactionpin.data.TransactionAuthorizationChallengeData;
import org.apache.fineract.selfservice.transactionpin.data.TransactionAuthorizationResultData;
import org.apache.fineract.selfservice.transactionpin.data.TransactionAuthorizationStatusData;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionAuthorizationChallenge;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionAuthorizationChallengeRepository;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionAuthorizationGrant;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionAuthorizationGrantRepository;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionAuthorizationStatus;
import org.apache.fineract.selfservice.transactionpin.event.TransactionPinEvent;
import org.apache.fineract.selfservice.transactionpin.exception.TransactionPinException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Challenge based authorization of protected operations (FR-04, SR-04).
 *
 * <p>Flow: {@link #createChallenge} binds an operation and the digest of its parameters to the user
 * and session; {@link #verify} checks the PIN (counted per user, see {@link TransactionPinService})
 * and either issues a single-use grant or, when the amount or a recent PIN recovery requires one,
 * asks for an additional SMS, e-mail or authenticator factor ({@link #completeAdditionalFactor});
 * {@link #consume} validates and atomically consumes the grant when the operation is executed.
 *
 * <p>The PIN is only ever passed on to {@link TransactionPinService}; it is never kept, logged or
 * put in an event. All methods that can fail after counting a wrong PIN run with {@code
 * noRollbackFor = StepUpException.class} so the counted failure survives the error.
 */
@Service
@RequiredArgsConstructor
public class TransactionAuthorizationService {

  /** Challenges one user may create per window (anti-flooding). */
  static final int CHALLENGE_RATE_LIMIT = 10;

  static final int CHALLENGE_RATE_WINDOW_SECONDS = 60;

  private static final Gson GSON = new Gson();
  private static final Type DETAILS_TYPE = new TypeToken<Map<String, String>>() {}.getType();
  private static final List<TransactionAuthorizationStatus> OPEN =
      List.of(
          TransactionAuthorizationStatus.PENDING,
          TransactionAuthorizationStatus.AWAITING_ADDITIONAL_FACTOR);

  private final TransactionAuthorizationChallengeRepository challengeRepository;
  private final TransactionAuthorizationGrantRepository grantRepository;
  private final TransactionPinService pinService;
  private final StepUpChallengeService stepUpChallengeService;
  private final HeldTransferAmountReader heldTransferAmountReader;
  private final StepUpCrypto crypto;
  private final TransactionDateUtil transactionDateUtil;
  private final ApplicationEventPublisher eventPublisher;

  // ---------------------------------------------------------------------------------------------
  // Create
  // ---------------------------------------------------------------------------------------------

  @Transactional(noRollbackFor = StepUpException.class)
  public TransactionAuthorizationChallengeData createChallenge(
      final Long userId,
      final String sessionHash,
      final StepUpAction operation,
      final Map<String, String> payloadValues,
      final Map<String, String> details,
      final String ipAddress) {
    if (!pinService.requiresPin(operation)) {
      throw TransactionPinException.authorizationNotRequired(operation);
    }
    pinService.requireUsable(userId);
    final TransactionPinSettings settings = pinService.settings();
    if (settings.authenticatorAlways()) {
      // Say it before asking for the PIN: without the app the operation can never be completed.
      stepUpChallengeService.requireAuthenticator(userId);
    }
    final LocalDateTime now = now();
    if (challengeRepository.countCreatedSince(
            userId, now.minusSeconds(CHALLENGE_RATE_WINDOW_SECONDS))
        >= CHALLENGE_RATE_LIMIT) {
      throw StepUpException.rateLimited(CHALLENGE_RATE_WINDOW_SECONDS);
    }
    // Only one open challenge per operation: a new one replaces the previous.
    for (final TransactionAuthorizationChallenge previous :
        challengeRepository.findByUserAndStatusIn(userId, OPEN)) {
      if (previous.getOperation() == operation) {
        previous.supersede();
      }
    }
    final TransactionAuthorizationChallenge challenge =
        TransactionAuthorizationChallenge.issue(
            UUID.randomUUID().toString(),
            userId,
            sessionHash,
            operation,
            StepUpPayloadHasher.hash(operation, payloadValues),
            amountOf(operation, payloadValues, userId),
            settings.maxAttempts(),
            now,
            now.plusSeconds(settings.challengeTtlSeconds()),
            ipAddress,
            details == null || details.isEmpty() ? null : GSON.toJson(details));
    challengeRepository.saveAndFlush(challenge);
    publish(
        TransactionPinEvent.Type.AUTHORIZATION_CHALLENGE_CREATED,
        userId,
        challenge.getId(),
        operation.name(),
        now,
        ipAddress);
    return new TransactionAuthorizationChallengeData(
        challenge.getPublicId(),
        operation.name(),
        List.of("TRANSACTION_PIN"),
        settings.challengeTtlSeconds(),
        challenge.getStatus().name(),
        details == null ? Map.of() : details);
  }

  // ---------------------------------------------------------------------------------------------
  // Status
  // ---------------------------------------------------------------------------------------------

  /**
   * What the owner of a challenge may see. Read-only: a challenge that is open but past its expiry
   * is reported as EXPIRED without being written. Anything that is not the caller's own challenge
   * (unknown id, other user, other session) is answered like an invalid one.
   */
  @Transactional(readOnly = true)
  public TransactionAuthorizationStatusData status(
      final String publicId, final Long userId, final String sessionHash) {
    final TransactionAuthorizationChallenge challenge =
        challengeRepository
            .findOwned(publicId, userId, sessionHash)
            .orElseThrow(TransactionPinException::authorizationInvalid);
    final LocalDateTime now = now();
    final boolean open = challenge.isPending() || challenge.isAwaitingAdditionalFactor();
    final boolean expired = open && challenge.isExpired(now);
    final TransactionAuthorizationStatus shown =
        expired ? TransactionAuthorizationStatus.EXPIRED : challenge.getStatus();
    final int expiresIn =
        open && !expired
            ? (int) Math.max(0, Duration.between(now, challenge.getExpiresAt()).getSeconds())
            : 0;
    return new TransactionAuthorizationStatusData(
        challenge.getPublicId(),
        challenge.getOperation().name(),
        shown.name(),
        expiresIn,
        challenge.attemptsRemaining(),
        shown == TransactionAuthorizationStatus.AWAITING_ADDITIONAL_FACTOR
            ? challenge.getAdditionalFactorReason()
            : null,
        List.of("TRANSACTION_PIN"),
        detailsOf(challenge.getDetailsJson()));
  }

  private static Map<String, String> detailsOf(final String json) {
    if (json == null || json.isBlank()) {
      return Map.of();
    }
    return GSON.fromJson(json, DETAILS_TYPE);
  }

  // ---------------------------------------------------------------------------------------------
  // Verify the PIN
  // ---------------------------------------------------------------------------------------------

  @Transactional(noRollbackFor = StepUpException.class)
  public TransactionAuthorizationResultData verify(
      final String publicId,
      final String pin,
      final Long userId,
      final String sessionHash,
      final String ipAddress) {
    final LocalDateTime now = now();
    final TransactionAuthorizationChallenge challenge = loadOwned(publicId, userId, sessionHash);
    requireOpen(challenge, TransactionAuthorizationStatus.PENDING, now, userId, ipAddress);
    final TransactionPinSettings settings = pinService.settings();

    final TransactionPinService.Verification result =
        pinService.verify(userId, pin, challenge.getId(), ipAddress);
    if (result.outcome() == TransactionPinService.Outcome.LOCKED) {
      throw TransactionPinException.locked(result.retryAfterSeconds());
    }
    if (!result.accepted()) {
      final boolean challengeLocked = challenge.registerFailedAttempt();
      challengeRepository.saveAndFlush(challenge);
      final boolean userLocked = result.failuresRemaining() <= 0;
      publish(
          TransactionPinEvent.Type.AUTHORIZATION_REJECTED,
          userId,
          challenge.getId(),
          userLocked || challengeLocked ? "pin.locked" : "pin.mismatch",
          now,
          ipAddress);
      if (userLocked) {
        throw TransactionPinException.locked(
            result.retryAfterSeconds() > 0
                ? result.retryAfterSeconds()
                : settings.lockoutSeconds());
      }
      if (challengeLocked) {
        throw TransactionPinException.locked(settings.lockoutSeconds());
      }
      throw TransactionPinException.invalid(
          Math.min(challenge.attemptsRemaining(), result.failuresRemaining()));
    }

    final Optional<String> additionalFactor =
        pinService.additionalFactorReason(userId, challenge.getOperation(), challenge.getAmount());
    if (additionalFactor.isPresent()) {
      challenge.markAwaitingAdditionalFactor(
          additionalFactor.get(), now, now.plusSeconds(settings.challengeTtlSeconds()));
      challengeRepository.saveAndFlush(challenge);
      publish(
          TransactionPinEvent.Type.ADDITIONAL_FACTOR_REQUIRED,
          userId,
          challenge.getId(),
          additionalFactor.get(),
          now,
          ipAddress);
      return new TransactionAuthorizationResultData(
          "PENDING_ADDITIONAL_FACTOR",
          null,
          settings.challengeTtlSeconds(),
          additionalFactor.get());
    }
    return issueGrant(challenge, false, settings, now, ipAddress);
  }

  // ---------------------------------------------------------------------------------------------
  // Additional factor (an SMS, e-mail or authenticator step-up grant for the same operation)
  // ---------------------------------------------------------------------------------------------

  @Transactional(noRollbackFor = StepUpException.class)
  public TransactionAuthorizationResultData completeAdditionalFactor(
      final String publicId,
      final String stepUpGrantToken,
      final Long userId,
      final String sessionHash,
      final String ipAddress) {
    final LocalDateTime now = now();
    final TransactionAuthorizationChallenge challenge = loadOwned(publicId, userId, sessionHash);
    requireOpen(
        challenge,
        TransactionAuthorizationStatus.AWAITING_ADDITIONAL_FACTOR,
        now,
        userId,
        ipAddress);
    if (pinService.settings().authenticatorAlways()) {
      stepUpChallengeService.requireAuthenticatorGrant(stepUpGrantToken);
    }
    // The step-up grant must be for the same user, session, operation and parameters.
    stepUpChallengeService.consumeGrant(
        stepUpGrantToken,
        userId,
        sessionHash,
        challenge.getOperation(),
        challenge.getPayloadHash(),
        ipAddress);
    return issueGrant(challenge, true, pinService.settings(), now, ipAddress);
  }

  // ---------------------------------------------------------------------------------------------
  // Consume (when the protected operation runs)
  // ---------------------------------------------------------------------------------------------

  /**
   * Validates and atomically consumes a grant for the REAL operation. Call it inside the
   * operation's transaction so a failed operation gives the grant back.
   *
   * @param payloadHash digest of the real request, never taken from the client
   * @param amount the real amount, {@code null} when the operation moves no money
   */
  @Transactional(noRollbackFor = StepUpException.class)
  public void consume(
      final String grantToken,
      final Long userId,
      final String sessionHash,
      final StepUpAction operation,
      final String payloadHash,
      final BigDecimal amount,
      final String ipAddress) {
    final LocalDateTime now = now();
    final String grantHash = StepUpCrypto.sha256Hex(grantToken);
    final Optional<TransactionAuthorizationGrant> found =
        grantRepository.findByGrantHash(grantHash);

    if (found.isPresent()
        && found.get().isUsableFor(userId, sessionHash, operation, payloadHash, now)) {
      final Optional<String> reason = pinService.additionalFactorReason(userId, operation, amount);
      if (reason.isPresent() && !found.get().isAdditionalFactorVerified()) {
        // The real amount (or a recent recovery) needs a factor this grant never got; not consumed.
        publish(
            TransactionPinEvent.Type.ADDITIONAL_FACTOR_REQUIRED,
            userId,
            found.get().getChallengeId(),
            reason.get(),
            now,
            ipAddress);
        throw TransactionPinException.additionalFactorRequired(operation, reason.get());
      }
    }
    final Optional<Long> version = pinService.currentCredentialVersion(userId);
    final int consumed =
        version.isEmpty()
            ? 0
            : grantRepository.consume(
                grantHash,
                userId,
                sessionHash,
                operation,
                payloadHash,
                version.get(),
                TransactionAuthorizationGrant.Status.ISSUED,
                TransactionAuthorizationGrant.Status.CONSUMED,
                now);
    if (consumed == 1) {
      pinService.recordAuthorizedAmount(userId, operation, amount);
      publish(
          TransactionPinEvent.Type.AUTHORIZATION_CONSUMED,
          userId,
          found.map(TransactionAuthorizationGrant::getChallengeId).orElse(null),
          operation.name(),
          now,
          ipAddress);
      return;
    }
    final TransactionPinException failure =
        diagnose(found, userId, sessionHash, operation, payloadHash, version, now);
    publish(
        TransactionPinEvent.Type.AUTHORIZATION_REJECTED,
        userId,
        found.map(TransactionAuthorizationGrant::getChallengeId).orElse(null),
        failure.getErrorCode().substring(failure.getErrorCode().lastIndexOf("authorization.") + 14),
        now,
        ipAddress);
    throw failure;
  }

  // ---------------------------------------------------------------------------------------------
  // Helpers
  // ---------------------------------------------------------------------------------------------

  private TransactionAuthorizationResultData issueGrant(
      final TransactionAuthorizationChallenge challenge,
      final boolean additionalFactorVerified,
      final TransactionPinSettings settings,
      final LocalDateTime now,
      final String ipAddress) {
    final Long userId = challenge.getAppUserId();
    final long version =
        pinService
            .currentCredentialVersion(userId)
            .orElseThrow(TransactionPinException::notEnrolled);
    final String token = crypto.newGrantToken();
    grantRepository.save(
        TransactionAuthorizationGrant.issue(
            challenge,
            StepUpCrypto.sha256Hex(token),
            version,
            additionalFactorVerified,
            now,
            now.plusSeconds(settings.grantTtlSeconds())));
    challenge.markAuthorized(now);
    challengeRepository.saveAndFlush(challenge);
    publish(
        TransactionPinEvent.Type.AUTHORIZATION_GRANTED,
        userId,
        challenge.getId(),
        challenge.getOperation().name(),
        now,
        ipAddress);
    return new TransactionAuthorizationResultData(
        "AUTHORIZED", token, settings.grantTtlSeconds(), null);
  }

  /** Only the owner (same user and session) can see a challenge; anything else is "invalid". */
  private TransactionAuthorizationChallenge loadOwned(
      final String publicId, final Long userId, final String sessionHash) {
    return challengeRepository
        .findOwnedForUpdate(publicId, userId, sessionHash)
        .orElseThrow(TransactionPinException::authorizationInvalid);
  }

  private void requireOpen(
      final TransactionAuthorizationChallenge challenge,
      final TransactionAuthorizationStatus expected,
      final LocalDateTime now,
      final Long userId,
      final String ipAddress) {
    if (challenge.getStatus() == TransactionAuthorizationStatus.LOCKED) {
      throw TransactionPinException.locked(pinService.settings().lockoutSeconds());
    }
    if (challenge.getStatus() != expected) {
      throw TransactionPinException.authorizationInvalid();
    }
    if (challenge.isExpired(now)) {
      challenge.markExpired();
      challengeRepository.saveAndFlush(challenge);
      publish(
          TransactionPinEvent.Type.AUTHORIZATION_CHALLENGE_EXPIRED,
          userId,
          challenge.getId(),
          null,
          now,
          ipAddress);
      throw TransactionPinException.authorizationExpired();
    }
  }

  private static TransactionPinException diagnose(
      final Optional<TransactionAuthorizationGrant> found,
      final Long userId,
      final String sessionHash,
      final StepUpAction operation,
      final String payloadHash,
      final Optional<Long> version,
      final LocalDateTime now) {
    if (found.isEmpty()) {
      return TransactionPinException.authorizationInvalid();
    }
    final TransactionAuthorizationGrant grant = found.get();
    if (!grant.getAppUserId().equals(userId) || !grant.getSessionHash().equals(sessionHash)) {
      return TransactionPinException.authorizationInvalid();
    }
    if (grant.getStatus() == TransactionAuthorizationGrant.Status.CONSUMED) {
      return TransactionPinException.authorizationConsumed();
    }
    if (grant.getStatus() != TransactionAuthorizationGrant.Status.ISSUED
        || version.isEmpty()
        || version.get() != grant.getCredentialVersion()) {
      return TransactionPinException.authorizationInvalid();
    }
    if (grant.getOperation() != operation || !grant.getPayloadHash().equals(payloadHash)) {
      return TransactionPinException.operationMismatch();
    }
    if (!grant.getExpiresAt().isAfter(now)) {
      return TransactionPinException.authorizationExpired();
    }
    return TransactionPinException.authorizationInvalid();
  }

  /** The amount the client declared or, for a second signature, that of the held transfer. */
  private BigDecimal amountOf(
      final StepUpAction operation, final Map<String, String> payloadValues, final Long userId) {
    if (operation == StepUpAction.APPROVE_SECOND_SIGNATURE) {
      return heldTransferAmount(payloadValues, userId);
    }
    final String raw = payloadValues == null ? null : payloadValues.get(operation.amountField());
    if (raw == null || raw.isBlank()) {
      return null;
    }
    try {
      return new BigDecimal(raw.trim());
    } catch (NumberFormatException e) {
      return null;
    }
  }

  /** Reads the id as the payload digest does, so "5.0" is approval 5 here too. */
  private BigDecimal heldTransferAmount(
      final Map<String, String> payloadValues, final Long userId) {
    try {
      return heldTransferAmountReader
          .amountFor(
              new BigDecimal(payloadValues.get("approvalId").trim()).longValueExact(), userId)
          .orElse(null);
    } catch (ArithmeticException | NumberFormatException e) {
      return null;
    }
  }

  private LocalDateTime now() {
    return transactionDateUtil.getCurrentTenantLocalDateTime();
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
