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
        previous, updated, recent, ProfileSettings.fromProperties(properties));
  }

  @Test
  void aSmallChangeIsApplied() {
    assertEquals(
        List.of(),
        reasons(BASE, ProfileFixtures.with(ProfileField.MONTHLY_INCOME, "15000"), 0, Map.of()));
    assertEquals(List.of(), reasons(null, BASE, 0, Map.of()));
  }

  @Test
  void anAmountThatGrowsMoreThanThePercentageIsReviewed() {
    final var twice = ProfileFixtures.with(ProfileField.MONTHLY_WITHDRAWAL_AMOUNT, "16000");
    final var more = ProfileFixtures.with(ProfileField.MONTHLY_WITHDRAWAL_AMOUNT, "16000.01");
    assertEquals(List.of(), reasons(BASE, twice, 0, Map.of()));
    assertEquals(List.of("INCREASE"), reasons(BASE, more, 0, Map.of()));
    assertEquals(List.of(), reasons(BASE, more, 0, Map.of("reviewIncreasePercent", "0")));
    assertEquals(
        List.of("INCREASE"), reasons(BASE, twice, 0, Map.of("reviewIncreasePercent", "50")));
  }

  @Test
  void aLargeAmountIsReviewedOnlyWhenItIsNew() {
    final var rules = Map.of("reviewAmount", "12000");
    assertEquals(List.of("AMOUNT"), reasons(null, BASE, 0, rules));
    assertEquals(
        List.of(),
        reasons(BASE, ProfileFixtures.with(ProfileField.CASH_OPERATIONS, "false"), 0, rules));
  }

  @Test
  void depositsFarAboveTheIncomeAreReviewed() {
    final var updated = ProfileFixtures.with(ProfileField.MONTHLY_INCOME, "3000");
    assertEquals(List.of("INCOME_RATIO"), reasons(BASE, updated, 0, Map.of()));
    assertEquals(List.of(), reasons(BASE, updated, 0, Map.of("reviewIncomeRatio", "4")));
  }

  @Test
  void manyUpdatesAreReviewed() {
    final var updated = ProfileFixtures.with(ProfileField.CASH_OPERATIONS, "false");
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
        reasons(BASE, ProfileFixtures.with(ProfileField.CASH_OPERATIONS, "false"), 0, rules));
  }
}
