/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.loanaccount.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.core.UriInfo;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
import org.apache.fineract.infrastructure.core.exception.GeneralPlatformDomainRuleException;
import org.apache.fineract.infrastructure.core.exception.UnrecognizedQueryParamException;
import org.apache.fineract.portfolio.client.exception.ClientNotFoundException;
import org.apache.fineract.portfolio.loanaccount.api.LoanApiConstants;
import org.apache.fineract.portfolio.loanaccount.api.LoanChargesApiResource;
import org.apache.fineract.portfolio.loanaccount.api.LoanTransactionsApiResource;
import org.apache.fineract.portfolio.loanaccount.api.LoansApiResource;
import org.apache.fineract.portfolio.loanaccount.data.LoanChargeData;
import org.apache.fineract.portfolio.loanaccount.domain.Loan;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepositoryWrapper;
import org.apache.fineract.portfolio.loanaccount.exception.LoanNotFoundException;
import org.apache.fineract.portfolio.loanaccount.exception.LoanTemplateTypeRequiredException;
import org.apache.fineract.portfolio.loanaccount.exception.NotSupportedLoanTemplateTypeException;
import org.apache.fineract.portfolio.loanaccount.guarantor.api.GuarantorsApiResource;
import org.apache.fineract.portfolio.loanaccount.guarantor.data.GuarantorData;
import org.apache.fineract.portfolio.loanaccount.guarantor.data.GuarantorsRequest;
import org.apache.fineract.portfolio.savings.exception.SavingsAccountNotFoundException;
import org.apache.fineract.selfservice.loanaccount.data.SelfLoansDataValidator;
import org.apache.fineract.selfservice.notification.util.NotificationDeliveryModeUtil;
import org.apache.fineract.selfservice.security.guard.SelfServiceOwnershipGuard;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.env.Environment;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unchecked")
class SelfLoansApiResourceTest {

  @Mock private PlatformSelfServiceSecurityContext context;
  @Mock private LoansApiResource loansApiResource;
  @Mock private LoanTransactionsApiResource loanTransactionsApiResource;
  @Mock private LoanChargesApiResource loanChargesApiResource;
  @Mock private SelfServiceOwnershipGuard selfServiceOwnershipGuard;
  @Mock private SelfLoansDataValidator dataValidator;
  @Mock private GuarantorsApiResource guarantorsApiResource;
  @Mock private UriInfo uriInfo;
  @Mock private LoanRepositoryWrapper loanRepositoryWrapper;

  // NEW MOCKS for notification dependencies
  @Mock private ApplicationEventPublisher applicationEventPublisher;
  @Mock private Environment env;
  @Mock private HttpServletRequest httpRequest;
  @Mock private NotificationDeliveryModeUtil notificationDeliveryModeUtil;

  private SelfLoansApiResource resource;

  private static final Long USER_ID = 10L;
  private static final Long LOAN_ID = 5L;
  private static final Long CLIENT_ID = 7L;

  @BeforeEach
  void setUp() {
    resource =
        new SelfLoansApiResource(
            context,
            loansApiResource,
            loanTransactionsApiResource,
            loanChargesApiResource,
            selfServiceOwnershipGuard,
            dataValidator,
            guarantorsApiResource,
            applicationEventPublisher,
            env,
            notificationDeliveryModeUtil,
            loanRepositoryWrapper);
  }

  private void mockAuthenticatedUser() {
    AppSelfServiceUser user = mock(AppSelfServiceUser.class);
    when(user.getId()).thenReturn(USER_ID);
    when(context.authenticatedSelfServiceUser()).thenReturn(user);
  }

  private void mockLoanMapped() {
    // do nothing, void method mock
  }

  private void mockLoanNotMapped() {
    org.mockito.Mockito.doThrow(new LoanNotFoundException(LOAN_ID))
        .when(selfServiceOwnershipGuard)
        .validateLoanOwnership(LOAN_ID);
  }

