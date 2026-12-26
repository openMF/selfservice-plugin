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

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;
import org.apache.fineract.selfservice.shareholder.domain.Shareholder;
import org.junit.jupiter.api.Test;

class ShareholderMessagesTest {

  private static final ShareholderSettings SETTINGS =
      ShareholderSettings.fromProperties(
          Map.of(
              "enabled", "true",
              "portalUrl", "https://portal.example.org/",
              "institutionName", "Institución de Prueba"));

  private static Shareholder shareholder(final String correction) {
    return new Shareholder(
        1L,
        "ACC-20261226-ABC234",
        9L,
        "EMPRESA DE PRUEBA\nBcc: otro@example.org",
        "ANA PRUEBA",
        new BigDecimal("50.00"),
        "5500000001",
        "ana@example.org",
        Shareholder.Status.DECLARED,
        LocalDateTime.of(2026, 12, 26, 10, 0),
        "PENDING",
        null,
        null,
        0,
        null,
        null,
        null,
        correction,
        null,
        null,
        null);
  }

  @Test
  void saysWhoAsksWhyAndForHowLong() {
    final var email =
        ShareholderMessages.invitation(shareholder(null), SETTINGS.link("abc"), SETTINGS);
    assertEquals("Institución de Prueba: verifica tu identidad como accionista", email.subject());
    assertTrue(email.body().contains("con 50 %."));
    assertTrue(email.body().contains("https://portal.example.org/#accionista/abc"));
    assertTrue(email.body().contains("vence en 7 días"));
    assertFalse(email.body().contains("5500000001"));
    assertFalse(email.body().contains("\nBcc:"));
  }

  @Test
  void aCorrectionSaysSoWithoutTheDetail() {
    final var email =
        ShareholderMessages.invitation(
            shareholder("La foto no se lee"), SETTINGS.link("abc"), SETTINGS);
    assertTrue(email.subject().endsWith("corrige tu verificación"));
    assertFalse(email.body().contains("La foto no se lee"));
  }
}
