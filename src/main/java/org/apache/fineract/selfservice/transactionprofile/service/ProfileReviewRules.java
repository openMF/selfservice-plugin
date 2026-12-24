/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileField;
import org.apache.fineract.selfservice.transactionprofile.domain.TransactionProfile;

/** Decides, with the rules of the tenant, which updates need an additional validation. */
public final class ProfileReviewRules {

  public static final String INCREASE = "INCREASE";
  public static final String AMOUNT = "AMOUNT";
  public static final String INCOME_RATIO = "INCOME_RATIO";
  public static final String FREQUENCY = "FREQUENCY";
  public static final String FIELD = "FIELD";

  private static final List<ProfileField> AMOUNTS =
      List.of(
          ProfileField.MONTHLY_INCOME,
          ProfileField.MONTHLY_DEPOSIT_AMOUNT,
          ProfileField.MONTHLY_WITHDRAWAL_AMOUNT);

  private ProfileReviewRules() {}

  /**
   * @param previous profile in force, {@code null} for the first declaration
   * @param recent updates of the last 90 days, without this one
   * @return the codes of the rules met, empty when the update can be applied at once
   */
  public static List<String> evaluate(
      final TransactionProfile previous,
      final TransactionProfile updated,
      final int recent,
      final ProfileSettings settings) {
    final List<String> reasons = new ArrayList<>();
    if (previous != null
        && settings.increasePercent() > 0
        && AMOUNTS.stream()
            .anyMatch(f -> grewTooMuch(previous.number(f), updated.number(f), settings))) {
      reasons.add(INCREASE);
    }
    // Only a new amount counts: somebody who already had it can still change another field.
    if (settings.amountThreshold().signum() > 0
        && AMOUNTS.stream()
            .filter(f -> f != ProfileField.MONTHLY_INCOME)
            .filter(f -> previous == null || updated.number(f).compareTo(previous.number(f)) > 0)
            .anyMatch(f -> updated.number(f).compareTo(settings.amountThreshold()) >= 0)) {
      reasons.add(AMOUNT);
    }
    if (settings.incomeRatio().signum() > 0
        && updated
                .number(ProfileField.MONTHLY_DEPOSIT_AMOUNT)
                .compareTo(
                    updated.number(ProfileField.MONTHLY_INCOME).multiply(settings.incomeRatio()))
            > 0) {
      reasons.add(INCOME_RATIO);
    }
    if (previous != null && settings.frequency() > 0 && recent + 1 >= settings.frequency()) {
      reasons.add(FREQUENCY);
    }
    if (previous != null
        && updated.changedFrom(previous).stream().anyMatch(settings.reviewFields()::contains)) {
      reasons.add(FIELD);
    }
    return List.copyOf(reasons);
  }

  /** From zero there is no percentage: the amount and income rules look at those. */
  private static boolean grewTooMuch(
      final BigDecimal before, final BigDecimal after, final ProfileSettings settings) {
    return before.signum() > 0
        && after
                .subtract(before)
                .multiply(BigDecimal.valueOf(100))
                .compareTo(before.multiply(BigDecimal.valueOf(settings.increasePercent())))
            > 0;
  }
}