  private void mockClientMapped() {
    // do nothing, void method mock
  }

  private void mockClientNotMapped() {
    org.mockito.Mockito.doThrow(new ClientNotFoundException(CLIENT_ID))
        .when(selfServiceOwnershipGuard)
        .validateClientOwnership(CLIENT_ID);
  }

  // --- retrieveLoan ---

  @Test
  void retrieveLoan_mappedLoan_returnsData() {
    mockLoanMapped();
    when(loansApiResource.retrieveLoan(
            eq(LOAN_ID),
            eq(false),
            eq(LoanApiConstants.LOAN_ASSOCIATIONS_ALL),
            eq(null),
            eq(null),
            eq(uriInfo)))
        .thenReturn("{}");

    String result = resource.retrieveLoan(LOAN_ID, uriInfo);

    assertNotNull(result);
    verify(dataValidator).validateRetrieveLoan(uriInfo);
    verify(loansApiResource)
        .retrieveLoan(LOAN_ID, false, LoanApiConstants.LOAN_ASSOCIATIONS_ALL, null, null, uriInfo);
  }

  @Test
  void retrieveLoan_unmappedLoan_throws() {
    mockLoanNotMapped();

    assertThrows(LoanNotFoundException.class, () -> resource.retrieveLoan(LOAN_ID, uriInfo));
  }

  // --- retrieveTransaction ---

  @Test
  void retrieveTransaction_mappedLoan_returnsData() {
    mockLoanMapped();
    when(loanTransactionsApiResource.retrieveTransaction(LOAN_ID, 99L, "fields", uriInfo))
        .thenReturn("{}");

    String result = resource.retrieveTransaction(LOAN_ID, 99L, "fields", uriInfo);

    assertNotNull(result);
    verify(dataValidator).validateRetrieveTransaction(uriInfo);
    verify(loanTransactionsApiResource).retrieveTransaction(LOAN_ID, 99L, "fields", uriInfo);
  }

  @Test
  void retrieveTransaction_unmappedLoan_throws() {
    mockLoanNotMapped();

    assertThrows(
        LoanNotFoundException.class,
        () -> resource.retrieveTransaction(LOAN_ID, 99L, "fields", uriInfo));
  }

  // --- retrieveAllLoanCharges ---

  @Test
  void retrieveAllLoanCharges_mappedLoan_returnsData() {
    mockLoanMapped();
    final List<LoanChargeData> charges = List.of(mock(LoanChargeData.class));
    when(loanChargesApiResource.retrieveAllLoanCharges(LOAN_ID, uriInfo)).thenReturn(charges);

    Collection<LoanChargeData> result = resource.retrieveAllLoanCharges(LOAN_ID, uriInfo);

    assertSame(charges, result);
    verify(loanChargesApiResource).retrieveAllLoanCharges(LOAN_ID, uriInfo);
  }

  @Test
  void retrieveAllLoanCharges_unmappedLoan_throws() {
    mockLoanNotMapped();

    assertThrows(
        LoanNotFoundException.class, () -> resource.retrieveAllLoanCharges(LOAN_ID, uriInfo));
  }

  // --- retrieveLoanCharge ---

  @Test
  void retrieveLoanCharge_mappedLoan_returnsData() {
    mockLoanMapped();
    final LoanChargeData charge = mock(LoanChargeData.class);
    when(loanChargesApiResource.retrieveLoanCharge(LOAN_ID, 50L, uriInfo)).thenReturn(charge);

    LoanChargeData result = resource.retrieveLoanCharge(LOAN_ID, 50L, uriInfo);

    assertSame(charge, result);
    verify(loanChargesApiResource).retrieveLoanCharge(LOAN_ID, 50L, uriInfo);
  }

