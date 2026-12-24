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

import java.util.Map;
import java.util.Set;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileField;
import org.junit.jupiter.api.Test;

class ProfileSettingsTest {

  @Test
  void isOffAndHoldsForReviewByDefault() {
    final ProfileSettings settings = ProfileSettings.fromProperties(Map.of());
    assertFalse(settings.enabled());
    assertTrue(settings.holdForReview());
    assertEquals("MXN", settings.currency());
    assertEquals(3, settings.maxPerDay());
    assertTrue(settings.monitoring().isEmpty());
  }

  @Test
  void aMalformedValueFallsBack() {
    final ProfileSettings settings =
        ProfileSettings.fromProperties(
            Map.of(
                "currency", "pesos",
                "maxPerDay", "0",
                "reviewIncreasePercent", "-5",
                "reviewAmount", "mucho",
                "reviewFields", "economicActivity, other",
                "reviewMode", "flag"));
    assertEquals("MXN", settings.currency());
    assertEquals(3, settings.maxPerDay());
    assertEquals(100, settings.increasePercent());
    assertEquals("200000", settings.amountThreshold().toPlainString());
    assertEquals(Set.of(ProfileField.ECONOMIC_ACTIVITY), settings.reviewFields());
    assertFalse(settings.holdForReview());
  }

  @Test
  void theMonitoringNeedsAUsableAddress() {
    assertTrue(
        ProfileSettings.fromProperties(
                Map.of("syncEnabled", "true", "syncUrl", "http://monitoring.example.org"))
            .monitoring()
            .isEmpty());
    assertEquals(
        "Authorization",
        ProfileSettings.fromProperties(
                Map.of("syncEnabled", "true", "syncUrl", "https://monitoring.example.org/hook"))
            .monitoring()
            .orElseThrow()
            .apiKeyHeader());
  }
}
