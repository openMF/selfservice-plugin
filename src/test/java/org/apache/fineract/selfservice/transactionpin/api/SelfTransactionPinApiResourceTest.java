/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.api;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;
import org.apache.fineract.selfservice.stepup.service.StepUpGuard;
import org.apache.fineract.selfservice.transactionpin.data.TransactionPinResultData;
import org.apache.fineract.selfservice.transactionpin.exception.TransactionPinException;
import org.apache.fineract.selfservice.transactionpin.service.TransactionPinNotifier;
import org.apache.fineract.selfservice.transactionpin.service.TransactionPinPasswordService;
import org.apache.fineract.selfservice.transactionpin.service.TransactionPinService;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/** MX-807: the password is checked before the PIN is set up or changed, never on recovery. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SelfTransactionPinApiResourceTest {

  private static final String ENROLL =
      "{\"pin\":\"284719\",\"confirmPin\":\"284719\",\"password\":\"s3cret\"}";
  private static final String CHANGE =
      "{\"currentPin\":\"284719\",\"newPin\":\"173952\",\"confirmPin\":\"173952\","
          + "\"password\":\"s3cret\"}";
  private static final String RESET = "{\"newPin\":\"284719\",\"confirmPin\":\"284719\"}";

  @Mock private PlatformSelfServiceSecurityContext context;
  @Mock private TransactionPinService pinService;
  @Mock private StepUpGuard stepUpGuard;
  @Mock private TransactionPinNotifier notifier;
  @Mock private TransactionPinPasswordService passwordService;
  @Mock private HttpServletRequest request;
  @Mock private AppSelfServiceUser user;

  private SelfTransactionPinApiResource resource;

  @BeforeEach
  void setUp() {
    when(context.authenticatedSelfServiceUser()).thenReturn(user);
    when(user.getId()).thenReturn(7L);
    final TransactionPinResultData result =
        new TransactionPinResultData("ACTIVE", "2026-12-21T10:00:00");
    when(pinService.enroll(any(), any(), any(), any(), any())).thenReturn(result);
    when(pinService.change(any(), any(), any(), any(), any(), any())).thenReturn(result);
    when(pinService.recover(any(), any(), any(), any(), any())).thenReturn(result);
    resource =
        new SelfTransactionPinApiResource(
            context,
            pinService,
            new TransactionPinDataValidator(
                new org.apache.fineract.infrastructure.core.serialization.FromJsonHelper()),
            stepUpGuard,
            notifier,
            passwordService);
  }

  @Test
  void enroll_checksThePasswordBeforeThePinIsSetUp() {
    resource.enroll(ENROLL, request);

    final InOrder order = inOrder(passwordService, pinService);
    order.verify(passwordService).requireIfEnabled(eq(user), eq("s3cret"), any());
    order.verify(pinService).enroll(eq(7L), eq("284719"), eq("284719"), any(), any());
  }

  @Test
  void enroll_withAWrongPassword_setsNothingUp() {
    doThrow(TransactionPinException.passwordInvalid())
        .when(passwordService)
        .requireIfEnabled(any(), any(), any());

    assertThrows(TransactionPinException.class, () -> resource.enroll(ENROLL, request));

    verifyNoInteractions(pinService, stepUpGuard);
  }

  @Test
  void change_checksThePasswordBeforeThePinIsChanged_andAWrongOneCountsNoPinFailure() {
    resource.change(CHANGE, request);

    final InOrder order = inOrder(passwordService, pinService);
    order.verify(passwordService).requireIfEnabled(eq(user), eq("s3cret"), any());
    order.verify(pinService).change(eq(7L), eq("284719"), eq("173952"), eq("173952"), any(), any());

    doThrow(TransactionPinException.passwordLocked(60))
        .when(passwordService)
        .requireIfEnabled(any(), any(), any());
    org.mockito.Mockito.clearInvocations(pinService);
    assertThrows(TransactionPinException.class, () -> resource.change(CHANGE, request));
    verifyNoInteractions(pinService);
  }

  @Test
  void recovery_doesNotAskForThePassword() {
    resource.resetConfirm(RESET, request);

    verifyNoInteractions(passwordService);
  }

  @Test
  void change_needsTheAuthenticatorOnlyWhenTheTenantAlwaysRequiresIt() {
    final org.mockito.ArgumentCaptor<Runnable> authorize =
        org.mockito.ArgumentCaptor.forClass(Runnable.class);
    resource.change(CHANGE, request);
    verify(pinService).change(any(), any(), any(), any(), any(), authorize.capture());

    authorize.getValue().run();
    verify(stepUpGuard, never()).requireAuthenticatorGrant(any(), any());

    when(pinService.requiresAuthenticator()).thenReturn(true);
    authorize.getValue().run();
    verify(stepUpGuard).requireAuthenticatorGrant(StepUpAction.MANAGE_TRANSACTION_PIN, request);
  }
}