  @Test
  void retrieveLoanCharge_unmappedLoan_throws() {
    mockLoanNotMapped();

    assertThrows(
        LoanNotFoundException.class, () -> resource.retrieveLoanCharge(LOAN_ID, 50L, uriInfo));
  }

  // --- template ---

  @Test
  void template_mappedClient_returnsData() {
    mockClientMapped();
    when(loansApiResource.template(CLIENT_ID, null, 15L, "individual", false, true, uriInfo))
        .thenReturn("{}");

    String result = resource.template(CLIENT_ID, 15L, "individual", uriInfo);

    assertNotNull(result);
    verify(loansApiResource).template(CLIENT_ID, null, 15L, "individual", false, true, uriInfo);
  }

  @Test
  void template_unmappedClient_throws() {
    mockClientNotMapped();

    assertThrows(
        ClientNotFoundException.class,
        () -> resource.template(CLIENT_ID, 15L, "individual", uriInfo));
  }

  @Test
  void template_nullTemplateType_throws() {
    mockClientMapped();

    assertThrows(
        LoanTemplateTypeRequiredException.class,
        () -> resource.template(CLIENT_ID, 15L, null, uriInfo));
    verify(loansApiResource, never())
        .template(any(), any(), any(), any(), anyBoolean(), anyBoolean(), any());
  }

  @Test
  void template_invalidTemplateType_throws() {
    mockClientMapped();

    assertThrows(
        NotSupportedLoanTemplateTypeException.class,
        () -> resource.template(CLIENT_ID, 15L, "invalid", uriInfo));
    verify(loansApiResource, never())
        .template(any(), any(), any(), any(), anyBoolean(), anyBoolean(), any());
  }

  // --- calculateLoanScheduleOrSubmitLoanApplication ---

  @Test
  void calculateLoanScheduleOrSubmitLoanApplication_mappedClient_returnsData() {
    mockClientMapped();
    HashMap<String, Object> map = new HashMap<>();
    map.put("clientId", CLIENT_ID);
    when(dataValidator.validateLoanApplication(any())).thenReturn(map);
    when(loansApiResource.calculateLoanScheduleOrSubmitLoanApplication("submit", uriInfo, "body"))
        .thenReturn("{}");

    // UPDATED: Added httpRequest parameter
    String result =
        resource.calculateLoanScheduleOrSubmitLoanApplication(
            "submit", uriInfo, "body", httpRequest);

    assertNotNull(result);
    verify(loansApiResource)
        .calculateLoanScheduleOrSubmitLoanApplication("submit", uriInfo, "body");
  }

  @Test
  void
      calculateLoanScheduleOrSubmitLoanApplication_calculateCommandWithSpace_doesNotPublishEvent() {
    mockClientMapped();
    HashMap<String, Object> map = new HashMap<>();
    map.put("clientId", CLIENT_ID);
    when(dataValidator.validateLoanApplication(any())).thenReturn(map);
    when(loansApiResource.calculateLoanScheduleOrSubmitLoanApplication(
            "calculateLoanSchedule ", uriInfo, "body"))
        .thenReturn("{}");
    // lenient: only used if the code wrongly takes the submit path
    org.mockito.Mockito.lenient()
        .when(context.authenticatedSelfServiceUser())
        .thenReturn(mock(AppSelfServiceUser.class));

    resource.calculateLoanScheduleOrSubmitLoanApplication(
        "calculateLoanSchedule ", uriInfo, "body", httpRequest);

    verify(applicationEventPublisher, never()).publishEvent(any());
  }

  @Test
  void calculateLoanScheduleOrSubmitLoanApplication_unmappedClient_throws() {
    mockClientNotMapped();
    HashMap<String, Object> map = new HashMap<>();
    map.put("clientId", CLIENT_ID);
    when(dataValidator.validateLoanApplication(any())).thenReturn(map);

    // UPDATED: Added httpRequest parameter
    assertThrows(
        ClientNotFoundException.class,
        () ->
            resource.calculateLoanScheduleOrSubmitLoanApplication(
                "submit", uriInfo, "body", httpRequest));
    verify(loansApiResource, never())
        .calculateLoanScheduleOrSubmitLoanApplication(any(), any(), any());
  }

