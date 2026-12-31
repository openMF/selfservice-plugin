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

import com.google.gson.JsonParser;
import java.util.ArrayList;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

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
    assertNull(SelfFaqApiResource.firstLanguage(null));
    assertEquals("", SelfFaqApiResource.firstLanguage(","));
    assertEquals("", SelfFaqApiResource.firstLanguage(";"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"0.9", "-0.1", "4294967296", "10001", "true", "[1]", "{}"})
  void resultCountRejectsFractionsOverflowAndNonNumbers(String value) {
    final var errors = new ArrayList<ApiParameterError>();
    assertNull(
        SelfFaqApiResource.parseResultCount(
            JsonParser.parseString("{\"resultCount\":" + value + "}").getAsJsonObject(), errors));
    assertEquals(1, errors.size());
  }

  @Test
  void resultCountAcceptsWholeNumbersWithinBounds() {
    final var errors = new ArrayList<ApiParameterError>();
    assertEquals(
        10000,
        SelfFaqApiResource.parseResultCount(
            JsonParser.parseString("{\"resultCount\":10000}").getAsJsonObject(), errors));
    assertNull(SelfFaqApiResource.parseResultCount(JsonParser.parseString("{}").getAsJsonObject(), errors));
    assertEquals(0, errors.size());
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
