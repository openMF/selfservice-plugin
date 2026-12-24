/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.support.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import org.apache.fineract.selfservice.support.domain.SupportTopic;
import org.junit.jupiter.api.Test;

class SupportSettingsTest {

  private static SupportSettings with(final String... keyValues) {
    final Map<String, String> properties = new HashMap<>();
    for (int i = 0; i < keyValues.length; i += 2) {
      properties.put(keyValues[i], keyValues[i + 1]);
    }
    return SupportSettings.fromProperties(properties);
  }

  @Test
  void isOffUntilTheTenantSwitchesItOn() {
    assertFalse(SupportSettings.defaults().enabled());
    assertTrue(with("uneEmail", "une@example.org").emailOf(SupportTopic.UNE).isEmpty());
    assertEquals(
        "une@example.org",
        with("enabled", "true", "uneEmail", " une@example.org ")
            .emailOf(SupportTopic.UNE)
            .orElseThrow());
  }

  @Test
  void anAreaWithoutAValidMailboxIsNotOffered() {
    final SupportSettings settings =
        with("enabled", "true", "uneEmail", "une@example.org, x@example.org", "arcoEmail", "");
    for (final SupportTopic topic : SupportTopic.values()) {
      assertTrue(settings.emailOf(topic).isEmpty(), topic.name());
    }
  }

  @Test
  void theCrmNeedsASwitchAndHttps() {
    final String url = "https://crm.example.org/hook";
    assertTrue(with("crmUrl", url).crm().isEmpty());
    assertTrue(with("crmEnabled", "true").crm().isEmpty());
    assertTrue(with("crmEnabled", "true", "crmUrl", "http://crm.example.org").crm().isEmpty());
    assertTrue(with("crmEnabled", "true", "crmUrl", "not a url").crm().isEmpty());
    assertTrue(with("crmEnabled", "true", "crmUrl", "http://localhost:3000/x").crm().isPresent());
    final SupportSettings.Crm crm = with("crmEnabled", "true", "crmUrl", url).crm().orElseThrow();
    assertEquals(url, crm.url().toString());
    assertEquals("Authorization", crm.apiKeyHeader());
    assertTrue(crm.includeMessage());
  }

  @Test
  void theCredentialsOfTheCrmAreNeverPrinted() {
    final String printed =
        with(
                "crmEnabled", "true",
                "crmUrl", "https://crm.example.org",
                "crmApiKey", "fake-key",
                "crmSecret", "fake-secret")
            .toString();
    assertFalse(printed.contains("fake"), printed);
  }

  @Test
  void malformedFlagsKeepTheirIndividualDefaults() {
    assertFalse(with("enabled", "yes").enabled());
    assertTrue(with("enabled", " TRUE ").enabled());
    assertTrue(with("acknowledgeCustomer", "invalid").acknowledgeCustomer());
    assertFalse(with("acknowledgeCustomer", " FALSE ").acknowledgeCustomer());
    assertFalse(
        with("crmEnabled", "true", "crmUrl", "https://crm.example.org", "crmIncludeMessage", "invalid")
            .crm()
            .orElseThrow()
            .includeMessage());
    assertFalse(with("crmEnabled", "invalid", "crmUrl", "https://crm.example.org").crm().isPresent());
  }

  @Test
  void theHourlyLimitStaysInItsRange() {
    assertEquals(5, with().maxPerHour());
    assertEquals(5, with("maxPerHour", "many").maxPerHour());
    assertEquals(1, with("maxPerHour", "0").maxPerHour());
    assertEquals(100, with("maxPerHour", "5000").maxPerHour());
  }
}
