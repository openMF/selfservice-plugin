/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.faq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.apache.fineract.selfservice.faq.service.FaqQueryNormalizer;
import org.junit.jupiter.api.Test;

class FaqQueryNormalizerTest {

  @Test
  void lowerCaseWithoutAccentsOrPunctuationKeepingEnye() {
    assertEquals(
        "como solicito un credito desde la app",
        FaqQueryNormalizer.normalize("  ¿Cómo SOLICITO un crédito   desde la app?? "));
    assertEquals("contraseña", FaqQueryNormalizer.normalize("Contraseña"));
  }

  @Test
  void masksDigitRunsAndEmails() {
    assertEquals(
        "transferir a #", FaqQueryNormalizer.normalize("transferir a 0121 8000 1234 5678 90"));
    assertEquals(
        "mi correo @ no llega", FaqQueryNormalizer.normalize("mi correo ana@x.mx no llega"));
    assertEquals("paso 1", FaqQueryNormalizer.normalize("paso 1"));
    assertEquals("cel #", FaqQueryNormalizer.normalize("cel 55-1234-5678"));
  }

  @Test
  void dropsPhrasesWithoutContent() {
    assertNull(FaqQueryNormalizer.normalize(null));
    assertNull(FaqQueryNormalizer.normalize("   "));
    assertNull(FaqQueryNormalizer.normalize("?"));
    assertNull(FaqQueryNormalizer.normalize("123456789"));
    assertNull(FaqQueryNormalizer.normalize("a"));
  }

  @Test
  void cutsLongPhrases() {
    final String result = FaqQueryNormalizer.normalize("palabra ".repeat(40));
    assertTrue(result.length() <= FaqQueryNormalizer.MAX_LENGTH);
  }
}
