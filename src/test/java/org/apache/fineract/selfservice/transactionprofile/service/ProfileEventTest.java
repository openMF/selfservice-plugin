/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileChange;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileField;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileFixtures;
import org.junit.jupiter.api.Test;

class ProfileEventTest {

  private static ProfileChange change(final ProfileChange.Status status) {
    return new ProfileChange(
        1L,
        "PRF-20261224-ABCDEF",
        "request-1",
        9L,
        5L,
        null,
        "MOBILE",
        status,
        ProfileFixtures.profile(),
        ProfileFixtures.with(ProfileField.MONTHLY_INCOME, "15000"),
        List.of(),
        "PIN",
        "2026-12",
        LocalDateTime.of(2026, 12, 24, 10, 30),
        LocalDateTime.of(2026, 12, 24, 16, 30),
        null);
  }

  @Test
  void carriesTheValuesBeforeAndAfter() {
    final String json = ProfileEvent.toJson(change(ProfileChange.Status.APPLIED), "default", "MXN");
    assertTrue(json.startsWith("{\"event\":\"transaction-profile.updated\",\"version\":1,"));
    assertTrue(json.contains("\"occurredAt\":\"2026-12-24T16:30:00Z\""));
    assertTrue(json.contains("\"changedFields\":[\"monthlyIncome\"]"));
    assertTrue(json.contains("\"channel\":\"MOBILE\""));
    assertFalse(json.contains("\"previous\":null"));
  }

  @Test
  void theOutcomeOfAReviewIsAnotherEvent() {
    assertEquals(
        "PRF-20261224-ABCDEF:PENDING_REVIEW",
        ProfileEvent.id(change(ProfileChange.Status.PENDING_REVIEW)));
    assertEquals(
        "transaction-profile.rejected", ProfileEvent.type(change(ProfileChange.Status.REJECTED)));
  }
}
