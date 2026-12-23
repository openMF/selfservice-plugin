/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.exception;

import java.util.Map;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;
import org.apache.fineract.selfservice.stepup.exception.StepUpException;

/**
 * Errors of the transaction PIN and of PIN-based authorisation. Codes are {@code
 * error.msg.selfservice.transaction.pin.*} and {@code
 * error.msg.selfservice.transaction.authorization.*}.
 *
 * <p>It is a {@link StepUpException} on purpose: the same mapper renders it (Fineract error body,
 * {@code Retry-After} on 429) and the {@code noRollbackFor} of the step-up services keeps a counted
 * wrong PIN when the error is thrown. No message or detail ever contains a PIN or a hash.
 */
public final class TransactionPinException extends StepUpException {

  public static final String PIN_PREFIX = "error.msg.selfservice.transaction.pin.";
  public static final String AUTHORIZATION_PREFIX =
      "error.msg.selfservice.transaction.authorization.";

  private TransactionPinException(
      final String code,
      final int status,
      final String message,
      final Map<String, Object> details) {
    super(details, code, status, message);
  }

  private static TransactionPinException pin(
      final String suffix, final int status, final String message, final Object... details) {
    return new TransactionPinException(PIN_PREFIX + suffix, status, message, details(details));
  }

  // 409 -----------------------------------------------------------------------------------------

  public static TransactionPinException notEnrolled() {
    return pin("not.enrolled", 409, "A transaction PIN has not been set up.");
  }

  public static TransactionPinException alreadyEnrolled() {
    return pin("already.enrolled", 409, "A transaction PIN is already set up.");
  }

  public static TransactionPinException resetRequired() {
    return pin("reset.required", 409, "The transaction PIN must be reset before it can be used.");
  }

  public static TransactionPinException pinDisabled() {
    return pin("disabled", 409, "The transaction PIN is disabled.");
  }

  // 403 -----------------------------------------------------------------------------------------

  /** Wrong PIN; the count left is per user and survives new challenges. */
  public static TransactionPinException invalid(final int attemptsRemaining) {
    return pin(
        "invalid",
        403,
        "The transaction PIN is incorrect.",
        "attemptsRemaining",
        attemptsRemaining);
  }

  /** The operation needs an authorization grant (header {@code X-Transaction-Authorization}). */
  public static TransactionPinException authorizationRequired(final StepUpAction action) {
    return new TransactionPinException(
        AUTHORIZATION_PREFIX + "required",
        403,
        "This operation must be authorised with the transaction PIN.",
        details("operationType", action.name(), "header", "X-Transaction-Authorization"));
  }

  /** Unknown, revoked, foreign or otherwise unusable grant or challenge. */
  public static TransactionPinException authorizationInvalid() {
    return new TransactionPinException(
        AUTHORIZATION_PREFIX + "invalid",
        403,
        "The transaction authorization is not valid.",
        details());
  }

  public static TransactionPinException authorizationExpired() {
    return new TransactionPinException(
        AUTHORIZATION_PREFIX + "expired",
        403,
        "The transaction authorization has expired.",
        details());
  }

  /** The grant was already used (replay). */
  public static TransactionPinException authorizationConsumed() {
    return new TransactionPinException(
        AUTHORIZATION_PREFIX + "consumed",
        409,
        "The transaction authorization was already used.",
        details());
  }

  /** The grant was issued for another operation or other operation parameters (tampering). */
  public static TransactionPinException operationMismatch() {
    return new TransactionPinException(
        AUTHORIZATION_PREFIX + "operation.mismatch",
        403,
        "The transaction authorization does not match this operation.",
        details());
  }

  /** The tenant does not require the PIN for this operation. */
  public static TransactionPinException authorizationNotRequired(final StepUpAction action) {
    return new TransactionPinException(
        AUTHORIZATION_PREFIX + "not.required",
        400,
        "This operation does not need a transaction authorization.",
        details("operationType", action.name()));
  }

  /**
   * The amount or a recent recovery requires an additional factor (SMS, e-mail or authenticator) on
   * top of the PIN, sent in {@code X-Step-Up-Second-Token}.
   */
  public static TransactionPinException additionalFactorRequired(
      final StepUpAction action, final String reason) {
    return new TransactionPinException(
        AUTHORIZATION_PREFIX + "additional.factor.required",
        403,
        "This operation requires an additional verification factor.",
        details("operationType", action.name(), "reason", reason));
  }

  // 429 -----------------------------------------------------------------------------------------

  public static TransactionPinException locked(final long retryAfterSeconds) {
    return pin(
        "locked",
        429,
        "The transaction PIN is temporarily locked after too many attempts.",
        "retryAfterSeconds",
        Math.max(1L, retryAfterSeconds));
  }

  /** Wrong account password when enrolling or changing the PIN. */
  public static TransactionPinException passwordInvalid() {
    return pin("password.invalid", 403, "The password is incorrect.");
  }

  /** Too many wrong passwords in a row. */
  public static TransactionPinException passwordLocked(final long retryAfterSeconds) {
    return pin(
        "password.locked",
        429,
        "Too many incorrect passwords. Try again later.",
        "retryAfterSeconds",
        Math.max(1L, retryAfterSeconds));
  }

  // 400 -----------------------------------------------------------------------------------------

  public static TransactionPinException passwordRequired() {
    return pin("password.required", 400, "The account password is required.");
  }

  public static TransactionPinException featureDisabled() {
    return pin("feature.disabled", 400, "The transaction PIN is not enabled.");
  }

  public static TransactionPinException malformed() {
    return pin("format", 400, "The transaction PIN must be exactly 6 digits.");
  }

  public static TransactionPinException confirmationMismatch() {
    return pin("confirmation.mismatch", 400, "The PIN confirmation does not match.");
  }

  public static TransactionPinException weak(final String reason) {
    return pin("weak", 400, "The transaction PIN is too easy to guess.", "reason", reason);
  }

  public static TransactionPinException reused(final int historySize) {
    return pin(
        "reused",
        400,
        "The transaction PIN was used recently. Choose a different one.",
        "historySize",
        historySize);
  }

  public static TransactionPinException sameAsCurrent() {
    return pin("same.as.current", 400, "The new PIN must be different from the current one.");
  }

  // 503 -----------------------------------------------------------------------------------------

  /** The server-side pepper is missing: the PIN fails closed. */
  public static TransactionPinException misconfigured() {
    return pin(
        "misconfigured", 503, "The transaction PIN is temporarily unavailable. Try again later.");
  }
}
