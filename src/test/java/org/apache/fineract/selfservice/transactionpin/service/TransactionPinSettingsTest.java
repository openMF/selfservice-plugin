/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;
import org.junit.jupiter.api.Test;

class TransactionPinSettingsTest {

  @Test
  void defaultsMatchTheSpecificationAndAreOff() {
    final TransactionPinSettings s = TransactionPinSettings.defaults();
    assertFalse(s.enabled());
    assertEquals(5, s.maxAttempts());
    assertEquals(1800, s.lockoutSeconds());
    assertEquals(120, s.challengeTtlSeconds());
    assertEquals(60, s.grantTtlSeconds());
    assertEquals(3, s.historySize());
    assertNull(s.additionalFactorThreshold());
    assertEquals(
        Set.of(
            StepUpAction.TPT_TRANSFER,
            StepUpAction.OWN_TRANSFER,
            StepUpAction.CONFIRM_TRANSFER,
            StepUpAction.APPROVE_SECOND_SIGNATURE,
            StepUpAction.ADD_BENEFICIARY,
            StepUpAction.UPDATE_BENEFICIARY,
            StepUpAction.DELETE_BENEFICIARY,
            StepUpAction.SEND_REMITTANCE,
            StepUpAction.UPDATE_TRANSACTION_PROFILE),
        s.protectedActions());
    assertFalse(s.requiresPin(StepUpAction.TPT_TRANSFER));
  }

  @Test
  void enabledRequiresThePinOnlyForTheConfiguredTransfers() {
    final TransactionPinSettings s =
        TransactionPinSettings.fromProperties(
            Map.of("enabled", "true", "protectedActions", "tpt_transfer, bogus"));
    assertTrue(s.requiresPin(StepUpAction.TPT_TRANSFER));
    assertFalse(s.requiresPin(StepUpAction.OWN_TRANSFER));
  }

  @Test
  void pinManagementAndPasswordChangeCanNeverBeAuthorisedByThePin() {
    final TransactionPinSettings s =
        TransactionPinSettings.fromProperties(
            Map.of(
                "enabled",
                "true",
                "protectedActions",
                "MANAGE_TRANSACTION_PIN,RESET_TRANSACTION_PIN,CHANGE_PASSWORD,MANAGE_AUTHENTICATOR"));
    assertTrue(s.protectedActions().isEmpty());
  }

  @Test
  void outOfRangeValuesAreClampedNotTrusted() {
    final TransactionPinSettings s =
        TransactionPinSettings.fromProperties(
            Map.of(
                "maxAttempts", "1000",
                "lockoutSeconds", "1",
                "grantTtlSeconds", "999999",
                "historySize", "-4",
                "challengeTtlSeconds", "abc"));
    assertEquals(10, s.maxAttempts());
    assertEquals(60, s.lockoutSeconds());
    assertEquals(300, s.grantTtlSeconds());
    assertEquals(0, s.historySize());
    assertEquals(120, s.challengeTtlSeconds());
  }

  @Test
  void oversizedIntegersAreClampedWithoutTreatingMalformedValuesAsNumbers() {
    final TransactionPinSettings s =
        TransactionPinSettings.fromProperties(
            Map.of(
                "maxAttempts", "999999999999999999999999999999",
                "lockoutSeconds", "-999999999999999999999999999999",
                "historySize", "999999999999999999999999x",
                "grantTtlSeconds", "+999999999999999999999999"));
    assertEquals(10, s.maxAttempts());
    assertEquals(60, s.lockoutSeconds());
    assertEquals(3, s.historySize());
    assertEquals(300, s.grantTtlSeconds());
  }

