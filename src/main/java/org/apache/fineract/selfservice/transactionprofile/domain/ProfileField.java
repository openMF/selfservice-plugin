/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.domain;

import java.util.Arrays;
import java.util.Optional;

/** What a person declares, in the order it is shown and compared. */
public enum ProfileField {
  ECONOMIC_ACTIVITY("economicActivity", Kind.CHOICE),
  SOURCE_OF_FUNDS("sourceOfFunds", Kind.CHOICE),
  MONTHLY_INCOME("monthlyIncome", Kind.AMOUNT),
  ACCOUNT_PURPOSE("accountPurpose", Kind.CHOICE),
  MONTHLY_DEPOSIT_COUNT("monthlyDepositCount", Kind.COUNT),
  MONTHLY_DEPOSIT_AMOUNT("monthlyDepositAmount", Kind.AMOUNT),
  MONTHLY_WITHDRAWAL_COUNT("monthlyWithdrawalCount", Kind.COUNT),
  MONTHLY_WITHDRAWAL_AMOUNT("monthlyWithdrawalAmount", Kind.AMOUNT),
  CASH_OPERATIONS("cashOperations", Kind.FLAG),
  INTERNATIONAL_TRANSFERS("internationalTransfers", Kind.FLAG);

  /** How the value is written and compared. */
  public enum Kind {
    CHOICE,
    AMOUNT,
    COUNT,
    FLAG
  }

  private final String key;
  private final Kind kind;

  ProfileField(final String key, final Kind kind) {
    this.key = key;
    this.kind = kind;
  }

  public String key() {
    return key;
  }

  public Kind kind() {
    return kind;
  }

  public static Optional<ProfileField> of(final String key) {
    return Arrays.stream(values()).filter(field -> field.key.equals(key)).findFirst();
  }
}
