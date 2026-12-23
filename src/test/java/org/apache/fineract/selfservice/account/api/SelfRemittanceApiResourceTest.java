/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.util.Map;
import java.util.function.Supplier;
import org.apache.fineract.infrastructure.core.serialization.DefaultToApiJsonSerializer;
import org.apache.fineract.selfservice.account.data.RemittanceConfirmRequest;
import org.apache.fineract.selfservice.account.data.RemittanceResponse;
import org.apache.fineract.selfservice.account.service.RemittanceService;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;
import org.apache.fineract.selfservice.stepup.service.StepUpGuard;
import org.apache.fineract.selfservice.stepup.service.StepUpPayloadHasher;
import org.apache.fineract.selfservice.transactionpin.exception.TransactionPinException;
import org.apache.fineract.selfservice.transactionpin.service.TransactionAuthorizationGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/** MX-804: sending a remittance needs the transaction PIN (or step-up) authorization. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SelfRemittanceApiResourceTest {

  private static final String BODY =
      "{\"vendor\":\"RIA\",\"operationType\":\"SEND\",\"savingsAccountId\":5,\"amount\":250.50,"
          + "\"currency\":\"USD\",\"recipientFirstName\":\"Luis\",\"bankAccountNo\":\"0001\"}";

  @Mock(answer = Answers.RETURNS_DEEP_STUBS)
  PlatformSelfServiceSecurityContext context;

  @Mock RemittanceService remittanceService;
  @Mock DefaultToApiJsonSerializer<RemittanceResponse> toApiJsonSerializer;
  @Mock TransactionAuthorizationGuard authorizationGuard;
  @Mock StepUpGuard stepUpGuard;
  @Mock HttpServletRequest request;

  @InjectMocks SelfRemittanceApiResource resource;

  @BeforeEach
  void setUp() {
    when(authorizationGuard.requireIfProtected(any(), any(), any(), any())).thenReturn(true);
  }

  @Test
  void confirm_isAuthorizedAgainstTheRealRequestAndItsAmountBeforeAnythingIsSent() {
    resource.confirm(BODY, request);

    final ArgumentCaptor<Supplier<String>> hash = captor();
    verify(authorizationGuard)
        .requireIfProtected(
            eq(StepUpAction.SEND_REMITTANCE),
            eq(request),
            hash.capture(),
            eq(new BigDecimal("250.50")));
    assertEquals(
        StepUpPayloadHasher.hash(
            StepUpAction.SEND_REMITTANCE,
            Map.of(
                "vendor", "RIA",
                "operationType", "SEND",
                "savingsAccountId", "5",
                "amount", "250.5",
                "currency", "USD",
                "recipientFirstName", "Luis",
                "bankAccountNo", "0001")),
        hash.getValue().get());
    verify(stepUpGuard, never()).requireIfProtected(any(), any(), any());
    verify(remittanceService).confirmRemittance(any(RemittanceConfirmRequest.class));
  }

  @Test
  void confirm_withoutAValidAuthorization_sendsNothing() {
    when(authorizationGuard.requireIfProtected(any(), any(), any(), any()))
        .thenThrow(TransactionPinException.authorizationRequired(StepUpAction.SEND_REMITTANCE));

    assertThrows(TransactionPinException.class, () -> resource.confirm(BODY, request));

    verifyNoInteractions(remittanceService);
  }

  @Test
  void confirm_fallsBackToStepUpWhenThePinDoesNotProtectTheAction() {
    when(authorizationGuard.requireIfProtected(any(), any(), any(), any())).thenReturn(false);

    resource.confirm(BODY, request);

    verify(stepUpGuard).requireIfProtected(eq(StepUpAction.SEND_REMITTANCE), eq(request), any());
    verify(remittanceService).confirmRemittance(any(RemittanceConfirmRequest.class));
  }

  @Test
  void confirm_withoutABody_isLeftToTheServiceToRefuse() {
    resource.confirm(null, request);

    verifyNoInteractions(authorizationGuard, stepUpGuard);
    verify(remittanceService).confirmRemittance(null);
  }

  @SuppressWarnings("unchecked")
  private static ArgumentCaptor<Supplier<String>> captor() {
    return ArgumentCaptor.forClass((Class<Supplier<String>>) (Class<?>) Supplier.class);
  }
}
