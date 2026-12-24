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
import java.util.Optional;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileCatalog;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileField;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileOption;
import org.apache.fineract.selfservice.transactionprofile.domain.TransactionProfile;

/**
 * Decides, with the rules of the tenant, which updates need an additional validation. Deposits and
 * withdrawals are ranges: a rule is met when every amount of the declared range meets it, so its
 * smallest one is compared, against the largest one of the previous range.
 */
public final class ProfileReviewRules {

  public static final String INCREASE = "INCREASE";
  public static final String AMOUNT = "AMOUNT";
  public static final String INCOME_RATIO = "INCOME_RATIO";
  public static final String FREQUENCY = "FREQUENCY";
  public static final String FIELD = "FIELD";

  private static final List<ProfileField> RANGES =
      List.of(ProfileField.DEPOSIT_AMOUNT, ProfileField.WITHDRAWAL_AMOUNT);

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
      final ProfileCatalog catalog,
      final ProfileSettings settings) {
    final List<String> reasons = new ArrayList<>();
    if (previous != null
        && settings.increasePercent() > 0
        && grew(previous, updated, catalog, settings)) {
      reasons.add(INCREASE);
    }
    // Only a new amount counts: somebody who already had it can still change another field.
    if (settings.amountThreshold().signum() > 0
        && RANGES.stream().anyMatch(f -> isNewAndLarge(f, previous, updated, catalog, settings))) {
      reasons.add(AMOUNT);
    }
    if (settings.incomeRatio().signum() > 0 && isAboveIncome(updated, catalog, settings)) {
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

  private static boolean grew(
      final TransactionProfile previous,
      final TransactionProfile updated,
      final ProfileCatalog catalog,
      final ProfileSettings settings) {
    return grewTooMuch(catalog.monthlyIncome(previous), catalog.monthlyIncome(updated), settings)
        || grewTooMuch(
            previous.number(ProfileField.MONTHLY_EXPENSES),
            updated.number(ProfileField.MONTHLY_EXPENSES),
            settings)
        || RANGES.stream()
            .anyMatch(
                f ->
                    grewTooMuch(
                        catalog.range(previous, f).map(ProfileOption::max),
                        catalog.range(updated, f).map(ProfileOption::min),
                        settings));
  }

  /** From zero there is no percentage: the amount and income rules look at those. */
  private static boolean grewTooMuch(
      final Optional<BigDecimal> before,
      final Optional<BigDecimal> after,
      final ProfileSettings settings) {
    if (before.isEmpty() || after.isEmpty() || before.get().signum() <= 0) {
      return false;
    }
    return after
            .get()
            .subtract(before.get())
            .multiply(BigDecimal.valueOf(100))
            .compareTo(before.get().multiply(BigDecimal.valueOf(settings.increasePercent())))
        > 0;
  }

  private static boolean isNewAndLarge(
      final ProfileField field,
      final TransactionProfile previous,
      final TransactionProfile updated,
      final ProfileCatalog catalog,
      final ProfileSettings settings) {
    final Optional<BigDecimal> after = catalog.range(updated, field).map(ProfileOption::min);
    final Optional<BigDecimal> before =
        previous == null
            ? Optional.empty()
            : catalog.range(previous, field).map(ProfileOption::min);
    return after.isPresent()
        && after.get().compareTo(settings.amountThreshold()) >= 0
        && (before.isEmpty() || after.get().compareTo(before.get()) > 0);
  }

  private static boolean isAboveIncome(
      final TransactionProfile updated,
      final ProfileCatalog catalog,
      final ProfileSettings settings) {
    final Optional<BigDecimal> income = catalog.monthlyIncome(updated);
    final Optional<BigDecimal> deposits =
        catalog.range(updated, ProfileField.DEPOSIT_AMOUNT).map(ProfileOption::min);
    return income.isPresent()
        && deposits.isPresent()
        && deposits.get().compareTo(income.get().multiply(settings.incomeRatio())) > 0;
  }
}
