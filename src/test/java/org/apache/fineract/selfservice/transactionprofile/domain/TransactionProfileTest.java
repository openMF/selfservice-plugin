/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TransactionProfileTest {

  @Test
  void theSameValuesWrittenAnotherWayAreTheSameProfile() {
    assertEquals(
        ProfileFixtures.profile(), ProfileFixtures.with(ProfileField.MONTHLY_INCOME, "10000.00"));
    assertEquals(
        List.of(),
        ProfileFixtures.with(ProfileField.MONTHLY_INCOME, "010000")
            .changedFrom(ProfileFixtures.profile()));
    assertNotEquals(
        ProfileFixtures.profile(), ProfileFixtures.with(ProfileField.MONTHLY_INCOME, "10000.01"));
  }

  @Test
  void survivesBeingStored() {
    final TransactionProfile profile = ProfileFixtures.profile();
    assertEquals(profile, TransactionProfile.fromJson(profile.toJson()));
    assertTrue(profile.toJson().contains("\"monthlyIncome\":10000,"));
    assertTrue(profile.toJson().contains("\"cashOperations\":true"));
  }

  @Test
  void listsWhatChanged() {
    assertEquals(
        List.of(ProfileField.CASH_OPERATIONS),
        ProfileFixtures.with(ProfileField.CASH_OPERATIONS, "false")
            .changedFrom(ProfileFixtures.profile()));
    assertEquals(10, ProfileFixtures.profile().changedFrom(null).size());
  }

  @Test
  void refusesWhatIsNotAValue() {
    for (final Map.Entry<ProfileField, String> bad :
        List.of(
            Map.entry(ProfileField.MONTHLY_INCOME, "-1"),
            Map.entry(ProfileField.MONTHLY_INCOME, "1e9"),
            Map.entry(ProfileField.MONTHLY_INCOME, "10.123"),
            Map.entry(ProfileField.MONTHLY_DEPOSIT_COUNT, "1.5"),
            Map.entry(ProfileField.CASH_OPERATIONS, "yes"),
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
  void theCatalogueKeysAreValidAndNotRepeated() {
    for (final var options :
        List.of(
            ProfileCatalog.ECONOMIC_ACTIVITIES,
            ProfileCatalog.SOURCES_OF_FUNDS,
            ProfileCatalog.ACCOUNT_PURPOSES)) {
      final var keys = options.stream().map(ProfileCatalog.Option::key).toList();
      assertEquals(keys.size(), new HashSet<>(keys).size());
      keys.forEach(
          key ->
              assertEquals(key, TransactionProfile.canonical(ProfileField.ACCOUNT_PURPOSE, key)));
    }
  }
}
