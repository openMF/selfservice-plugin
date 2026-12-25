/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.faq.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.junit.jupiter.api.Test;

class SelfFaqApiResourceTest {

  @Test
  void channelDefaultsToMobileAndIsUpperCased() {
    assertEquals("MOBILE", SelfFaqApiResource.parseChannel(null));
    assertEquals("MOBILE", SelfFaqApiResource.parseChannel(" "));
    assertEquals("WEB", SelfFaqApiResource.parseChannel("web"));
    assertThrows(
        PlatformApiDataValidationException.class, () -> SelfFaqApiResource.parseChannel("MOB-1"));
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> SelfFaqApiResource.parseChannel("X".repeat(30)));
  }

  @Test
  void firstLanguageOfAcceptLanguage() {
    assertEquals("es-MX", SelfFaqApiResource.firstLanguage("es-MX,es;q=0.9,en;q=0.8"));
    assertEquals("en", SelfFaqApiResource.firstLanguage("en"));
    assertEquals("en", SelfFaqApiResource.firstLanguage("fr;q=0.2,en;q=0.9"));
    assertEquals("es-MX", SelfFaqApiResource.firstLanguage("en;q=0,es-MX;q=0.8"));
    assertNull(SelfFaqApiResource.firstLanguage("en;q=0,*;q=0.5"));
    assertNull(SelfFaqApiResource.firstLanguage(null));
    assertNull(SelfFaqApiResource.firstLanguage(","));
    assertNull(SelfFaqApiResource.firstLanguage(";"));
  }

  @Test
  void statsBoundsAreValidated() {
    assertEquals(30, SelfServiceFaqAdminApiResource.parseBounded("days", null, 30, 366));
    assertEquals(7, SelfServiceFaqAdminApiResource.parseBounded("days", "7", 30, 366));
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> SelfServiceFaqAdminApiResource.parseBounded("days", "0", 30, 366));
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> SelfServiceFaqAdminApiResource.parseBounded("limit", "abc", 10, 100));
  }
}
