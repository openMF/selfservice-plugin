/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.stepup.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;
import org.apache.fineract.selfservice.stepup.domain.StepUpChannel;
import org.apache.fineract.selfservice.transactionpin.exception.TransactionPinException;
import org.apache.fineract.selfservice.transactionpin.service.TransactionPinService;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/** The guard when the tenant protects transfers with the transaction PIN. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class StepUpGuardTransactionPinTest {

  private static final String SESSION_TOKEN = "11111111-2222-3333-4444-555555555555";

  @Mock private StepUpSettingsProvider settingsProvider;
  @Mock private StepUpChallengeService challengeService;
  @Mock private PlatformSelfServiceSecurityContext securityContext;
  @Mock private HttpServletRequest request;
  @Mock private TransactionPinService transactionPinService;

  private StepUpGuard guard;

  @BeforeEach
  void setUp() {
    guard =
        new StepUpGuard(
            settingsProvider,
            challengeService,
            securityContext,
            new AuthorizationHeaderStepUpSessionResolver(),
            transactionPinService);
    final AppSelfServiceUser user = mock(AppSelfServiceUser.class);
    when(user.getId()).thenReturn(7L);
    when(securityContext.authenticatedSelfServiceUser()).thenReturn(user);
    // Step-up's own list does not protect transfers: the PIN does.
    when(settingsProvider.current())
        .thenReturn(
            StepUpSettings.fromProperties(
                Map.of("enabled", "true", "protectedActions", "CHANGE_PASSWORD")));
    when(transactionPinService.protects(StepUpAction.TPT_TRANSFER)).thenReturn(true);
    when(transactionPinService.requiresPin(StepUpAction.TPT_TRANSFER)).thenReturn(true);
    when(transactionPinService.protects(StepUpAction.MANAGE_TRANSACTION_PIN)).thenReturn(true);
    when(transactionPinService.additionalFactorReason(eq(7L), any())).thenReturn(Optional.empty());
    final String basic =
        "Basic "
            + Base64.getEncoder()
                .encodeToString(("ana:" + SESSION_TOKEN).getBytes(StandardCharsets.UTF_8));
    when(request.getHeader("Authorization")).thenReturn(basic);
    when(request.getHeader("X-Step-Up-Token")).thenReturn("pin-grant");
    when(request.getRemoteAddr()).thenReturn("10.0.0.9");
  }

  @Test
  void thePinMakesTheTransferProtected() {
    assertTrue(guard.isProtected(StepUpAction.TPT_TRANSFER));
  }

  @Test
  void withoutAToken_asksForThePin() {
    when(request.getHeader("X-Step-Up-Token")).thenReturn(null);
    final TransactionPinException ex =
        assertThrows(
            TransactionPinException.class,
            () ->
                guard.requireIfProtected(
                    StepUpAction.TPT_TRANSFER, request, () -> "hash", BigDecimal.TEN));
    assertEquals("error.msg.selfservice.transaction.authorization.pin.required", ex.getErrorCode());
    assertEquals("TRANSACTION_PIN", ex.getDetails().get("channel"));
    verifyNoInteractions(challengeService);
  }

  @Test
  void consumesOnlyAGrantFromAPinChallenge() {
    guard.requireIfProtected(StepUpAction.TPT_TRANSFER, request, () -> "hash", BigDecimal.TEN);

    verify(challengeService)
        .consumeGrant(
            eq("pin-grant"),
            eq(7L),
            anyString(),
            eq(StepUpAction.TPT_TRANSFER),
            eq("hash"),
            eq(EnumSet.of(StepUpChannel.TRANSACTION_PIN)),
            eq("10.0.0.9"));
  }

  @Test
  void aboveTheThreshold_withoutTheSecondToken_isRefusedBeforeAnythingIsConsumed() {
    when(transactionPinService.additionalFactorReason(eq(7L), any()))
        .thenReturn(Optional.of("amount.threshold"));
    final TransactionPinException ex =
        assertThrows(
            TransactionPinException.class,
            () ->
                guard.requireIfProtected(
                    StepUpAction.TPT_TRANSFER, request, () -> "hash", new BigDecimal("9000")));
    assertEquals(
        "error.msg.selfservice.transaction.authorization.additional.factor.required",
        ex.getErrorCode());
    assertEquals("amount.threshold", ex.getDetails().get("reason"));
    verifyNoInteractions(challengeService);
  }

  @Test
  void aboveTheThreshold_consumesThePinGrantAndAPossessionGrant() {
    when(transactionPinService.additionalFactorReason(eq(7L), any()))
        .thenReturn(Optional.of("amount.threshold"));
    when(request.getHeader("X-Step-Up-Second-Token")).thenReturn("sms-grant");

    guard.requireIfProtected(
        StepUpAction.TPT_TRANSFER, request, () -> "hash", new BigDecimal("9000"));

    verify(challengeService)
        .consumeGrant(
            eq("pin-grant"),
            eq(7L),
            anyString(),
            eq(StepUpAction.TPT_TRANSFER),
            eq("hash"),
            eq(EnumSet.of(StepUpChannel.TRANSACTION_PIN)),
            any());
    verify(challengeService)
        .consumeGrant(
            eq("sms-grant"),
            eq(7L),
            anyString(),
            eq(StepUpAction.TPT_TRANSFER),
            eq("hash"),
            eq(StepUpGuard.POSSESSION_CHANNELS),
            any());
  }

  @Test
  void managingThePin_acceptsOnlyAPossessionGrant() {
    guard.requireIfProtected(StepUpAction.MANAGE_TRANSACTION_PIN, request, () -> "hash");

    verify(challengeService)
        .consumeGrant(
            eq("pin-grant"),
            eq(7L),
            anyString(),
            eq(StepUpAction.MANAGE_TRANSACTION_PIN),
            eq("hash"),
            eq(StepUpGuard.POSSESSION_CHANNELS),
            any());
    verify(challengeService, never())
        .consumeGrant(anyString(), any(), anyString(), any(), anyString(), anyString());
  }
}
