/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.domain;

import java.util.EnumMap;
import java.util.Map;

/** Fictitious profiles for the tests. */
public final class ProfileFixtures {

  private ProfileFixtures() {}

  /** Income 10,000; four deposits of 12,000 in total; ten withdrawals of 8,000 in total. */
  public static Map<ProfileField, String> values() {
    final Map<ProfileField, String> values = new EnumMap<>(ProfileField.class);
    values.put(ProfileField.ECONOMIC_ACTIVITY, "EMPLOYEE");
    values.put(ProfileField.SOURCE_OF_FUNDS, "SALARY");
    values.put(ProfileField.MONTHLY_INCOME, "10000");
    values.put(ProfileField.ACCOUNT_PURPOSE, "PAYROLL");
    values.put(ProfileField.MONTHLY_DEPOSIT_COUNT, "4");
    values.put(ProfileField.MONTHLY_DEPOSIT_AMOUNT, "12000");
    values.put(ProfileField.MONTHLY_WITHDRAWAL_COUNT, "10");
    values.put(ProfileField.MONTHLY_WITHDRAWAL_AMOUNT, "8000");
    values.put(ProfileField.CASH_OPERATIONS, "true");
    values.put(ProfileField.INTERNATIONAL_TRANSFERS, "false");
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
}
