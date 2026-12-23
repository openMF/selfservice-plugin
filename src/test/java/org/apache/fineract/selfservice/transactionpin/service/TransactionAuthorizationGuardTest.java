/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;
import org.apache.fineract.selfservice.stepup.exception.StepUpException;
import org.apache.fineract.selfservice.stepup.service.AuthorizationHeaderStepUpSessionResolver;
import org.apache.fineract.selfservice.transactionpin.exception.TransactionPinException;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TransactionAuthorizationGuardTest {

  private static final String SESSION_TOKEN = "11111111-2222-3333-4444-555555555555";

  @Mock private TransactionPinService pinService;
  @Mock private TransactionAuthorizationService authorizationService;
  @Mock private PlatformSelfServiceSecurityContext securityContext;
  @Mock private HttpServletRequest request;

  private TransactionAuthorizationGuard guard;

  @BeforeEach
  void setUp() {
    guard =
        new TransactionAuthorizationGuard(
            pinService,
            authorizationService,
            securityContext,
            new AuthorizationHeaderStepUpSessionResolver());
    final AppSelfServiceUser user = mock(AppSelfServiceUser.class);
    when(user.getId()).thenReturn(7L);
    when(securityContext.authenticatedSelfServiceUser()).thenReturn(user);
    when(pinService.requiresPin(StepUpAction.TPT_TRANSFER)).thenReturn(true);
    when(request.getHeader("Authorization"))
        .thenReturn(
            "Basic "
                + Base64.getEncoder()
                    .encodeToString(SESSION_TOKEN.getBytes(StandardCharsets.UTF_8)));
    when(request.getHeader("X-Transaction-Authorization")).thenReturn("auth-token");
    when(request.getRemoteAddr()).thenReturn("10.0.0.9");
  }

  @Test
  void anOperationThePinDoesNotProtect_isLeftToTheCaller() {
    assertFalse(
        guard.requireIfProtected(
            StepUpAction.CHANGE_PASSWORD, request, () -> "hash", BigDecimal.ONE));
    verifyNoInteractions(authorizationService);
  }

  @Test
  void withoutAToken_theOperationIsRefusedBeforeAnythingIsConsumed() {
    when(request.getHeader("X-Transaction-Authorization")).thenReturn(null);
    final TransactionPinException e =
        assertThrows(
            TransactionPinException.class,
            () ->
                guard.requireIfProtected(
                    StepUpAction.TPT_TRANSFER, request, () -> "hash", BigDecimal.TEN));
    assertEquals("error.msg.selfservice.transaction.authorization.required", e.getErrorCode());
    assertEquals(403, e.getHttpStatus());
    verifyNoInteractions(authorizationService);
  }

  @Test
  void withoutASessionToken_isRefused() {
    when(request.getHeader("Authorization")).thenReturn(null);
    assertThrows(
        StepUpException.class,
        () ->
            guard.requireIfProtected(
                StepUpAction.TPT_TRANSFER, request, () -> "hash", BigDecimal.TEN));
    verifyNoInteractions(authorizationService);
  }

  @Test
  void consumesTheGrantForTheRealRequest() {
    assertTrue(
        guard.requireIfProtected(
            StepUpAction.TPT_TRANSFER, request, () -> "hash", new BigDecimal("42")));
    verify(authorizationService)
        .consume(
            eq("auth-token"),
            eq(7L),
            anyString(),
            eq(StepUpAction.TPT_TRANSFER),
            eq("hash"),
            eq(new BigDecimal("42")),
            any());
  }
}
