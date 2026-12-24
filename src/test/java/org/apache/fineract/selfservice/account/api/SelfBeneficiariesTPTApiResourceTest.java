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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.util.Map;
import java.util.function.Supplier;
import org.apache.fineract.infrastructure.core.api.JsonCommand;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.serialization.DefaultToApiJsonSerializer;
import org.apache.fineract.selfservice.account.data.SelfBeneficiariesTPTData;
import org.apache.fineract.selfservice.account.data.SelfBeneficiariesTPTDataValidator;
import org.apache.fineract.selfservice.account.service.SelfBeneficiariesTPTWritePlatformService;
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

/** MX-803: beneficiary changes need the transaction PIN (or step-up) authorization. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SelfBeneficiariesTPTApiResourceTest {

  private static final String ADD =
      "{\"name\":\"Ana P\",\"officeName\":\"Head\",\"accountNumber\":\"001\",\"accountType\":2,"
          + "\"paymentType\":\"SAME_BANK\",\"transferLimit\":750,\"locale\":\"en\"}";

  @Mock(answer = Answers.RETURNS_DEEP_STUBS)
  PlatformSelfServiceSecurityContext context;

  @Mock SelfBeneficiariesTPTWritePlatformService writePlatformService;
  @Mock DefaultToApiJsonSerializer<SelfBeneficiariesTPTData> toApiJsonSerializer;
  @Mock SelfBeneficiariesTPTDataValidator dataValidator;
  @Mock TransactionAuthorizationGuard authorizationGuard;
  @Mock StepUpGuard stepUpGuard;
  @Mock HttpServletRequest request;

  @InjectMocks SelfBeneficiariesTPTApiResource resource;

  @BeforeEach
  void setUp() {
    when(authorizationGuard.requireIfProtected(any(), any(), any(), any())).thenReturn(true);
    final CommandProcessingResult result = mock(CommandProcessingResult.class);
    when(writePlatformService.add(any())).thenReturn(result);
    when(writePlatformService.update(any(), any())).thenReturn(result);
    when(writePlatformService.delete(any(), any())).thenReturn(result);
  }

  @Test
  void add_isAuthorizedAgainstTheRealBodyAndItsLimitBeforeAnythingIsWritten() {
    resource.add(ADD, request);

    final ArgumentCaptor<Supplier<String>> hash = captor();
    verify(authorizationGuard)
        .requireIfProtected(
            eq(StepUpAction.ADD_BENEFICIARY),
            eq(request),
            hash.capture(),
            eq(new BigDecimal("750")));
    assertEquals(
        StepUpPayloadHasher.hash(
            StepUpAction.ADD_BENEFICIARY,
            Map.of(
                "name", "Ana P",
                "officeName", "Head",
                "accountNumber", "001",
                "accountType", "2",
                "paymentType", "SAME_BANK",
                "transferLimit", "750")),
        hash.getValue().get());
    verify(stepUpGuard, never()).requireIfProtected(any(), any(), any());
    verify(writePlatformService).add(any(JsonCommand.class));
  }

  @Test
  void add_withoutAValidAuthorization_writesNothing() {
    when(authorizationGuard.requireIfProtected(any(), any(), any(), any()))
        .thenThrow(TransactionPinException.authorizationRequired(StepUpAction.ADD_BENEFICIARY));

    assertThrows(TransactionPinException.class, () -> resource.add(ADD, request));

    verifyNoInteractions(writePlatformService);
  }

  @Test
  void add_withAMalformedBody_doesNotUseUpAnAuthorization() {
    when(dataValidator.validateForCreate(any()))
        .thenThrow(mock(PlatformApiDataValidationException.class));

    assertThrows(PlatformApiDataValidationException.class, () -> resource.add(ADD, request));

    verifyNoInteractions(authorizationGuard, writePlatformService);
  }

  @Test
  void add_fallsBackToStepUpWhenThePinDoesNotProtectTheAction() {
    when(authorizationGuard.requireIfProtected(any(), any(), any(), any())).thenReturn(false);

    resource.add(ADD, request);

    verify(stepUpGuard).requireIfProtected(eq(StepUpAction.ADD_BENEFICIARY), eq(request), any());
    verify(writePlatformService).add(any(JsonCommand.class));
  }

  @Test
  void update_isBoundToThePathBeneficiaryAndTheNewValues() {
    resource.update(7L, "{\"name\":\"Ana\",\"transferLimit\":900}", request);

    final ArgumentCaptor<Supplier<String>> hash = captor();
    verify(authorizationGuard)
        .requireIfProtected(
            eq(StepUpAction.UPDATE_BENEFICIARY),
            eq(request),
            hash.capture(),
            eq(new BigDecimal("900")));
    assertEquals(
        StepUpPayloadHasher.hash(
            StepUpAction.UPDATE_BENEFICIARY,
            Map.of("beneficiaryId", "7", "name", "Ana", "transferLimit", "900")),
        hash.getValue().get());
    verify(writePlatformService).update(eq(7L), any(JsonCommand.class));
  }

  @Test
  void aRenameOnlyUpdate_stillNeedsTheAuthorization_withoutAnAmount() {
    resource.update(7L, "{\"name\":\"Eve\"}", request);

    verify(authorizationGuard)
        .requireIfProtected(eq(StepUpAction.UPDATE_BENEFICIARY), eq(request), any(), eq(null));
  }

  @Test
  void delete_isBoundToThePathBeneficiary_andRefusedWithoutAuthorization() {
    resource.delete(7L, null, request);

    final ArgumentCaptor<Supplier<String>> hash = captor();
    verify(authorizationGuard)
        .requireIfProtected(
            eq(StepUpAction.DELETE_BENEFICIARY), eq(request), hash.capture(), eq(null));
    assertEquals(
        StepUpPayloadHasher.hash(StepUpAction.DELETE_BENEFICIARY, Map.of("beneficiaryId", "7")),
        hash.getValue().get());
    verify(writePlatformService).delete(eq(7L), any(JsonCommand.class));
  }

  @Test
  void delete_withoutAValidAuthorization_deletesNothing() {
    when(authorizationGuard.requireIfProtected(any(), any(), any(), any()))
        .thenThrow(TransactionPinException.authorizationRequired(StepUpAction.DELETE_BENEFICIARY));

    assertThrows(TransactionPinException.class, () -> resource.delete(7L, null, request));

    verifyNoInteractions(writePlatformService);
  }

  @SuppressWarnings("unchecked")
  private static ArgumentCaptor<Supplier<String>> captor() {
    return ArgumentCaptor.forClass((Class<Supplier<String>>) (Class<?>) Supplier.class);
  }
}
