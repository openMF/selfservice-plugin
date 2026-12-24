/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.domain;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Fictitious profiles and a small catalogue for the tests. */
public final class ProfileFixtures {

  private static final long[][] AMOUNTS = {
    {1, 15_000}, {15_001, 30_000}, {30_001, 50_000}, {200_001, 250_000}
  };

  private ProfileFixtures() {}

  /** 5,000 twice a month; deposits up to 15,000; withdrawals up to 15,000. */
  public static Map<ProfileField, String> values() {
    final Map<ProfileField, String> values = new EnumMap<>(ProfileField.class);
    values.put(ProfileField.ACCOUNT_REASONS, "SAVINGS");
    values.put(ProfileField.INCOME_AMOUNT, "5000");
    values.put(ProfileField.INCOME_PERIOD, "FORTNIGHTLY");
    values.put(ProfileField.SOURCE_OF_FUNDS, "SALARY");
    values.put(ProfileField.MONTHLY_EXPENSES, "8000");
    values.put(ProfileField.DEPOSIT_COUNT, "FROM_1_TO_5");
    values.put(ProfileField.DEPOSIT_AMOUNT, "FROM_1_TO_15000");
    values.put(ProfileField.WITHDRAWAL_COUNT, "FROM_1_TO_5");
    values.put(ProfileField.WITHDRAWAL_AMOUNT, "FROM_1_TO_15000");
    values.put(ProfileField.DEPOSIT_METHODS, "CASH,TRANSFER");
    values.put(ProfileField.WITHDRAWAL_METHODS, "CASH");
    values.put(ProfileField.INTERNATIONAL_TRANSFERS, "false");
    values.put(ProfileField.OCCUPATION, "EMPLOYEE");
    values.put(ProfileField.ACTIVITY_SECTOR, "S1");
    values.put(ProfileField.ECONOMIC_ACTIVITY, "0111");
    return values;
  }

  public static TransactionProfile profile() {
    return TransactionProfile.of(values());
  }

  public static TransactionProfile with(final ProfileField field, final String value) {
    final Map<ProfileField, String> values = values();
    values.put(field, value);
    return TransactionProfile.of(values);
  }

  public static ProfileCatalog catalog() {
    final List<ProfileOption> options = new ArrayList<>();
    for (final String key : List.of("SAVINGS", "CREDIT")) {
      options.add(option(ProfileField.ACCOUNT_REASONS, key));
    }
    options.add(range(ProfileField.INCOME_PERIOD, "FORTNIGHTLY", 24, null));
    options.add(range(ProfileField.INCOME_PERIOD, "MONTHLY", 12, null));
    options.add(option(ProfileField.SOURCE_OF_FUNDS, "SALARY"));
    options.add(
        new ProfileOption(
            ProfileField.SOURCE_OF_FUNDS, "LOAN", "Crédito", null, null, null, null, false));
    for (final ProfileField field :
        List.of(ProfileField.DEPOSIT_COUNT, ProfileField.WITHDRAWAL_COUNT)) {
      options.add(range(field, "FROM_1_TO_5", 1, 5L));
    }
    for (final ProfileField field :
        List.of(ProfileField.DEPOSIT_AMOUNT, ProfileField.WITHDRAWAL_AMOUNT)) {
      for (final long[] amount : AMOUNTS) {
        options.add(range(field, "FROM_" + amount[0] + "_TO_" + amount[1], amount[0], amount[1]));
      }
      options.add(range(field, "FROM_1000001", 1_000_001, null));
    }
    for (final ProfileField field :
        List.of(ProfileField.DEPOSIT_METHODS, ProfileField.WITHDRAWAL_METHODS)) {
      options.add(option(field, "CASH"));
      options.add(option(field, "TRANSFER"));
    }
    options.add(option(ProfileField.OCCUPATION, "EMPLOYEE"));
    options.add(option(ProfileField.ACTIVITY_SECTOR, "S1"));
    options.add(option(ProfileField.ACTIVITY_SECTOR, "S2"));
    final ProfileOption activity =
        new ProfileOption(
            ProfileField.ECONOMIC_ACTIVITY, "0111", "Actividad", null, "S1", null, null, true);
    return new ProfileCatalog(
        options, true, key -> key.equals("0111") ? Optional.of(activity) : Optional.empty());
  }

  /** The same, for a tenant that has not loaded occupations, sectors nor activities. */
  public static ProfileCatalog catalogWithoutActivities() {
    final List<ProfileOption> options = new ArrayList<>();
    for (final ProfileField field : ProfileField.withCatalog()) {
      if (!field.isOptional()) {
        options.addAll(catalog().active(field));
      }
    }
    return new ProfileCatalog(options, false, key -> Optional.empty());
  }

  private static ProfileOption option(final ProfileField field, final String key) {
    return new ProfileOption(field, key, key, null, null, null, null, true);
  }

  private static ProfileOption range(
      final ProfileField field, final String key, final long min, final Long max) {
    return new ProfileOption(
        field,
        key,
        key,
        null,
        null,
        BigDecimal.valueOf(min),
        max == null ? null : BigDecimal.valueOf(max),
        true);
  }
}
