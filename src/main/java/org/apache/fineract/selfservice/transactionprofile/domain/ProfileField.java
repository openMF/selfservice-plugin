/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.domain;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/** What a person declares, in the order it is shown and compared. */
public enum ProfileField {
  /** One or more reasons to open the account. */
  ACCOUNT_REASONS("accountReasons", Kind.CHOICES),
  /** Ordinary income of each {@link #INCOME_PERIOD}. */
  INCOME_AMOUNT("incomeAmount", Kind.AMOUNT),
  INCOME_PERIOD("incomePeriod", Kind.CHOICE),
  SOURCE_OF_FUNDS("sourceOfFunds", Kind.CHOICE),
  MONTHLY_EXPENSES("monthlyExpenses", Kind.AMOUNT),
  DEPOSIT_COUNT("depositCount", Kind.CHOICE),
  DEPOSIT_AMOUNT("depositAmount", Kind.CHOICE),
  WITHDRAWAL_COUNT("withdrawalCount", Kind.CHOICE),
  WITHDRAWAL_AMOUNT("withdrawalAmount", Kind.CHOICE),
  DEPOSIT_METHODS("depositMethods", Kind.CHOICES),
  WITHDRAWAL_METHODS("withdrawalMethods", Kind.CHOICES),
  INTERNATIONAL_TRANSFERS("internationalTransfers", Kind.FLAG),
  OCCUPATION("occupation", Kind.CHOICE),
  /** Always the parent of {@link #ECONOMIC_ACTIVITY}. */
  ACTIVITY_SECTOR("activitySector", Kind.CHOICE),
  ECONOMIC_ACTIVITY("economicActivity", Kind.CHOICE);

  /** How the value is written and compared. */
  public enum Kind {
    /** The key of one option of the catalogue of the field. */
    CHOICE,
    /** One or more keys, in alphabetical order. */
    CHOICES,
    AMOUNT,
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

  public boolean hasCatalog() {
    return kind == Kind.CHOICE || kind == Kind.CHOICES;
  }

  /** Its options are ranges of a number, with a smallest and a largest value. */
  public boolean isRange() {
    return switch (this) {
      case DEPOSIT_COUNT, DEPOSIT_AMOUNT, WITHDRAWAL_COUNT, WITHDRAWAL_AMOUNT -> true;
      default -> false;
    };
  }

  /** Each tenant loads this catalogue; while it is empty the field is not asked. */
  public boolean isOptional() {
    return this == OCCUPATION || this == ACTIVITY_SECTOR || this == ECONOMIC_ACTIVITY;
  }

  public static Optional<ProfileField> of(final String key) {
    return Arrays.stream(values()).filter(field -> field.key.equals(key)).findFirst();
  }

  public static List<ProfileField> withCatalog() {
    return Arrays.stream(values()).filter(ProfileField::hasCatalog).toList();
  }
}
