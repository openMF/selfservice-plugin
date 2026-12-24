/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * The catalogues of the tenant at one moment. The economic activities can be thousands, so they are
 * looked up one by one and never listed.
 */
public final class ProfileCatalog {

  private static final BigDecimal MONTHS = BigDecimal.valueOf(12);

  private final Map<ProfileField, Map<String, ProfileOption>> options = new HashMap<>();
  private final Map<String, Optional<ProfileOption>> activities = new HashMap<>();
  private final Function<String, Optional<ProfileOption>> findActivity;
  private final boolean hasActivities;

  /**
   * @param options every option in the order it is shown, without the economic activities
   * @param findActivity looks for an economic activity by its key
   */
  public ProfileCatalog(
      final List<ProfileOption> options,
      final boolean hasActivities,
      final Function<String, Optional<ProfileOption>> findActivity) {
    options.forEach(
        option ->
            this.options
                .computeIfAbsent(option.field(), field -> new LinkedHashMap<>())
                .put(option.key(), option));
    this.hasActivities = hasActivities;
    this.findActivity = findActivity;
  }

  /** What can be chosen; empty for the economic activities. */
  public List<ProfileOption> active(final ProfileField field) {
    return options.getOrDefault(field, Map.of()).values().stream()
        .filter(ProfileOption::active)
        .toList();
  }

  /**
   * The chosen keys in the order of the catalogue, not in the alphabetical one they are kept in.
   */
  public List<String> inOrder(final ProfileField field, final List<String> keys) {
    final List<String> known = List.copyOf(options.getOrDefault(field, Map.of()).keySet());
    return keys.stream().sorted(Comparator.comparingInt(known::indexOf)).toList();
  }

  /** {@code true} when this tenant asks the field. The sector comes with its activity. */
  public boolean asks(final ProfileField field) {
    if (field == ProfileField.ACTIVITY_SECTOR || field == ProfileField.ECONOMIC_ACTIVITY) {
      return hasActivities;
    }
    return !field.isOptional() || !active(field).isEmpty();
  }

  /** Also the options that are off. */
  public Optional<ProfileOption> find(final ProfileField field, final String key) {
    if (key == null) {
      return Optional.empty();
    }
    return field == ProfileField.ECONOMIC_ACTIVITY
        ? activities.computeIfAbsent(key, findActivity)
        : Optional.ofNullable(options.getOrDefault(field, Map.of()).get(key));
  }

  public boolean canChoose(final ProfileField field, final String key) {
    return find(field, key).filter(ProfileOption::active).isPresent();
  }

  /** The range declared in {@code field}; empty when it has none. */
  public Optional<ProfileOption> range(final TransactionProfile profile, final ProfileField field) {
    return find(field, profile.get(field)).filter(option -> option.min() != null);
  }

  /** The declared income turned into a month, whatever its period. */
  public Optional<BigDecimal> monthlyIncome(final TransactionProfile profile) {
    return range(profile, ProfileField.INCOME_PERIOD)
        .flatMap(
            period ->
                profile
                    .number(ProfileField.INCOME_AMOUNT)
                    .map(
                        amount ->
                            amount.multiply(period.min()).divide(MONTHS, 2, RoundingMode.HALF_UP)));
  }
}
