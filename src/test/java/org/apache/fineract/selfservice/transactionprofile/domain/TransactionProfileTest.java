/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TransactionProfileTest {

  @Test
  void theSameValuesWrittenAnotherWayAreTheSameProfile() {
    assertEquals(
        ProfileFixtures.profile(), ProfileFixtures.with(ProfileField.INCOME_AMOUNT, "5000.00"));
    assertEquals(
        List.of(),
        ProfileFixtures.with(ProfileField.INCOME_AMOUNT, "05000")
            .changedFrom(ProfileFixtures.profile()));
    assertNotEquals(
        ProfileFixtures.profile(), ProfileFixtures.with(ProfileField.INCOME_AMOUNT, "5000.01"));
  }

  @Test
  void survivesBeingStored() {
    final TransactionProfile profile = ProfileFixtures.profile();
    assertEquals(profile, TransactionProfile.fromJson(profile.toJson()));
    assertTrue(profile.toJson().contains("\"incomeAmount\":5000,"));
    assertTrue(profile.toJson().contains("\"depositMethods\":[\"CASH\",\"TRANSFER\"]"));
  }

  @Test
  void listsWhatChanged() {
    assertEquals(
        List.of(ProfileField.INTERNATIONAL_TRANSFERS),
        ProfileFixtures.with(ProfileField.INTERNATIONAL_TRANSFERS, "true")
            .changedFrom(ProfileFixtures.profile()));
    assertEquals(15, ProfileFixtures.profile().changedFrom(null).size());
  }

  @Test
  void refusesWhatIsNotAValue() {
    for (final Map.Entry<ProfileField, String> bad :
        List.of(
            Map.entry(ProfileField.INCOME_AMOUNT, "-1"),
            Map.entry(ProfileField.INCOME_AMOUNT, "1e9"),
            Map.entry(ProfileField.INCOME_AMOUNT, "10.123"),
            Map.entry(ProfileField.DEPOSIT_METHODS, "CASH,"),
            Map.entry(ProfileField.INTERNATIONAL_TRANSFERS, "yes"),
            Map.entry(ProfileField.ECONOMIC_ACTIVITY, "<b>"),
            Map.entry(ProfileField.ECONOMIC_ACTIVITY, ""))) {
      assertThrows(
          IllegalArgumentException.class,
          () -> TransactionProfile.canonical(bad.getKey(), bad.getValue()));
    }
  }

  @Test
  void neverPrintsTheValues() {
    assertEquals("TransactionProfile", ProfileFixtures.profile().toString());
  }

  @Test
  void theOrderOfAListDoesNotMatter() {
    assertEquals(
        ProfileFixtures.profile(),
        ProfileFixtures.with(ProfileField.DEPOSIT_METHODS, "TRANSFER,CASH,CASH"));
    assertEquals(
        "[\"CASH\",\"TRANSFER\"]", ProfileFixtures.profile().toPayload().get("depositMethods"));
  }

  @Test
  void namesFollowTheOrderOfTheCatalogue() {
    assertEquals(
        List.of("SAVINGS", "CREDIT"),
        ProfileFixtures.catalog()
            .inOrder(ProfileField.ACCOUNT_REASONS, List.of("CREDIT", "SAVINGS")));
  }

  @Test
  void readsAProfileOfTheFirstForm() {
    final TransactionProfile old =
        TransactionProfile.fromJson(
            "{\"economicActivity\":\"EMPLOYEE\",\"sourceOfFunds\":\"LOAN\",\"monthlyIncome\":14000,"
                + "\"accountPurpose\":\"PAYROLL\",\"monthlyDepositCount\":31,"
                + "\"monthlyDepositAmount\":15000.5,\"monthlyWithdrawalCount\":0,"
                + "\"monthlyWithdrawalAmount\":2000000,\"cashOperations\":true,"
                + "\"internationalTransfers\":false}");
    assertEquals("14000", old.get(ProfileField.INCOME_AMOUNT));
    assertEquals("MONTHLY", old.get(ProfileField.INCOME_PERIOD));
    assertEquals("EMPLOYEE", old.get(ProfileField.OCCUPATION));
    assertEquals("FROM_31", old.get(ProfileField.DEPOSIT_COUNT));
    assertEquals("FROM_15001_TO_30000", old.get(ProfileField.DEPOSIT_AMOUNT));
    assertEquals("FROM_1000001", old.get(ProfileField.WITHDRAWAL_AMOUNT));
    for (final ProfileField missing :
        List.of(
            ProfileField.WITHDRAWAL_COUNT,
            ProfileField.ACCOUNT_REASONS,
            ProfileField.DEPOSIT_METHODS,
            ProfileField.ECONOMIC_ACTIVITY)) {
      assertNull(old.get(missing));
    }
    assertEquals(old, TransactionProfile.fromJson(old.toJson()));
  }

  @Test
  void turnsTheIncomeOfAnyPeriodIntoAMonth() {
    assertEquals(
        "10000.00",
        ProfileFixtures.catalog()
            .monthlyIncome(ProfileFixtures.profile())
            .orElseThrow()
            .toPlainString());
  }
}
