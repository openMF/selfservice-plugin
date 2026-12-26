/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.stepup.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;
import org.junit.jupiter.api.Test;

class StepUpPayloadHasherTest {

  private static Map<String, String> tpt(
      final String fromId, final String toId, final String amount) {
    final Map<String, String> values = new HashMap<>();
    values.put("fromAccountId", fromId);
    values.put("fromAccountType", "2");
    values.put("toAccountId", toId);
    values.put("toAccountType", "2");
    values.put("transferAmount", amount);
    return values;
  }

  @Test
  void samePayload_givesSameHash_andIsSha256Hex() {
    final String a = StepUpPayloadHasher.hash(StepUpAction.TPT_TRANSFER, tpt("1", "2", "100"));
    final String b = StepUpPayloadHasher.hash(StepUpAction.TPT_TRANSFER, tpt("1", "2", "100"));
    assertEquals(a, b);
    assertEquals(64, a.length());
  }

  @Test
  void changingDestinationAccountChangesTheHash() {
    assertNotEquals(
        StepUpPayloadHasher.hash(StepUpAction.TPT_TRANSFER, tpt("1", "2", "100")),
        StepUpPayloadHasher.hash(StepUpAction.TPT_TRANSFER, tpt("1", "3", "100")));
  }

  @Test
  void changingSourceAccountChangesTheHash() {
    assertNotEquals(
        StepUpPayloadHasher.hash(StepUpAction.TPT_TRANSFER, tpt("1", "2", "100")),
        StepUpPayloadHasher.hash(StepUpAction.TPT_TRANSFER, tpt("9", "2", "100")));
  }

  @Test
  void changingAmountChangesTheHash() {
    assertNotEquals(
        StepUpPayloadHasher.hash(StepUpAction.TPT_TRANSFER, tpt("1", "2", "100")),
        StepUpPayloadHasher.hash(StepUpAction.TPT_TRANSFER, tpt("1", "2", "100.01")));
  }

  @Test
  void amountScaleAndFormattingDoNotChangeTheHash() {
    final String base = StepUpPayloadHasher.hash(StepUpAction.TPT_TRANSFER, tpt("1", "2", "100"));
    assertEquals(
        base, StepUpPayloadHasher.hash(StepUpAction.TPT_TRANSFER, tpt("1", "2", "100.00")));
    assertEquals(
        base, StepUpPayloadHasher.hash(StepUpAction.TPT_TRANSFER, tpt("1", "2", " 100.0 ")));
    assertEquals(
        StepUpPayloadHasher.hash(StepUpAction.TPT_TRANSFER, tpt("1", "2", "0")),
        StepUpPayloadHasher.hash(StepUpAction.TPT_TRANSFER, tpt("1", "2", "0.000")));
  }

  @Test
  void idNormalisationIgnoresDecimalZeroSuffix() {
    assertEquals(
        StepUpPayloadHasher.hash(StepUpAction.TPT_TRANSFER, tpt("1", "2", "5")),
        StepUpPayloadHasher.hash(StepUpAction.TPT_TRANSFER, tpt("1.0", "2", "5")));
  }

  @Test
  void sameFieldsButDifferentAction_giveDifferentHashes() {
    assertNotEquals(
        StepUpPayloadHasher.hash(StepUpAction.TPT_TRANSFER, tpt("1", "2", "100")),
        StepUpPayloadHasher.hash(StepUpAction.OWN_TRANSFER, tpt("1", "2", "100")));
  }

  @Test
  void changePassword_isBoundToTheActionOnly() {
    final String empty = StepUpPayloadHasher.hash(StepUpAction.CHANGE_PASSWORD, Map.of());
    final String withNoise =
        StepUpPayloadHasher.hash(StepUpAction.CHANGE_PASSWORD, Map.of("password", "secret"));
    assertEquals(empty, withNoise, "password content must never influence the hash");
    assertNotEquals(empty, StepUpPayloadHasher.hash(StepUpAction.TPT_TRANSFER, Map.of()));
  }

