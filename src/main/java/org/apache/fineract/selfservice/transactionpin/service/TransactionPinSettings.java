/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.service;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;

/**
 * Tenant policy of the transaction PIN (FR-08), read from the external service {@value
 * #SERVICE_NAME}. Every value has a safe default; out-of-range values are clamped, never trusted.
 *
 * @param enabled the feature switch (off by default)
 * @param protectedActions operations that need the PIN (transfers by default)
 * @param maxAttempts wrong PINs before the temporary lock (per user, survives challenges)
 * @param lockoutSeconds length of the temporary lock
 * @param challengeTtlSeconds life of a PIN challenge
 * @param grantTtlSeconds life of the single-use authorisation issued by a correct PIN
 * @param historySize number of previous PINs that cannot be reused
 * @param additionalFactorThreshold amount from which an SMS/e-mail/authenticator grant is required
 *     on top of the PIN; {@code null} means never
 * @param additionalFactorDailyThreshold total of a user's amounts in one tenant day from which that
 *     grant is required too; {@code null} means never
 * @param postResetRestrictionHours after a recovery, hours during which every protected operation
 *     also needs the additional factor; 0 disables the restriction
 * @param requirePasswordReauthentication enrolling and changing the PIN also need the current
 *     account password (on unless switched off)
 * @param passwordMaxAttempts wrong passwords in a row before the re-authentication locks
 * @param passwordLockoutSeconds how long that lock lasts
 * @param retentionDays how long old challenges and grants are kept (audit trail)
 * @param authenticatorAlways every operation needs the PIN <b>and</b> a code of the authenticator
 *     app, whatever its amount and whatever {@code protectedActions} says; the password change is
 *     included. It applies to every client: the server never trusts what a client says it is
 */
