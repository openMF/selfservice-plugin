/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.util.Map;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileField;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileFixtures;
import org.apache.fineract.selfservice.transactionprofile.service.ProfileSettings;
import org.junit.jupiter.api.Test;

class ProfileRequestParserTest {

  private static final ProfileSettings SETTINGS = ProfileSettings.fromProperties(Map.of());

  private static JsonObject body() {
    final JsonObject json = new JsonObject();
    ProfileFixtures.profile()
        .toMap()
        .forEach((key, value) -> json.add(key, new Gson().toJsonTree(value)));
    json.addProperty("requestId", "aaaaaaaa-1");
    json.addProperty("declarationAccepted", true);
    json.addProperty("declarationVersion", ProfileDeclaration.VERSION);
    return json;
  }

  private static ProfileRequestParser.ProfileRequest parse(final JsonObject json) {
    return ProfileRequestParser.parse(
        json.toString(), SETTINGS, ProfileFixtures.catalog(), "MOBILE", ProfileDeclaration.VERSION);
  }

  private static void refused(final String name, final Object value) {
    final JsonObject json = body();
    if (value == null) {
      json.remove(name);
    } else {
      json.addProperty(name, value.toString());
    }
    assertThrows(PlatformApiDataValidationException.class, () -> parse(json));
  }

  @Test
  void readsAProfile() {
    final var request = parse(body());
    assertEquals(ProfileFixtures.profile(), request.profile());
    assertEquals("MOBILE", request.channel());
  }

  @Test
  void needsTheCurrentDeclaration() {
    refused("declarationAccepted", "false");
    refused("declarationAccepted", null);
    refused("declarationVersion", "2020-01");
  }

  @Test
  void refusesWhatIsOutOfTheFormOrOfItsLimits() {
    refused("requestId", "1");
    refused("channel", "a b");
    refused("economicActivity", "9999");
    refused("activitySector", "S2");
    refused("occupation", null);
    refused("sourceOfFunds", null);
    refused("sourceOfFunds", "LOAN");
    refused("depositMethods", "BARTER");
    refused("depositAmount", "15000");
    refused("incomeAmount", "10000000.01");
    refused("clientId", "7");
    final JsonObject none = body();
    none.add("depositMethods", new com.google.gson.JsonArray());
    assertThrows(PlatformApiDataValidationException.class, () -> parse(none));
  }

  @Test
  void whatTheTenantHasNotLoadedIsNotAsked() {
    final JsonObject json = body();
    for (final ProfileField field : ProfileField.values()) {
      if (field.isOptional()) {
        json.remove(field.key());
      }
    }
    final var request =
        ProfileRequestParser.parse(
            json.toString(),
            SETTINGS,
            ProfileFixtures.catalogWithoutActivities(),
            "MOBILE",
            ProfileDeclaration.VERSION);
    assertEquals(null, request.profile().get(ProfileField.OCCUPATION));
    assertThrows(PlatformApiDataValidationException.class, () -> parse(json));
  }

  @Test
  void theNoteOfAReviewIsOptionalAndOneLine() {
    assertEquals(null, TransactionProfileAdminApiResource.note(" "));
    assertEquals(
        "ok con recibo", TransactionProfileAdminApiResource.note("{\"note\":\"ok\\ncon recibo\"}"));
  }
}