  @Test
  void confirmTransfer_normalisesWhitespaceAndCaseOfCodes() {
    final Map<String, String> a = new HashMap<>();
    a.put("fromAccount", "000000026");
    a.put("toAccount", "CR05 0152 0200 1026 2840 66");
    a.put("transferType", "same_bank");
    a.put("currencyCode", "crc");
    a.put("transferAmount", "10.50");
    final Map<String, String> b = new HashMap<>();
    b.put("fromAccount", " 000000026 ");
    b.put("toAccount", "CR05015202001026284066");
    b.put("transferType", "SAME_BANK");
    b.put("currencyCode", "CRC");
    b.put("transferAmount", "10.5");
    assertEquals(
        StepUpPayloadHasher.hash(StepUpAction.CONFIRM_TRANSFER, a),
        StepUpPayloadHasher.hash(StepUpAction.CONFIRM_TRANSFER, b));
  }

  @Test
  void delimiterInjection_cannotForgeAnotherFieldSplit() {
    // A text value that tries to smuggle a second field into the canonical string.
    final Map<String, String> honest = new HashMap<>();
    honest.put("fromAccount", "A");
    honest.put("toAccount", "B");
    honest.put("transferType", "SAME_BANK");
    honest.put("transferAmount", "1");

    final Map<String, String> forged = new HashMap<>();
    forged.put("fromAccount", "A|fromAccountType=|toAccount=B");
    forged.put("transferType", "SAME_BANK");
    forged.put("transferAmount", "1");

    assertNotEquals(
        StepUpPayloadHasher.hash(StepUpAction.CONFIRM_TRANSFER, honest),
        StepUpPayloadHasher.hash(StepUpAction.CONFIRM_TRANSFER, forged));
    assertTrue(
        StepUpPayloadHasher.canonicalize(StepUpAction.CONFIRM_TRANSFER, forged)
            .contains("\\|fromAccountType\\=\\|toAccount\\=B"));
  }

  @Test
  void missingRequiredFields_areReported() {
    final Map<String, String> values = new HashMap<>();
    values.put("fromAccountId", "1");
    values.put("transferAmount", " ");
    final List<String> missing =
        StepUpPayloadHasher.missingRequiredFields(StepUpAction.TPT_TRANSFER, values);
    assertEquals(
        List.of("fromAccountType", "toAccountId", "toAccountType", "transferAmount"), missing);
    assertTrue(
        StepUpPayloadHasher.missingRequiredFields(StepUpAction.CHANGE_PASSWORD, Map.of())
            .isEmpty());
  }

  @Test
  void valuesFromJson_readsPrimitivesAndKeepsNonPrimitivesAsJsonText() {
    final JsonObject json =
        JsonParser.parseString(
                "{\"fromAccountId\":12,\"fromAccountType\":2,\"toAccountId\":\"7\","
                    + "\"toAccountType\":{\"x\":1},\"transferAmount\":100.50,\"ignored\":\"y\"}")
            .getAsJsonObject();
    final Map<String, String> values =
        StepUpPayloadHasher.valuesFromJson(StepUpAction.TPT_TRANSFER, json);
    assertEquals("12", values.get("fromAccountId"));
    assertEquals("7", values.get("toAccountId"));
    assertEquals("100.50", values.get("transferAmount"));
    assertEquals("{\"x\":1}", values.get("toAccountType"));
    assertTrue(!values.containsKey("ignored"));
    // A non-primitive id can never hash like a valid numeric id.
    assertNotEquals(
        StepUpPayloadHasher.hash(StepUpAction.TPT_TRANSFER, values),
        StepUpPayloadHasher.hash(StepUpAction.TPT_TRANSFER, tpt("12", "7", "100.5")));
  }

  @Test
  void jsonAndMapRoute_produceTheSameHashForTheSamePayload() {
    final JsonObject json =
        JsonParser.parseString(
                "{\"fromAccountId\":1,\"fromAccountType\":2,\"toAccountId\":2,"
                    + "\"toAccountType\":2,\"transferAmount\":100}")
            .getAsJsonObject();
    assertEquals(
        StepUpPayloadHasher.hash(
            StepUpAction.TPT_TRANSFER,
            StepUpPayloadHasher.valuesFromJson(StepUpAction.TPT_TRANSFER, json)),
        StepUpPayloadHasher.hash(StepUpAction.TPT_TRANSFER, tpt("1", "2", "100")));
  }

