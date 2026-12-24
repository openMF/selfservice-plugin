/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.service;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.apache.fineract.selfservice.support.service.SupportSettings;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileField;

/**
 * Tenant configuration of the transaction profile, read from the external service {@value
 * #SERVICE_NAME}. Off by default. A value that is missing or malformed falls back to the default.
 *
 * @param currency currency of the declared amounts
 * @param maxAmount largest amount the form accepts
 * @param maxCount largest number of operations the form accepts
 * @param maxPerDay updates one client may send in 24 hours
 * @param holdForReview what happens to an update that meets a review rule: {@code true} waits for a
 *     member of staff, {@code false} is applied at once and only marked for the monitoring
 * @param increasePercent review when an amount grows more than this; 0 switches the rule off
 * @param amountThreshold review when a monthly amount reaches this; 0 switches the rule off
 * @param incomeRatio review when the monthly deposits are more than this many times the income; 0
 *     switches the rule off
 * @param frequency review from this update on in 90 days; 0 switches the rule off
 * @param reviewFields fields whose change is always reviewed
 * @param monitoring where the changes are sent, empty when it is off or its address is not usable
 */
public record ProfileSettings(
    boolean enabled,
    String currency,
    BigDecimal maxAmount,
    int maxCount,
    int maxPerDay,
    boolean holdForReview,
    int increasePercent,
    BigDecimal amountThreshold,
    BigDecimal incomeRatio,
    int frequency,
    Set<ProfileField> reviewFields,
    Optional<SupportSettings.Crm> monitoring) {

  public static final String SERVICE_NAME = "SELF_SERVICE_TRANSACTION_PROFILE";

  public static ProfileSettings fromProperties(final Map<String, String> properties) {
    final String currency = text(properties, "currency").toUpperCase(Locale.ROOT);
    return new ProfileSettings(
        Boolean.parseBoolean(text(properties, "enabled")),
        currency.matches("[A-Z]{3}") ? currency : "MXN",
        decimal(properties, "maxAmount", "10000000"),
        number(properties, "maxCount", 500, 1, 99_999),
        number(properties, "maxPerDay", 3, 1, 50),
        !"FLAG".equalsIgnoreCase(text(properties, "reviewMode")),
        number(properties, "reviewIncreasePercent", 100, 0, 100_000),
        decimal(properties, "reviewAmount", "200000"),
        decimal(properties, "reviewIncomeRatio", "3"),
        number(properties, "reviewFrequency", 3, 0, 100),
        fields(text(properties, "reviewFields")),
        monitoring(properties));
  }

  private static Set<ProfileField> fields(final String raw) {
    final Set<ProfileField> fields = EnumSet.noneOf(ProfileField.class);
    Arrays.stream(raw.split(","))
        .map(String::trim)
        .forEach(name -> ProfileField.of(name).ifPresent(fields::add));
    return Set.copyOf(fields);
  }

  private static Optional<SupportSettings.Crm> monitoring(final Map<String, String> properties) {
    if (!Boolean.parseBoolean(text(properties, "syncEnabled"))) {
      return Optional.empty();
    }
    final String header = text(properties, "syncApiKeyHeader");
    return SupportSettings.usableUrl(text(properties, "syncUrl"))
        .map(
            url ->
                new SupportSettings.Crm(
                    url,
                    header.isEmpty() ? "Authorization" : header,
                    text(properties, "syncApiKey"),
                    text(properties, "syncSecret"),
                    true));
  }

  private static String text(final Map<String, String> properties, final String key) {
    final String value = properties.get(key);
    return value == null ? "" : value.trim();
  }

  private static BigDecimal decimal(
      final Map<String, String> properties, final String key, final String fallback) {
    final String raw = text(properties, key);
    return new BigDecimal(raw.matches("\\d{1,12}(\\.\\d{1,2})?") ? raw : fallback);
  }

  private static int number(
      final Map<String, String> properties,
      final String key,
      final int fallback,
      final int min,
      final int max) {
    try {
      final int value = Integer.parseInt(text(properties, key));
      return value < min || value > max ? fallback : value;
    } catch (NumberFormatException e) {
      return fallback;
    }
  }
}
