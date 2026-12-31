/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.stepup.service;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;
import org.apache.fineract.selfservice.stepup.domain.StepUpChannel;

/**
 * Immutable per-tenant step-up configuration (see {@link StepUpSettingsProvider}).
 *
 * <p>Parsing is lenient but safe: a missing, malformed or out-of-range value falls back to the
 * default, so a typo can never silently weaken a limit below the allowed bounds. {@code enabled}
 * defaults to {@code false}, which keeps existing deployments behaving exactly as before.
 *
 * <p>{@code invalidateSessionsOnPasswordChange} defaults to {@code true}: a password change or
 * reset must revoke the tokens issued with the old password even when step-up is not configured. A
 * tenant can still opt out explicitly with {@code false}.
 */
public record StepUpSettings(
    boolean enabled,
    int otpLength,
    int otpTtlSeconds,
    int maxAttempts,
    int lockoutSeconds,
    int resendCooldownSeconds,
    int maxResends,
    int grantTtlSeconds,
    Set<StepUpAction> protectedActions,
    Set<StepUpChannel> channels,
    int challengeRateLimit,
    int challengeRateWindowSeconds,
    int retentionDays,
    boolean invalidateSessionsOnPasswordChange,
    String hmacSecret,
    boolean totpEnabled,
    String totpEncryptionKey,
    String totpIssuer,
    int totpWindowSteps,
    int totpMaxFailures,
    int totpLockoutSeconds,
    int recoveryCodeCount,
    boolean totpExclusive) {

  public static final String SERVICE_NAME = "SELF_SERVICE_STEP_UP";

  /** Tenant property that holds the key used to hash the OTPs of this tenant. */
  public static final String HMAC_SECRET_PROPERTY = "hmacSecret";

  /** Tenant property that holds the key protecting the authenticator secrets of this tenant. */
  public static final String TOTP_KEY_PROPERTY = "totpEncryptionKey";

  static final String DEFAULT_TOTP_ISSUER = "Mifos";
  static final int MAX_TOTP_ISSUER_LENGTH = 40;

  static final Set<StepUpAction> DEFAULT_PROTECTED_ACTIONS =
      EnumSet.of(
          StepUpAction.TPT_TRANSFER,
          StepUpAction.CONFIRM_TRANSFER,
          StepUpAction.CHANGE_PASSWORD,
          StepUpAction.MANAGE_AUTHENTICATOR);

  /**
   * Defaults used when nothing is configured: step-up is OFF, but a password change still revokes
   * the user's sessions.
   */
  public static StepUpSettings defaults() {
    return fromProperties(Map.of());
  }

  /**
   * {@code true} if step-up is on AND this action is in the protected list. Changing the
   * authenticator is protected whenever the authenticator is on, whatever the list says: a tenant
   * that saved its own list before the feature existed must not get an unprotected way to pair a
   * stranger's phone.
   */
  public boolean isProtected(final StepUpAction action) {
    if (!enabled) {
      return false;
    }
    return protectedActions.contains(action)
        || (action == StepUpAction.MANAGE_AUTHENTICATOR && totpEnabled);
  }

  /**
   * {@code true} when the tenant allows the channel. SMS and e-mail follow the {@code channels}
   * list. The authenticator follows its own switch ({@link #totpEnabled}) and not that list: the
   * list was seeded as {@code SMS,EMAIL} for every tenant long before the authenticator existed, so
   * requiring it there would make the switch do nothing, and an unset list means "all channels",
   * which would switch the authenticator on for tenants that never asked for it.
   */
  public boolean isChannelAllowed(final StepUpChannel channel) {
    if (channel == StepUpChannel.TOTP) {
      return totpEnabled;
    }
    return channels.contains(channel);
  }

  /** {@code true} when step-up is on AND the tenant switched the authenticator on. */
  public boolean totpAvailable() {
    return enabled && totpEnabled;
  }

  /** Builds settings from the raw key/value properties of the external service. */
  public static StepUpSettings fromProperties(final Map<String, String> properties) {
    final boolean enabled = parseBoolean(properties.get("enabled"), false);
    return new StepUpSettings(
        enabled,
        parseInt(properties.get("otpLength"), 6, 4, 8),
        parseInt(properties.get("otpTtlSeconds"), 300, 60, 900),
        parseInt(properties.get("maxAttempts"), 5, 1, 10),
        parseInt(properties.get("lockoutSeconds"), 900, 60, 86_400),
        parseInt(properties.get("resendCooldownSeconds"), 60, 10, 600),
        parseInt(properties.get("maxResends"), 3, 0, 10),
        parseInt(properties.get("grantTtlSeconds"), 120, 30, 600),
        parseActions(properties.get("protectedActions")),
        parseChannels(properties.get("channels")),
        parseInt(properties.get("challengeRateLimit"), 5, 1, 50),
        parseInt(properties.get("challengeRateWindowSeconds"), 900, 60, 86_400),
        parseInt(properties.get("retentionDays"), 30, 1, 365),
        parseBoolean(properties.get("invalidateSessionsOnPasswordChange"), true),
        blankToNull(properties.get(HMAC_SECRET_PROPERTY)),
        parseBoolean(properties.get("totpEnabled"), false),
        blankToNull(properties.get(TOTP_KEY_PROPERTY)),
        parseIssuer(properties.get("totpIssuer")),
        parseInt(properties.get("totpWindowSteps"), 1, 0, 2),
        parseInt(properties.get("totpMaxFailures"), 5, 1, 10),
        parseInt(properties.get("totpLockoutSeconds"), 900, 60, 86_400),
        parseInt(properties.get("recoveryCodeCount"), 10, 5, 20),
        parseBoolean(properties.get("totpExclusive"), true));
  }

  /** The name the authenticator app shows: no control characters and no colon, at most 40. */
  private static String parseIssuer(final String raw) {
    if (raw == null) {
      return DEFAULT_TOTP_ISSUER;
    }
    final String clean = raw.replaceAll("[\\p{Cntrl}:]", "").trim();
    if (clean.isEmpty()) {
      return DEFAULT_TOTP_ISSUER;
    }
    if (clean.length() <= MAX_TOTP_ISSUER_LENGTH) {
      return clean;
    }
    int end = MAX_TOTP_ISSUER_LENGTH;
    if (Character.isHighSurrogate(clean.charAt(end - 1))
        && Character.isLowSurrogate(clean.charAt(end))) {
      end--;
    }
    return clean.substring(0, end).trim();
  }

  private static String blankToNull(final String raw) {
    return raw == null || raw.isBlank() ? null : raw;
  }

  /** Never prints the HMAC secret. */
  @Override
  public String toString() {
    return "StepUpSettings[enabled="
        + enabled
        + ", otpLength="
        + otpLength
        + ", protectedActions="
        + protectedActions
        + ", channels="
        + channels
        + ", hmacSecret="
        + (hmacSecret == null ? "not set" : "set")
        + ", totpEnabled="
        + totpEnabled
        + ", totpEncryptionKey="
        + (totpEncryptionKey == null ? "not set" : "set")
        + "]";
  }

  private static boolean parseBoolean(final String raw, final boolean fallback) {
    if (raw == null || raw.isBlank()) {
      return fallback;
    }
    return "true".equalsIgnoreCase(raw.trim());
  }

  private static int parseInt(final String raw, final int fallback, final int min, final int max) {
    if (raw == null || raw.isBlank()) {
      return fallback;
    }
    try {
      final int value = Integer.parseInt(raw.trim());
      return value < min || value > max ? fallback : value;
    } catch (NumberFormatException e) {
      return fallback;
    }
  }

  private static Set<StepUpAction> parseActions(final String raw) {
    if (raw == null) {
      return EnumSet.copyOf(DEFAULT_PROTECTED_ACTIONS);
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
                // unknown action names are ignored
              }
            });
    return result;
  }

  private static Set<StepUpChannel> parseChannels(final String raw) {
    if (raw == null || raw.isBlank()) {
      return EnumSet.allOf(StepUpChannel.class);
    }
    final Set<StepUpChannel> result = EnumSet.noneOf(StepUpChannel.class);
    Arrays.stream(raw.split(","))
        .map(String::trim)
        .filter(s -> !s.isEmpty())
        .forEach(
            name -> {
              try {
                result.add(StepUpChannel.valueOf(name.toUpperCase(Locale.ROOT)));
              } catch (IllegalArgumentException ignored) {
                // unknown channel names are ignored
              }
            });
    return result;
  }
}