  // Beneficiaries (MX-803) -----------------------------------------------------------------------

  private static String hashOf(final StepUpAction action, final String json) {
    final JsonObject body = JsonParser.parseString(json).getAsJsonObject();
    return StepUpPayloadHasher.hash(action, StepUpPayloadHasher.valuesFromJson(action, body));
  }

  private static final String BENEFICIARY =
      "{\"name\":\"Ana P\",\"officeName\":\"Head\",\"accountNumber\":\"001\","
          + "\"accountType\":2,\"paymentType\":\"SINPE\",\"transferLimit\":500,"
          + "\"destinationIban\":\"CR0000000000000000001\",\"locale\":\"en\"}";

  @Test
  void addBeneficiary_isBoundToEveryDestinationField_butNotToTheLocaleOrKeyOrder() {
    final String base = hashOf(StepUpAction.ADD_BENEFICIARY, BENEFICIARY);

    assertEquals(
        base,
        hashOf(
            StepUpAction.ADD_BENEFICIARY,
            "{\"transferLimit\":\"500.00\",\"destinationIban\":\"CR0000000000000000001\","
                + "\"paymentType\":\"SINPE\",\"accountType\":\"2\",\"accountNumber\":\"001\","
                + "\"officeName\":\"Head\",\"name\":\"Ana P\",\"locale\":\"es\"}"));
    assertNotEquals(
        base,
        hashOf(
            StepUpAction.ADD_BENEFICIARY,
            BENEFICIARY.replace("CR0000000000000000001", "CR0000000000000000002")));
    assertNotEquals(base, hashOf(StepUpAction.ADD_BENEFICIARY, BENEFICIARY.replace("500", "5000")));
    assertNotEquals(
        base, hashOf(StepUpAction.ADD_BENEFICIARY, BENEFICIARY.replace("\"SINPE\"", "\"PIN\"")));
  }

  @Test
  void updateAndDeleteBeneficiary_areBoundToTheBeneficiaryAndTheNewValues() {
    final String update = "{\"beneficiaryId\":7,\"name\":\"Ana\",\"transferLimit\":100}";
    final String base = hashOf(StepUpAction.UPDATE_BENEFICIARY, update);

    assertNotEquals(base, hashOf(StepUpAction.UPDATE_BENEFICIARY, update.replace("7", "8")));
    assertNotEquals(base, hashOf(StepUpAction.UPDATE_BENEFICIARY, update.replace("100", "101")));
    assertNotEquals(base, hashOf(StepUpAction.UPDATE_BENEFICIARY, update.replace("Ana", "Eve")));
    assertNotEquals(
        hashOf(StepUpAction.DELETE_BENEFICIARY, "{\"beneficiaryId\":7}"),
        hashOf(StepUpAction.DELETE_BENEFICIARY, "{\"beneficiaryId\":8}"));
    // One action's grant can never serve another.
    assertNotEquals(
        hashOf(StepUpAction.DELETE_BENEFICIARY, "{\"beneficiaryId\":7}"),
        hashOf(StepUpAction.UPDATE_BENEFICIARY, "{\"beneficiaryId\":7}"));
  }

  @Test
  void theAmountOfABeneficiaryActionIsItsTransferLimit() {
    assertEquals("transferLimit", StepUpAction.ADD_BENEFICIARY.amountField());
    assertEquals("transferLimit", StepUpAction.UPDATE_BENEFICIARY.amountField());
    assertEquals("transferAmount", StepUpAction.TPT_TRANSFER.amountField());
  }

  // Remittance (MX-804) --------------------------------------------------------------------------

