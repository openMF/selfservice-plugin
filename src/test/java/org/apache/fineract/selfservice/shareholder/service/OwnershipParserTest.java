/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.junit.jupiter.api.Test;

class OwnershipParserTest {

  private static final String ONE =
      "{'fullName':' Ana  Prueba López ','percentage':'50.50','phone':'55 0000 0001',"
          + "'email':'ANA@example.org'}";

  private static JsonObject body(final String shareholders) {
    return JsonParser.parseString("{'shareholders':" + shareholders + "}").getAsJsonObject();
  }

  private static void refused(final String shareholders) {
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> OwnershipParser.parse(body(shareholders), true));
  }

  @Test
  void readsAndCleansAShareholder() {
    final var read = OwnershipParser.parse(body("[" + ONE + "]"), true).orElseThrow();
    final var ana = read.shareholders().get(0);
    assertEquals("ANA PRUEBA LÓPEZ", ana.fullName());
    assertEquals("50.50", ana.percentage().toPlainString());
    assertEquals("5500000001", ana.phone());
    assertEquals("ana@example.org", ana.email());
  }

  @Test
  void anEnrolmentThatDoesNotSendThemIsAsBefore() {
    assertTrue(OwnershipParser.parse(new JsonObject(), true).isEmpty());
    assertTrue(OwnershipParser.parse(new JsonObject(), false).isEmpty());
  }

  @Test
  void nobodyWithThatShareIsDeclaredAndNotAssumed() {
    final JsonObject none = new JsonObject();
    none.addProperty("noMajorShareholders", true);
    assertTrue(OwnershipParser.parse(none, true).orElseThrow().none());
    refused("[]");
    final JsonObject both = body("[" + ONE + "]");
    both.addProperty("noMajorShareholders", true);
    assertThrows(PlatformApiDataValidationException.class, () -> OwnershipParser.parse(both, true));
  }

  @Test
  void onlyACompanyHasShareholders() {
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> OwnershipParser.parse(body("[" + ONE + "]"), false));
  }

  @Test
  void refusesWhatIsWrong() {
    refused("[" + ONE.replace("50.50", "24.99") + "]");
    refused("[" + ONE.replace("50.50", "100.01") + "]");
    refused("[" + ONE.replace("50.50", "") + "]");
    refused("[" + ONE.replace(" Ana  Prueba López ", "Ana") + "]");
    refused("[" + ONE.replace("55 0000 0001", "123") + "]");
    refused("[" + ONE.replace("ANA@example.org", "ana@example") + "]");
    refused("[" + ONE.replace("'phone'", "'curp'") + "]");
    refused("['x']");
    refused("{}");
  }

  @Test
  void togetherTheyDoNotExceedTheCompanyAndEachOneHasTheirMailbox() {
    refused("[" + ONE + "," + ONE.replace("ANA@", "luis@") + "]");
    refused("[" + ONE.replace("50.50", "30") + "," + ONE.replace("50.50", "30") + "]");
  }
}