  // --- modifyLoanApplication ---

  @Test
  void modifyLoanApplication_mappedLoanAndClient_returnsData() {
    mockLoanMapped();
    HashMap<String, Object> map = new HashMap<>();
    map.put("clientId", CLIENT_ID);
    when(dataValidator.validateModifyLoanApplication(any())).thenReturn(map);
    when(loansApiResource.modifyLoanApplication(eq(LOAN_ID), eq((String) null), eq("body")))
        .thenReturn("{}");

    // UPDATED: Added httpRequest parameter
    String result = resource.modifyLoanApplication(LOAN_ID, "body", httpRequest);

    assertNotNull(result);
    verify(loansApiResource).modifyLoanApplication(eq(LOAN_ID), eq((String) null), eq("body"));
  }

  @Test
  void modifyLoanApplication_unmappedLoan_throws() {
    HashMap<String, Object> map = new HashMap<>();
    map.put("clientId", CLIENT_ID);
    when(dataValidator.validateModifyLoanApplication(any())).thenReturn(map);
    mockLoanNotMapped();

    // UPDATED: Added httpRequest parameter
    assertThrows(
        LoanNotFoundException.class,
        () -> resource.modifyLoanApplication(LOAN_ID, "body", httpRequest));
    verify(loansApiResource, never()).modifyLoanApplication(any(Long.class), any(), any());
  }

  // --- stateTransitions ---

  @Test
  void stateTransitions_withdrawnByApplicant_mappedLoan_returnsData() {
    mockLoanMapped();
    when(loansApiResource.stateTransitions(eq(LOAN_ID), eq("withdrawnByApplicant"), eq("body")))
        .thenReturn("{}");

    // UPDATED: Added httpRequest parameter
    String result = resource.stateTransitions(LOAN_ID, "withdrawnByApplicant", "body", httpRequest);

    assertNotNull(result);
    verify(loansApiResource).stateTransitions(eq(LOAN_ID), eq("withdrawnByApplicant"), eq("body"));
  }

  @Test
  void stateTransitions_invalidCommand_throws() {
    // UPDATED: Added httpRequest parameter
    assertThrows(
        UnrecognizedQueryParamException.class,
        () -> resource.stateTransitions(LOAN_ID, "approve", "body", httpRequest));
    verify(loansApiResource, never()).stateTransitions(any(Long.class), any(), any());
  }

  // --- retrieveGuarantors ---

  @Test
  void retrieveGuarantors_mappedLoan_returnsData() {
    mockLoanMapped();
    List<GuarantorData> data = List.of(mock(GuarantorData.class));
    when(guarantorsApiResource.retrieveGuarantorDetails(LOAN_ID)).thenReturn(data);

    List<GuarantorData> result = resource.retrieveGuarantorDetails(LOAN_ID, uriInfo);

    assertNotNull(result);
    assertEquals(1, result.size());
    verify(guarantorsApiResource).retrieveGuarantorDetails(LOAN_ID);
  }

  @Test
  void retrieveGuarantors_unmappedLoan_throws() {
    mockLoanNotMapped();

    assertThrows(
        LoanNotFoundException.class, () -> resource.retrieveGuarantorDetails(LOAN_ID, uriInfo));
  }

  // --- guarantor template, create, update, delete (MX-502) ---

  private static final Long GUARANTOR_ID = 3L;
  private static final Long SAVINGS_ID = 11L;

  private void mockLoanPendingApproval(final boolean pending) {
    Loan loan = mock(Loan.class);
    when(loan.isSubmittedAndPendingApproval()).thenReturn(pending);
    when(loanRepositoryWrapper.findOneWithNotFoundDetection(LOAN_ID)).thenReturn(loan);
  }

