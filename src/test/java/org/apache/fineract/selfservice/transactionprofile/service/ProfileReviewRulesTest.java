/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileField;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileFixtures;
import org.apache.fineract.selfservice.transactionprofile.domain.TransactionProfile;
import org.junit.jupiter.api.Test;

class ProfileReviewRulesTest {

  private static final TransactionProfile BASE = ProfileFixtures.profile();

  private static List<String> reasons(
      final TransactionProfile previous,
      final TransactionProfile updated,
      final int recent,
      final Map<String, String> properties) {
    return ProfileReviewRules.evaluate(
        previous,
        updated,
        recent,
        ProfileFixtures.catalog(),
        ProfileSettings.fromProperties(properties));
  }

  @Test
  void aSmallChangeIsApplied() {
    assertEquals(
        List.of(),
        reasons(BASE, ProfileFixtures.with(ProfileField.INCOME_AMOUNT, "7500"), 0, Map.of()));
    assertEquals(
        List.of(),
        reasons(
            BASE,
            ProfileFixtures.with(ProfileField.WITHDRAWAL_AMOUNT, "FROM_15001_TO_30000"),
            0,
            Map.of()));
    assertEquals(List.of(), reasons(null, BASE, 0, Map.of()));
  }

  @Test
  void anAmountThatGrowsMoreThanThePercentageIsReviewed() {
    final var twice = ProfileFixtures.with(ProfileField.INCOME_AMOUNT, "10000");
    final var more = ProfileFixtures.with(ProfileField.INCOME_AMOUNT, "10000.02");
    assertEquals(List.of(), reasons(BASE, twice, 0, Map.of()));
    assertEquals(List.of("INCREASE"), reasons(BASE, more, 0, Map.of()));
    assertEquals(List.of(), reasons(BASE, more, 0, Map.of("reviewIncreasePercent", "0")));
    assertEquals(
        List.of("INCREASE"),
        reasons(
            BASE,
            ProfileFixtures.with(ProfileField.WITHDRAWAL_AMOUNT, "FROM_30001_TO_50000"),
            0,
            Map.of()));
  }

  @Test
  void theSameIncomeInAnotherPeriodIsNotAnIncrease() {
    final var values = ProfileFixtures.values();
    values.put(ProfileField.INCOME_AMOUNT, "10000");
    values.put(ProfileField.INCOME_PERIOD, "MONTHLY");
    assertEquals(List.of(), reasons(BASE, TransactionProfile.of(values), 0, Map.of()));
  }

  @Test
  void aLargeAmountIsReviewedOnlyWhenItIsNew() {
    final var large = ProfileFixtures.with(ProfileField.WITHDRAWAL_AMOUNT, "FROM_200001_TO_250000");
    assertEquals(List.of("AMOUNT"), reasons(null, large, 0, Map.of()));
    final var values = ProfileFixtures.values();
    values.put(ProfileField.WITHDRAWAL_AMOUNT, "FROM_200001_TO_250000");
    values.put(ProfileField.INTERNATIONAL_TRANSFERS, "true");
    assertEquals(List.of(), reasons(large, TransactionProfile.of(values), 0, Map.of()));
  }

  @Test
  void depositsFarAboveTheIncomeAreReviewed() {
    final var updated = ProfileFixtures.with(ProfileField.DEPOSIT_AMOUNT, "FROM_30001_TO_50000");
    final var rules = Map.of("reviewIncreasePercent", "0");
    assertEquals(List.of("INCOME_RATIO"), reasons(BASE, updated, 0, rules));
    assertEquals(
        List.of(),
        reasons(BASE, updated, 0, Map.of("reviewIncreasePercent", "0", "reviewIncomeRatio", "4")));
  }

  @Test
  void whatWasNotDeclaredBeforeIsNotCompared() {
    final var old =
        TransactionProfile.fromJson(
            "{\"economicActivity\":\"EMPLOYEE\",\"sourceOfFunds\":\"SALARY\",\"monthlyIncome\":10000,"
                + "\"internationalTransfers\":false}");
    assertEquals(List.of(), reasons(old, BASE, 0, Map.of()));
  }

  @Test
  void manyUpdatesAreReviewed() {
    final var updated = ProfileFixtures.with(ProfileField.WITHDRAWAL_METHODS, "TRANSFER");
    assertEquals(List.of(), reasons(BASE, updated, 1, Map.of()));
    assertEquals(List.of("FREQUENCY"), reasons(BASE, updated, 2, Map.of()));
  }

  @Test
  void theFieldsOfTheTenantAreAlwaysReviewed() {
    final var rules = Map.of("reviewFields", "economicActivity, internationalTransfers");
    assertEquals(
        List.of("FIELD"),
        reasons(
            BASE, ProfileFixtures.with(ProfileField.INTERNATIONAL_TRANSFERS, "true"), 0, rules));
    assertEquals(
        List.of(),
        reasons(BASE, ProfileFixtures.with(ProfileField.WITHDRAWAL_METHODS, "TRANSFER"), 0, rules));
  }
}
