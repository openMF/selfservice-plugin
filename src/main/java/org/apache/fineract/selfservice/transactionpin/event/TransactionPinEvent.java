/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.event;

import java.time.LocalDateTime;

/**
 * Security event of the transaction PIN (FR-10, SR-07). Carries no PIN, hash, token or secret.
 *
 * @param type what happened
 * @param userId the self-service user
 * @param challengeId the challenge involved, if any
 * @param reason machine-readable reason (for example {@code pin.mismatch}), may be {@code null}
 * @param occurredAt tenant time
 * @param ipAddress client address, may be {@code null}
 */
public record TransactionPinEvent(
    Type type,
    Long userId,
    Long challengeId,
    String reason,
    LocalDateTime occurredAt,
    String ipAddress) {

  /** {@code reason} of a {@link Type#CHANGE_REJECTED} because the current PIN was wrong. */
  public static final String CURRENT_PIN_MISMATCH = "current.pin.mismatch";

  public enum Type {
    ENROLLED,
    ENROLLMENT_REJECTED,
    CHANGED,
    CHANGE_REJECTED,
    RECOVERED,
    RECOVERY_REJECTED,
    VERIFIED,
    VERIFICATION_FAILED,
    LOCKED,
    BLOCKED_WHILE_LOCKED,
    REHASHED,
    ADDITIONAL_FACTOR_REQUIRED,
    UNLOCKED,
    AUTHORIZATION_CHALLENGE_CREATED,
    AUTHORIZATION_CHALLENGE_EXPIRED,
    AUTHORIZATION_GRANTED,
    AUTHORIZATION_CONSUMED,
    AUTHORIZATION_REJECTED,
    PASSWORD_VERIFIED,
    PASSWORD_REJECTED,
    PASSWORD_LOCKED,
    RESET_REQUIRED_BY_STAFF,
    DISABLED_BY_STAFF,
    ENABLED_BY_STAFF
  }
}