  private static GuarantorsRequest guarantor(final Long savingsId) {
    GuarantorsRequest request = new GuarantorsRequest();
    request.setGuarantorTypeId(3);
    request.setFirstname("Ana");
    request.setLastname("Mora");
    request.setSavingsId(savingsId);
    return request;
  }

  @Test
  void guarantorTemplate_mappedLoan_returnsTemplate() {
    GuarantorData template = mock(GuarantorData.class);
    when(guarantorsApiResource.newGuarantorTemplate(LOAN_ID)).thenReturn(template);

    assertEquals(template, resource.newGuarantorTemplate(LOAN_ID));
    verify(selfServiceOwnershipGuard).validateLoanOwnership(LOAN_ID);
  }

  @Test
  void guarantorTemplate_unmappedLoan_throws() {
    mockLoanNotMapped();

    assertThrows(LoanNotFoundException.class, () -> resource.newGuarantorTemplate(LOAN_ID));
    verify(guarantorsApiResource, never()).newGuarantorTemplate(any());
  }

  @Test
  void createGuarantor_withoutSavings_createsOnOwnLoan() {
    GuarantorsRequest request = guarantor(null);
    CommandProcessingResult created = CommandProcessingResult.resourceResult(GUARANTOR_ID);
    when(guarantorsApiResource.createGuarantor(LOAN_ID, request)).thenReturn(created);

    assertEquals(created, resource.createGuarantor(LOAN_ID, request));
    verify(selfServiceOwnershipGuard).validateLoanOwnership(LOAN_ID);
    verify(selfServiceOwnershipGuard, never()).validateSavingsOwnership(any());
  }

  @Test
  void createGuarantor_withOwnSavings_checksTheSavingsAccount() {
    GuarantorsRequest request = guarantor(SAVINGS_ID);
    CommandProcessingResult created = CommandProcessingResult.resourceResult(GUARANTOR_ID);
    when(guarantorsApiResource.createGuarantor(LOAN_ID, request)).thenReturn(created);

    assertEquals(created, resource.createGuarantor(LOAN_ID, request));
    verify(selfServiceOwnershipGuard).validateSavingsOwnership(SAVINGS_ID);
  }

  @Test
  void createGuarantor_withSomeoneElsesSavings_throwsAndCreatesNothing() {
    org.mockito.Mockito.doThrow(new SavingsAccountNotFoundException(SAVINGS_ID))
        .when(selfServiceOwnershipGuard)
        .validateSavingsOwnership(SAVINGS_ID);

    assertThrows(
        SavingsAccountNotFoundException.class,
        () -> resource.createGuarantor(LOAN_ID, guarantor(SAVINGS_ID)));
    verify(guarantorsApiResource, never()).createGuarantor(any(), any());
  }

  @Test
  void createGuarantor_unmappedLoan_throwsAndCreatesNothing() {
    mockLoanNotMapped();

    assertThrows(
        LoanNotFoundException.class, () -> resource.createGuarantor(LOAN_ID, guarantor(null)));
    verify(guarantorsApiResource, never()).createGuarantor(any(), any());
  }

  @Test
  void updateGuarantor_mappedLoan_updates() {
    mockLoanPendingApproval(true);
    GuarantorsRequest request = guarantor(null);
    CommandProcessingResult updated = CommandProcessingResult.resourceResult(GUARANTOR_ID);
    when(guarantorsApiResource.updateGuarantor(LOAN_ID, GUARANTOR_ID, request)).thenReturn(updated);

    assertEquals(updated, resource.updateGuarantor(LOAN_ID, GUARANTOR_ID, request));
    verify(selfServiceOwnershipGuard).validateLoanOwnership(LOAN_ID);
    verify(selfServiceOwnershipGuard, never()).validateSavingsOwnership(any());
  }

