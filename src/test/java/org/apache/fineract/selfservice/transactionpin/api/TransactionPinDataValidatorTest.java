/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;
import org.junit.jupiter.api.Test;

class TransactionPinDataValidatorTest {

  private final TransactionPinDataValidator validator =
      new TransactionPinDataValidator(new FromJsonHelper());

  @Test
  void enroll_readsPinAndConfirmation() {
    final TransactionPinDataValidator.NewPinRequest request =
        validator.validateEnroll("{\"pin\":\"284719\",\"confirmPin\":\"284719\"}");
    assertEquals("284719", request.pin());
    assertEquals("284719", request.confirmation());
    assertFalse(request.toString().contains("284719"));
  }

  @Test
  void rejectedValuesAreNeverEchoed() {
    final PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () ->
                validator.validateChange(
                    "{\"currentPin\":\"28471928471928471\",\"newPin\":\"\",\"confirmPin\":\"1\"}"));
    for (final ApiParameterError error : ex.getErrors()) {
      assertNull(error.getValue());
      assertFalse(String.valueOf(error.getDefaultUserMessage()).contains("2847192847"));
    }
    assertEquals(2, ex.getErrors().size());
  }

  @Test
  void challenge_readsTheOperationAndItsPayload() {
    final TransactionPinDataValidator.ChallengeRequest request =
        validator.validateChallenge(
            "{\"operationType\":\"tpt_transfer\",\"payload\":{\"fromAccountId\":\"1\","
                + "\"fromAccountType\":\"2\",\"toAccountId\":\"3\",\"toAccountType\":\"2\","
                + "\"transferAmount\":\"150.50\"}}");
    assertEquals(StepUpAction.TPT_TRANSFER, request.operation());
    assertEquals("150.5", request.payloadValues().get("transferAmount").replaceAll("0+$", ""));
  }

  @Test
  void challenge_readsTheDisplayDetails() {
    final TransactionPinDataValidator.ChallengeRequest request =
        validator.validateChallenge(
            "{\"operationType\":\"tpt_transfer\",\"payload\":{\"fromAccountId\":\"1\","
                + "\"fromAccountType\":\"2\",\"toAccountId\":\"3\",\"toAccountType\":\"2\","
                + "\"transferAmount\":\"150\"},\"details\":{\"amount\":\"150.00\","
                + "\"currency\":\"USD\",\"destinationLabel\":\" ****4321 \",\"fee\":\"\"}}");
    assertEquals("150.00", request.details().get("amount"));
    assertEquals("****4321", request.details().get("destinationLabel"));
    assertFalse(request.details().containsKey("fee"));
  }

  @Test
  void challenge_refusesBadDetails() {
    final String payload =
        "\"payload\":{\"fromAccountId\":\"1\",\"fromAccountType\":\"2\",\"toAccountId\":\"3\","
            + "\"toAccountType\":\"2\",\"transferAmount\":\"1\"}";
    for (final String details :
        new String[] {
          "{\"unknown\":\"x\"}",
          "{\"amount\":150}",
          "{\"amount\":{\"a\":\"b\"}}",
          "{\"reference\":\"" + "x".repeat(101) + "\"}",
          "\"text\""
        }) {
      assertThrows(
          PlatformApiDataValidationException.class,
          () ->
              validator.validateChallenge(
                  "{\"operationType\":\"TPT_TRANSFER\","
                      + payload
                      + ",\"details\":"
                      + details
                      + "}"),
          details);
    }
  }

  @Test
  void challenge_refusesMissingPayloadFields_unknownOperations_andThePinsOwnManagement() {
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> validator.validateChallenge("{\"operationType\":\"TPT_TRANSFER\",\"payload\":{}}"));
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> validator.validateChallenge("{\"operationType\":\"NOPE\"}"));
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> validator.validateChallenge("{\"operationType\":\"MANAGE_TRANSACTION_PIN\"}"));
    assertThrows(PlatformApiDataValidationException.class, () -> validator.validateChallenge("{}"));
  }

  @Test
  void verifyPin_readsThePin_andNeverEchoesARejectedValue() {
    assertEquals("284719", validator.validateVerifyPin("{\"pin\":\"284719\"}"));
    final PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> validator.validateVerifyPin("{\"pin\":\"12345678901234567890\"}"));
    assertNull(ex.getErrors().get(0).getValue());
  }

  @Test
  void enrollAndChange_carryTheAccountPasswordUntouched() {
    final TransactionPinDataValidator.NewPinRequest enroll =
        validator.validateEnroll(
            "{\"pin\":\"284719\",\"confirmPin\":\"284719\",\"password\":\" my pass \"}");
    assertEquals(" my pass ", enroll.password());
    assertFalse(enroll.toString().contains("my pass"));

    final TransactionPinDataValidator.ChangePinRequest change =
        validator.validateChange(
            "{\"currentPin\":\"284719\",\"newPin\":\"173952\",\"confirmPin\":\"173952\","
                + "\"password\":\"s3cret\"}");
    assertEquals("s3cret", change.password());
    assertFalse(change.toString().contains("s3cret"));
  }

  @Test
  void thePasswordIsOptionalHere_theServiceDecidesWhetherItIsRequired() {
    assertNull(
        validator.validateEnroll("{\"pin\":\"284719\",\"confirmPin\":\"284719\"}").password());
  }

  @Test
  void aTooLongPasswordIsRefusedWithoutEchoingIt_andRecoveryTakesNoPassword() {
    final String longPassword = "p".repeat(300);
    final PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () ->
                validator.validateEnroll(
                    "{\"pin\":\"284719\",\"confirmPin\":\"284719\",\"password\":\""
                        + longPassword
                        + "\"}"));
    for (final ApiParameterError error : ex.getErrors()) {
      assertNull(error.getValue());
      assertFalse(String.valueOf(error.getDefaultUserMessage()).contains("pppp"));
    }
    assertThrows(
        org.apache.fineract.infrastructure.core.exception.UnsupportedParameterException.class,
        () ->
            validator.validateReset(
                "{\"newPin\":\"284719\",\"confirmPin\":\"284719\",\"password\":\"x\"}"));
  }
}
