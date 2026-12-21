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
import org.apache.fineract.selfservice.stepup.api.StepUpDataValidator;
import org.junit.jupiter.api.Test;

class TransactionPinDataValidatorTest {

  private final TransactionPinDataValidator validator =
      new TransactionPinDataValidator(new FromJsonHelper());
  private final StepUpDataValidator stepUpValidator = new StepUpDataValidator(new FromJsonHelper());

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
  void stepUpVerify_acceptsThePinAlone() {
    final StepUpDataValidator.VerifyRequest request =
        stepUpValidator.validateVerify("{\"pin\":\"284719\"}");
    assertEquals("284719", request.pin());
    assertNull(request.otp());
    assertFalse(request.toString().contains("284719"));
  }

  @Test
  void stepUpVerify_refusesThePinTogetherWithAnOtp() {
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> stepUpValidator.validateVerify("{\"pin\":\"284719\",\"otp\":\"123456\"}"));
  }

  @Test
  void stepUpVerify_aTooLongPinIsRefusedWithoutEchoingIt() {
    final PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> stepUpValidator.validateVerify("{\"pin\":\"12345678901234567890\"}"));
    assertNull(ex.getErrors().get(0).getValue());
  }
}
