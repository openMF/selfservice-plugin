/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
    ProfileFixtures.values().forEach((field, value) -> json.addProperty(field.key(), value));
    json.addProperty("requestId", "aaaaaaaa-1");
    json.addProperty("declarationAccepted", true);
    json.addProperty("declarationVersion", ProfileDeclaration.VERSION);
    return json;
  }

  private static ProfileRequestParser.ProfileRequest parse(final JsonObject json) {
    return ProfileRequestParser.parse(
        json.toString(), SETTINGS, "MOBILE", ProfileDeclaration.VERSION);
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
    refused("economicActivity", "ASTRONAUT");
    refused("sourceOfFunds", null);
    refused("monthlyIncome", "10000000.01");
    refused("monthlyDepositCount", "501");
    refused("clientId", "7");
  }

  @Test
  void operationsAndTheirAmountGoTogether() {
    refused(ProfileField.MONTHLY_DEPOSIT_COUNT.key(), "0");
    refused(ProfileField.MONTHLY_WITHDRAWAL_AMOUNT.key(), "0");
    final JsonObject none = body();
    none.addProperty("monthlyWithdrawalCount", 0);
    none.addProperty("monthlyWithdrawalAmount", 0);
    assertEquals("0", parse(none).profile().get(ProfileField.MONTHLY_WITHDRAWAL_AMOUNT));
  }

  @Test
  void theNoteOfAReviewIsOptionalAndOneLine() {
    assertEquals(null, TransactionProfileAdminApiResource.note(" "));
    assertEquals(
        "ok con recibo", TransactionProfileAdminApiResource.note("{\"note\":\"ok\\ncon recibo\"}"));
  }
}