public record TransactionPinSettings(
    boolean enabled,
    Set<StepUpAction> protectedActions,
    int maxAttempts,
    int lockoutSeconds,
    int challengeTtlSeconds,
    int grantTtlSeconds,
    int historySize,
    BigDecimal additionalFactorThreshold,
    BigDecimal additionalFactorDailyThreshold,
    int postResetRestrictionHours,
    boolean requirePasswordReauthentication,
    int passwordMaxAttempts,
    int passwordLockoutSeconds,
    int retentionDays,
    boolean authenticatorAlways) {

  public static final String SERVICE_NAME = "SELF_SERVICE_TRANSACTION_PIN";

  /** Operations that can be authorised with the PIN. Management of the PIN is never one of them. */
  static final Set<StepUpAction> ELIGIBLE_ACTIONS =
      EnumSet.of(
          StepUpAction.TPT_TRANSFER,
          StepUpAction.OWN_TRANSFER,
          StepUpAction.CONFIRM_TRANSFER,
          StepUpAction.APPROVE_SECOND_SIGNATURE,
          StepUpAction.ADD_BENEFICIARY,
          StepUpAction.UPDATE_BENEFICIARY,
          StepUpAction.DELETE_BENEFICIARY,
          StepUpAction.SEND_REMITTANCE,
          StepUpAction.UPDATE_TRANSACTION_PROFILE);

  static final Set<StepUpAction> DEFAULT_PROTECTED_ACTIONS = ELIGIBLE_ACTIONS;

  /** What {@code authenticatorAlways} protects: the eligible operations and the password change. */
  static final Set<StepUpAction> ALWAYS_PROTECTED_ACTIONS = withPasswordChange();

  public TransactionPinSettings {
    protectedActions =
        protectedActions == null || protectedActions.isEmpty()
            ? EnumSet.noneOf(StepUpAction.class)
            : EnumSet.copyOf(protectedActions);
    protectedActions.retainAll(ELIGIBLE_ACTIONS);
    protectedActions =
        authenticatorAlways ? ALWAYS_PROTECTED_ACTIONS : Set.copyOf(protectedActions);
  }

  public static TransactionPinSettings defaults() {
    return fromProperties(Map.of());
  }

  public static TransactionPinSettings fromProperties(final Map<String, String> properties) {
    return new TransactionPinSettings(
        Boolean.parseBoolean(trim(properties.get("enabled"))),
        parseActions(properties.get("protectedActions")),
        clamp(properties.get("maxAttempts"), 5, 3, 10),
        clamp(properties.get("lockoutSeconds"), 1800, 60, 86_400),
        clamp(properties.get("challengeTtlSeconds"), 120, 30, 600),
        clamp(properties.get("grantTtlSeconds"), 60, 15, 300),
        clamp(properties.get("historySize"), 3, 0, 10),
        parseAmount(properties.get("additionalFactorThreshold")),
        parseAmount(properties.get("additionalFactorDailyThreshold")),
        clamp(properties.get("postResetRestrictionHours"), 24, 0, 720),
        !"false".equalsIgnoreCase(trim(properties.get("requirePasswordReauthentication"))),
        clamp(properties.get("passwordMaxAttempts"), 5, 3, 10),
        clamp(properties.get("passwordLockoutSeconds"), 900, 60, 86_400),
        clamp(properties.get("retentionDays"), 30, 1, 365),
        Boolean.parseBoolean(trim(properties.get("authenticatorAlways"))));
  }

  private static Set<StepUpAction> withPasswordChange() {
    final Set<StepUpAction> actions = EnumSet.copyOf(ELIGIBLE_ACTIONS);
    actions.add(StepUpAction.CHANGE_PASSWORD);
    return Set.copyOf(actions);
  }

  /** {@code true} when the feature is on and {@code action} needs the PIN. */
  public boolean requiresPin(final StepUpAction action) {
    return enabled && protectedActions.contains(action);
  }

  /** {@code true} when an amount alone requires the additional factor. */
  public boolean amountNeedsAdditionalFactor(final BigDecimal amount) {
    return additionalFactorThreshold != null
        && amount != null
        && amount.compareTo(additionalFactorThreshold) >= 0;
  }

  /** {@code true} when {@code amount} of {@code action} is added to the user's daily total. */
  public boolean countsTowardsDailyTotal(final StepUpAction action, final BigDecimal amount) {
    return additionalFactorDailyThreshold != null
        && action.movesMoney()
        && amount != null
        && amount.signum() > 0;
  }

  /** {@code true} when the day's total, this operation included, requires the additional factor. */
  public boolean dailyTotalNeedsAdditionalFactor(final BigDecimal total) {
    return additionalFactorDailyThreshold != null
        && total.compareTo(additionalFactorDailyThreshold) >= 0;
  }

  private static String trim(final String value) {
    return value == null ? null : value.trim();
  }

  private static int clamp(final String raw, final int fallback, final int min, final int max) {
    if (raw == null || raw.isBlank()) {
      return fallback;
    }
    final String value = raw.trim();
    if (value.isEmpty()) {
      return fallback;
    }
    final boolean negative = value.charAt(0) == '-';
    final int start = negative || value.charAt(0) == '+' ? 1 : 0;
    if (start == value.length()) {
      return fallback;
    }
    // Saturate while parsing so an oversized integer is clamped just like any other
    // out-of-range value. Continue validating digits after saturation.
    final long bound = Math.max(Math.abs((long) min), Math.abs((long) max));
    long magnitude = 0;
    for (int i = start; i < value.length(); i++) {
      final int digit = Character.digit(value.charAt(i), 10);
      if (digit < 0) {
        return fallback;
      }
      magnitude = Math.min(bound, magnitude * 10 + digit);
    }
    final long parsed = negative ? -magnitude : magnitude;
    return (int) Math.max(min, Math.min(max, parsed));
  }

  private static BigDecimal parseAmount(final String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    try {
      final BigDecimal value = new BigDecimal(raw.trim());
      return value.signum() < 0 ? null : value;
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private static Set<StepUpAction> parseActions(final String raw) {
    if (raw == null) {
      return DEFAULT_PROTECTED_ACTIONS;
    }
    final Set<StepUpAction> result = EnumSet.noneOf(StepUpAction.class);
    Arrays.stream(raw.split(","))
        .map(String::trim)
        .filter(s -> !s.isEmpty())
        .forEach(
            name -> {
              try {
                result.add(StepUpAction.valueOf(name.toUpperCase(Locale.ROOT)));
              } catch (IllegalArgumentException ignored) {
                // unknown names are ignored
              }
            });
    return result;
  }
}