  @Test
  void amountThresholdIsInclusiveAndOptional() {
    final TransactionPinSettings s =
        TransactionPinSettings.fromProperties(Map.of("additionalFactorThreshold", "5000.00"));
    assertTrue(s.amountNeedsAdditionalFactor(new BigDecimal("5000")));
    assertTrue(s.amountNeedsAdditionalFactor(new BigDecimal("7500.10")));
    assertFalse(s.amountNeedsAdditionalFactor(new BigDecimal("4999.99")));
    assertFalse(s.amountNeedsAdditionalFactor(null));
    assertFalse(
        TransactionPinSettings.fromProperties(Map.of("additionalFactorThreshold", ""))
            .amountNeedsAdditionalFactor(new BigDecimal("1000000")));
    assertNull(
        TransactionPinSettings.fromProperties(Map.of("additionalFactorThreshold", "-1"))
            .additionalFactorThreshold());
  }

  @Test
  void dailyThreshold_isInclusive_optional_andOnlyForOperationsThatMoveMoney() {
    final TransactionPinSettings s =
        TransactionPinSettings.fromProperties(Map.of("additionalFactorDailyThreshold", "1000"));
    assertTrue(s.dailyTotalNeedsAdditionalFactor(new BigDecimal("1000.00")));
    assertFalse(s.dailyTotalNeedsAdditionalFactor(new BigDecimal("999.99")));
    assertTrue(s.countsTowardsDailyTotal(StepUpAction.APPROVE_SECOND_SIGNATURE, BigDecimal.ONE));
    assertFalse(s.countsTowardsDailyTotal(StepUpAction.UPDATE_BENEFICIARY, BigDecimal.ONE));
    assertFalse(s.countsTowardsDailyTotal(StepUpAction.TPT_TRANSFER, null));

    final TransactionPinSettings off = TransactionPinSettings.defaults();
    assertNull(off.additionalFactorDailyThreshold());
    assertFalse(off.dailyTotalNeedsAdditionalFactor(new BigDecimal("1000000")));
    assertFalse(off.countsTowardsDailyTotal(StepUpAction.TPT_TRANSFER, BigDecimal.ONE));
  }

  @Test
  void passwordReauthentication_isOnByDefault_andCanBeSwitchedOffAndTuned() {
    final TransactionPinSettings defaults = TransactionPinSettings.defaults();
    assertTrue(defaults.requirePasswordReauthentication());
    assertEquals(5, defaults.passwordMaxAttempts());
    assertEquals(900, defaults.passwordLockoutSeconds());

    assertFalse(
        TransactionPinSettings.fromProperties(Map.of("requirePasswordReauthentication", " False "))
            .requirePasswordReauthentication());
    // Anything that is not an explicit "false" keeps the check on.
    assertTrue(
        TransactionPinSettings.fromProperties(Map.of("requirePasswordReauthentication", "nope"))
            .requirePasswordReauthentication());
    final TransactionPinSettings clamped =
        TransactionPinSettings.fromProperties(
            Map.of("passwordMaxAttempts", "1", "passwordLockoutSeconds", "5"));
    assertEquals(3, clamped.passwordMaxAttempts());
    assertEquals(60, clamped.passwordLockoutSeconds());
  }

  @Test
  void authenticatorAlways_isOffByDefault_andProtectsEveryOperationAndThePasswordChange() {
    assertFalse(TransactionPinSettings.defaults().authenticatorAlways());

    final TransactionPinSettings s =
        TransactionPinSettings.fromProperties(
            Map.of(
                "enabled", "true",
                "authenticatorAlways", "true",
                "protectedActions", "TPT_TRANSFER"));

    assertTrue(s.requiresPin(StepUpAction.TPT_TRANSFER));
    assertTrue(s.requiresPin(StepUpAction.OWN_TRANSFER));
    assertTrue(s.requiresPin(StepUpAction.DELETE_BENEFICIARY));
    assertTrue(s.requiresPin(StepUpAction.CHANGE_PASSWORD));
    assertFalse(s.requiresPin(StepUpAction.MANAGE_TRANSACTION_PIN));
    assertFalse(s.requiresPin(StepUpAction.MANAGE_AUTHENTICATOR));
  }
}
