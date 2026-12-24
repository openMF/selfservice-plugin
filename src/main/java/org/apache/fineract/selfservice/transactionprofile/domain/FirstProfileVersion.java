/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.domain;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.math.BigDecimal;

/**
 * Reads the profiles stored with the first form, which asked exact amounts and numbers. The stored
 * text is not touched: this only says what it means in the current form. What was not asked then is
 * left out, and the person completes it in the next update.
 */
final class FirstProfileVersion {

  private static final long[] COUNTS = {5, 10, 20, 30};
  private static final long[] AMOUNTS = {
    15_000, 30_000, 50_000, 100_000, 150_000, 200_000, 250_000, 300_000, 400_000, 500_000, 600_000,
    700_000, 800_000, 900_000, 1_000_000
  };

  private FirstProfileVersion() {}

  static boolean is(final JsonObject stored) {
    return stored.has("monthlyIncome");
  }

  static JsonObject upgrade(final JsonObject old) {
    final JsonObject out = new JsonObject();
    out.add(ProfileField.INCOME_AMOUNT.key(), old.get("monthlyIncome"));
    out.addProperty(ProfileField.INCOME_PERIOD.key(), "MONTHLY");
    out.add(ProfileField.SOURCE_OF_FUNDS.key(), old.get("sourceOfFunds"));
    out.add(ProfileField.OCCUPATION.key(), old.get("economicActivity"));
    out.add(ProfileField.INTERNATIONAL_TRANSFERS.key(), old.get("internationalTransfers"));
    range(out, ProfileField.DEPOSIT_COUNT, old.get("monthlyDepositCount"), COUNTS);
    range(out, ProfileField.DEPOSIT_AMOUNT, old.get("monthlyDepositAmount"), AMOUNTS);
    range(out, ProfileField.WITHDRAWAL_COUNT, old.get("monthlyWithdrawalCount"), COUNTS);
    range(out, ProfileField.WITHDRAWAL_AMOUNT, old.get("monthlyWithdrawalAmount"), AMOUNTS);
    return out;
  }

  /** The key of the range of a number, as Liquibase 112 seeds them; zero has no range. */
  private static void range(
      final JsonObject out,
      final ProfileField field,
      final JsonElement value,
      final long[] lastOfEach) {
    if (value == null || value.isJsonNull()) {
      return;
    }
    final BigDecimal number = value.getAsBigDecimal();
    if (number.signum() <= 0) {
      return;
    }
    long first = 1;
    for (final long last : lastOfEach) {
      if (number.compareTo(BigDecimal.valueOf(last)) <= 0) {
        out.addProperty(field.key(), "FROM_" + first + "_TO_" + last);
        return;
      }
      first = last + 1;
    }
    out.addProperty(field.key(), "FROM_" + first);
  }
}