  @Test
  void updateGuarantor_withVictimSavingsId_throwsSavingsAccountNotFoundException() {
    mockLoanPendingApproval(true);
    final Long victimSavingsId = 999L;
    GuarantorsRequest request = guarantor(victimSavingsId);
    org.mockito.Mockito.doThrow(new SavingsAccountNotFoundException(victimSavingsId))
        .when(selfServiceOwnershipGuard)
        .validateSavingsOwnership(victimSavingsId);

    assertThrows(
        SavingsAccountNotFoundException.class,
        () -> resource.updateGuarantor(LOAN_ID, GUARANTOR_ID, request));
    verify(selfServiceOwnershipGuard).validateLoanOwnership(LOAN_ID);
    verify(selfServiceOwnershipGuard).validateSavingsOwnership(victimSavingsId);
    verify(guarantorsApiResource, never()).updateGuarantor(any(), any(), any());
  }

  @Test
  void updateGuarantor_withOwnSavingsId_succeeds() {
    mockLoanPendingApproval(true);
    GuarantorsRequest request = guarantor(SAVINGS_ID);
    CommandProcessingResult updated = CommandProcessingResult.resourceResult(GUARANTOR_ID);
    when(guarantorsApiResource.updateGuarantor(LOAN_ID, GUARANTOR_ID, request)).thenReturn(updated);

    assertEquals(updated, resource.updateGuarantor(LOAN_ID, GUARANTOR_ID, request));
    verify(selfServiceOwnershipGuard).validateLoanOwnership(LOAN_ID);
    verify(selfServiceOwnershipGuard).validateSavingsOwnership(SAVINGS_ID);
    verify(guarantorsApiResource).updateGuarantor(LOAN_ID, GUARANTOR_ID, request);
  }

  @Test
  void updateGuarantor_unmappedLoan_throwsAndUpdatesNothing() {
    mockLoanNotMapped();

    assertThrows(
        LoanNotFoundException.class,
        () -> resource.updateGuarantor(LOAN_ID, GUARANTOR_ID, guarantor(null)));
    verify(guarantorsApiResource, never()).updateGuarantor(any(), any(), any());
  }

  @Test
  void deleteGuarantor_mappedLoan_deletesWithTheFundingId() {
    mockLoanPendingApproval(true);
    CommandProcessingResult deleted = CommandProcessingResult.resourceResult(GUARANTOR_ID);
    when(guarantorsApiResource.deleteGuarantor(LOAN_ID, GUARANTOR_ID, 4L)).thenReturn(deleted);

    assertEquals(deleted, resource.deleteGuarantor(LOAN_ID, GUARANTOR_ID, 4L));
    verify(selfServiceOwnershipGuard).validateLoanOwnership(LOAN_ID);
  }

  @Test
  void deleteGuarantor_unmappedLoan_throwsAndDeletesNothing() {
    mockLoanNotMapped();

    assertThrows(
        LoanNotFoundException.class, () -> resource.deleteGuarantor(LOAN_ID, GUARANTOR_ID, null));
    verify(guarantorsApiResource, never()).deleteGuarantor(any(), any(), any());
  }

  @Test
  void updateGuarantor_afterApproval_throwsAndUpdatesNothing() {
    mockLoanPendingApproval(false);

    assertThrows(
        GeneralPlatformDomainRuleException.class,
        () -> resource.updateGuarantor(LOAN_ID, GUARANTOR_ID, guarantor(null)));
    verify(guarantorsApiResource, never()).updateGuarantor(any(), any(), any());
  }

  @Test
  void deleteGuarantor_afterApproval_throwsAndDeletesNothing() {
    mockLoanPendingApproval(false);

    assertThrows(
        GeneralPlatformDomainRuleException.class,
        () -> resource.deleteGuarantor(LOAN_ID, GUARANTOR_ID, null));
    verify(guarantorsApiResource, never()).deleteGuarantor(any(), any(), any());
  }
}
