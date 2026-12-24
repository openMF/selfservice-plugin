/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.data;

import java.math.BigDecimal;
import java.util.List;

/**
 * {@code GET /v1/self/transaction-pin/status}. Policy values the client needs to drive the UI; the
 * backend enforces all of them regardless of what the client does.
 *
 * @param enabled the tenant switched the PIN on (and step-up is on)
 * @param status {@code NOT_ENROLLED}, {@code ACTIVE}, {@code TEMPORARILY_LOCKED}, {@code
 *     RESET_REQUIRED} or {@code DISABLED}
 * @param pinLength always 6
 * @param maxAttempts wrong PINs before the lock
 * @param attemptsRemaining wrong PINs left before the lock ({@code null} when not enrolled)
 * @param retryAfterSeconds seconds until the lock ends ({@code null} when not locked)
 * @param protectedActions step-up actions that need a PIN challenge
 * @param additionalFactorThreshold amount from which a second (SMS/e-mail/app) grant is also
 *     needed, {@code null} when never
 * @param additionalFactorDailyThreshold total of the day from which that grant is also needed,
 *     {@code null} when never
 * @param dailyAmountAuthorized amount authorized with the PIN today, {@code null} when there is no
 *     daily threshold
 * @param additionalFactorRequiredUntil end of the post-recovery restriction, {@code null} if none
 * @param challengeTtlSeconds life of a PIN challenge
 * @param grantTtlSeconds life of the authorisation from a correct PIN
 * @param enrollAction step-up action to verify before enrolling or changing the PIN
 * @param resetAction step-up action to verify before recovering the PIN
 * @param authenticatorAlways every protected operation also needs a code of the authenticator app
 */
public record TransactionPinStatusData(
    boolean enabled,
    String status,
    int pinLength,
    int maxAttempts,
    Integer attemptsRemaining,
    Long retryAfterSeconds,
    List<String> protectedActions,
    BigDecimal additionalFactorThreshold,
    BigDecimal additionalFactorDailyThreshold,
    BigDecimal dailyAmountAuthorized,
    String additionalFactorRequiredUntil,
    int challengeTtlSeconds,
    int grantTtlSeconds,
    String enrollAction,
    String resetAction,
    boolean authenticatorAlways) {}
