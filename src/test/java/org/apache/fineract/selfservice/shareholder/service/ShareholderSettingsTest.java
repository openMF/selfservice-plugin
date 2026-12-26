/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ShareholderSettingsTest {

  private static ShareholderSettings with(final String key, final String value) {
    final Map<String, String> properties =
        new HashMap<>(
            Map.of(
                "enabled", "true",
                "portalUrl", "https://portal.example.org/",
                "institutionName", "Institución de Prueba"));
    properties.put(key, value);
    return ShareholderSettings.fromProperties(properties);
  }

  @Test
  void needsAnAddressAndAName() {
    assertTrue(with("linkDays", "3").enabled());
    assertFalse(ShareholderSettings.fromProperties(Map.of()).enabled());
    assertFalse(with("enabled", "false").enabled());
    assertFalse(with("institutionName", " ").enabled());
    assertFalse(with("portalUrl", "http://portal.example.org").enabled());
  }

  @Test
  void theTokenGoesInTheFragment() {
    assertEquals(
        "https://portal.example.org/#accionista/abc",
        with("portalUrl", "https://portal.example.org/#inicio").link("abc"));
  }

  @Test
  void aMalformedValueFallsBack() {
    assertEquals(3, with("linkDays", "3").linkDays());
    assertEquals(7, with("linkDays", "0").linkDays());
    assertEquals(7, with("linkDays", "muchos").linkDays());
    assertEquals("accionista-2026-12", with("noticeVersion", "").noticeVersion());
  }
}