  private static final String REMITTANCE =
      "{\"vendor\":\"RIA\",\"operationType\":\"SEND\",\"savingsAccountId\":5,"
          + "\"amount\":250.5,\"currency\":\"usd\",\"countryTo\":\"MX\","
          + "\"recipientFirstName\":\"Luis\",\"recipientLastName\":\"Mora\","
          + "\"recipientDocumentNumber\":\"123\",\"bankAccountNo\":\"0001\","
          + "\"senderPhone\":\"555\",\"transferReason\":\"family\"}";

  @Test
  void sendRemittance_isBoundToTheAccountTheAmountAndTheRecipient() {
    final String base = hashOf(StepUpAction.SEND_REMITTANCE, REMITTANCE);

    // Amount scale and currency case do not matter; sender details and the reason are not bound.
    assertEquals(
        base,
        hashOf(
            StepUpAction.SEND_REMITTANCE,
            REMITTANCE
                .replace("250.5", "250.50")
                .replace("usd", "USD")
                .replace("\"senderPhone\":\"555\"", "\"senderPhone\":\"999\"")
                .replace("family", "gift")));
    assertNotEquals(
        base, hashOf(StepUpAction.SEND_REMITTANCE, REMITTANCE.replace("250.5", "2505")));
    assertNotEquals(
        base, hashOf(StepUpAction.SEND_REMITTANCE, REMITTANCE.replace("\"Mora\"", "\"Soto\"")));
    assertNotEquals(
        base, hashOf(StepUpAction.SEND_REMITTANCE, REMITTANCE.replace("\"0001\"", "\"0002\"")));
    assertNotEquals(
        base,
        hashOf(
            StepUpAction.SEND_REMITTANCE,
            REMITTANCE.replace("\"savingsAccountId\":5", "\"savingsAccountId\":6")));
    assertEquals("amount", StepUpAction.SEND_REMITTANCE.amountField());
  }

  @Test
  void transactionProfileUpdate_bindsEveryDeclaredValue() {
    final String profile =
        "{\"accountReasons\":[\"SAVINGS\"],\"incomeAmount\":5000,\"incomePeriod\":\"MONTHLY\","
            + "\"sourceOfFunds\":\"SALARY\",\"monthlyExpenses\":8000,\"depositCount\":\"DC1\","
            + "\"depositAmount\":\"DA1\",\"withdrawalCount\":\"WC1\",\"withdrawalAmount\":\"WA1\","
            + "\"depositMethods\":[\"CASH\",\"TRANSFER\"],\"withdrawalMethods\":[\"CHECK\"],"
            + "\"internationalTransfers\":false,\"occupation\":\"EMPLOYEE\","
            + "\"activitySector\":\"S1\",\"economicActivity\":\"0111\"}";
    final String base = hashOf(StepUpAction.UPDATE_TRANSACTION_PROFILE, profile);
    assertEquals(
        base,
        hashOf(StepUpAction.UPDATE_TRANSACTION_PROFILE, profile.replace("5000,", "5000.00,")));
    for (final String value :
        List.of(
            "SAVINGS",
            "5000",
            "MONTHLY",
            "SALARY",
            "8000",
            "DC1",
            "DA1",
            "WC1",
            "WA1",
            "CASH",
            "CHECK",
            "false",
            "EMPLOYEE",
            "S1",
            "0111")) {
      assertNotEquals(
          base,
          hashOf(StepUpAction.UPDATE_TRANSACTION_PROFILE, profile.replace(value, "77")),
          value);
    }
  }
  @Test
  void extremeNumericExponentsDoNotExpandDuringCanonicalization() {
    final String canonical =
        StepUpPayloadHasher.canonicalize(
            StepUpAction.TPT_TRANSFER, tpt("1e10000", "2", "1e10000"));
    assertTrue(canonical.length() < 300);
    assertTrue(canonical.contains("1e10000"));
    assertNotEquals(
        StepUpPayloadHasher.hash(StepUpAction.TPT_TRANSFER, tpt("1", "2", "1")),
        StepUpPayloadHasher.hash(StepUpAction.TPT_TRANSFER, tpt("1e10000", "2", "1e10000")));
  }
}
