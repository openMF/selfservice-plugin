/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
import org.apache.fineract.infrastructure.core.domain.ExternalId;
import org.apache.fineract.infrastructure.core.exception.GeneralPlatformDomainRuleException;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.selfservice.account.data.SinpeSubscriptionEditRequest;
import org.apache.fineract.selfservice.account.data.SinpeSubscriptionRequest;
import org.apache.fineract.selfservice.account.domain.SelfServiceSinpeEnrollment;
import org.apache.fineract.selfservice.account.domain.SelfServiceSinpeEnrollmentRepository;
import org.apache.fineract.selfservice.account.domain.SelfServiceSinpeSubscriptionOperation;
import org.apache.fineract.selfservice.account.domain.SelfServiceSinpeSubscriptionOperationRepository;
import org.apache.fineract.selfservice.account.exception.SinpeGatewayRejectedException;
import org.apache.fineract.selfservice.account.exception.SinpeGatewayUncertainOutcomeException;
import org.apache.fineract.selfservice.notification.SelfServiceNotificationEvent;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRegistration;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRegistrationRepository;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRequestType;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserClientMapping;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SelfServiceSinpeEnrollmentWritePlatformServiceImplTest {

  private static final Long USER_ID = 15L;
  private static final Long OWN_CLIENT_ID = 7L;
  private static final String OWN_CEDULA = "1-1111-1111";
  private static final String OTHER_CEDULA = "2-2222-2222";
  private static final String PHONE = "88887777";
  private static final String OTP = "123456";

  @Mock private PlatformSelfServiceSecurityContext context;
  @Mock private SelfServiceRegistrationRepository registrationRepository;
  @Mock private SelfServiceSinpeEnrollmentRepository sinpeRepository;
  @Mock private SelfServiceSinpeSubscriptionOperationRepository subscriptionOperationRepository;
  @Mock private AppSelfServiceUserRepository appSelfServiceUserRepository;
  @Mock private ApplicationEventPublisher applicationEventPublisher;
  @Mock private SinpeExternalApiClient sinpeExternalApiClient;
  @Mock private TransactionDateUtil transactionDateUtil;
  @Mock private TransactionTemplate transactionTemplate;
  @Mock private PlatformTransactionManager transactionManager;

  @InjectMocks private SelfServiceSinpeEnrollmentWritePlatformServiceImpl service;

  private Client client;
  private AppSelfServiceUser user;
  private SelfServiceRegistration registration;

  @BeforeEach
  void setUp() {
    client = mock(Client.class);
    when(client.getId()).thenReturn(OWN_CLIENT_ID);
    AppSelfServiceUserClientMapping mapping = mock(AppSelfServiceUserClientMapping.class);
    when(mapping.getClient()).thenReturn(client);
    user = mock(AppSelfServiceUser.class);
    when(user.getId()).thenReturn(USER_ID);
    when(user.getAppUserClientMappings()).thenReturn(Set.of(mapping));
    when(context.authenticatedSelfServiceUser()).thenReturn(user);
    when(transactionDateUtil.getCurrentTenantLocalDateTime())
        .thenReturn(LocalDateTime.of(2026, 1, 2, 10, 0, 0));
    when(transactionTemplate.getTransactionManager()).thenReturn(transactionManager);
    when(subscriptionOperationRepository.saveAndFlush(any()))
        .thenAnswer(invocation -> invocation.getArgument(0));
    when(subscriptionOperationRepository.transitionStatus(any(), any(), any(), any()))
        .thenReturn(1);

    registration = mock(SelfServiceRegistration.class);
    when(registration.getMobileNumber()).thenReturn(PHONE);
    when(registrationRepository
            .findTopByClient_IdAndRequestTypeAndAuthenticationTokenOrderByCreatedAtDesc(
                OWN_CLIENT_ID, SelfServiceRequestType.SINPE_ENROLLMENT, OTP))
        .thenReturn(Optional.of(registration));
  }

  @Test
  void createSubscription_usesOwnCedula() {
    when(client.getExternalId()).thenReturn(new ExternalId(OWN_CEDULA));

    service.createSubscription(subscriptionRequest(null), OTP);

    assertEquals(OWN_CEDULA, sentRequest().getCustomerId());
  }

  @Test
  void createSubscription_ignoresCustomerIdFromRequest() {
    when(client.getExternalId()).thenReturn(new ExternalId(OWN_CEDULA));

    service.createSubscription(subscriptionRequest(OTHER_CEDULA), OTP);

    assertEquals(OWN_CEDULA, sentRequest().getCustomerId());
  }

  @Test
  void createSubscription_withoutExternalId_isRejected() {
    when(client.getExternalId()).thenReturn(ExternalId.empty());

    assertThrows(
        IllegalArgumentException.class,
        () -> service.createSubscription(subscriptionRequest(OTHER_CEDULA), OTP));

    verify(sinpeExternalApiClient, never()).createSubscription(any());
  }

  @Test
  void requestEnrollment_withSevenDigitNumber_returnsValidationError() {
    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class, () -> service.requestEnrollment("1234567"));

    assertSingleError(
        ex, "mobileNumber", "validation.msg.sinpe.enrollment.mobileNumber.invalid.format");
  }

  @Test
  void confirmEnrollment_withWrongOtp_returnsValidationError() {
    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.confirmEnrollment(PHONE, "000000"));

    assertSingleError(ex, "otp", "validation.msg.sinpe.enrollment.otp.invalid.or.expired");
    verify(registrationRepository, never()).saveAndFlush(any());
  }

  @Test
  void confirmEnrollment_withOtherPhoneNumber_returnsValidationError() {
    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.confirmEnrollment("88880000", OTP));

    assertSingleError(
        ex, "mobileNumber", "validation.msg.sinpe.enrollment.mobileNumber.does.not.match.otp");
    verify(registrationRepository, never()).saveAndFlush(any());
  }

  @Test
  void createSubscription_withWrongOtp_returnsValidationError() {
    when(client.getExternalId()).thenReturn(new ExternalId(OWN_CEDULA));

    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.createSubscription(subscriptionRequest(null), "000000"));

    assertSingleError(ex, "otp", "validation.msg.sinpe.enrollment.otp.invalid.or.expired");
    verify(sinpeExternalApiClient, never()).createSubscription(any());
  }

  @Test
  void deleteSubscription_withBlankOtp_returnsValidationError() {
    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class, () -> service.deleteSubscription(PHONE, " "));

    assertSingleError(ex, "otp", "validation.msg.sinpe.enrollment.otp.cannot.be.blank");
    verify(sinpeExternalApiClient, never()).deleteSubscription(any());
  }

  @Test
  void createSubscription_whenGatewayTimesOut_recordsPendingAndBlocksDuplicateRetry() {
    when(client.getExternalId()).thenReturn(new ExternalId(OWN_CEDULA));
    doThrow(
            new SinpeGatewayUncertainOutcomeException(
                "createSubscription", "gateway_read_timeout", null))
        .when(sinpeExternalApiClient)
        .createSubscription(any());
    when(subscriptionOperationRepository.saveAndFlush(any()))
        .thenAnswer(invocation -> invocation.getArgument(0));

    CommandProcessingResult result = service.createSubscription(subscriptionRequest(null), OTP);

    assertEquals("PENDING_RECONCILIATION", result.getChanges().get("status"));
    assertEquals(Boolean.TRUE, result.getChanges().get("uncertainOutcome"));
    assertNotNull(result.getChanges().get("operationReference"));
    verify(applicationEventPublisher, never()).publishEvent(any());

    ArgumentCaptor<SelfServiceSinpeSubscriptionOperation> opCaptor =
        ArgumentCaptor.forClass(SelfServiceSinpeSubscriptionOperation.class);
    verify(subscriptionOperationRepository, times(2)).saveAndFlush(opCaptor.capture());
    assertEquals(
        SelfServiceSinpeSubscriptionOperation.OperationType.CREATE,
        opCaptor.getValue().getOperationType());
    assertEquals(
        SelfServiceSinpeSubscriptionOperation.Status.PENDING_RECONCILIATION,
        opCaptor.getValue().getStatus());

    when(subscriptionOperationRepository
            .findFirstByAppSelfServiceUserIdAndPhoneNumberAndStatusInOrderByIdDesc(
                eq(USER_ID), eq(PHONE), any()))
        .thenReturn(Optional.of(opCaptor.getValue()));

    GeneralPlatformDomainRuleException retryEx =
        assertThrows(
            GeneralPlatformDomainRuleException.class,
            () -> service.createSubscription(subscriptionRequest(null), OTP));
    assertEquals(
        "error.msg.sinpe.subscription.pending.reconciliation",
        retryEx.getGlobalisationMessageCode());
    verify(sinpeExternalApiClient).createSubscription(any());
  }

  @Test
  void editSubscription_whenGatewayTimesOut_recordsPendingWithoutPublishingSuccess() {
    doThrow(
            new SinpeGatewayUncertainOutcomeException(
                "editSubscription", "gateway_read_timeout", null))
        .when(sinpeExternalApiClient)
        .editSubscription(any());
    when(subscriptionOperationRepository.saveAndFlush(any()))
        .thenAnswer(invocation -> invocation.getArgument(0));

    SinpeSubscriptionEditRequest editReq =
        SinpeSubscriptionEditRequest.builder().phoneNumber(PHONE).build();
    CommandProcessingResult result = service.editSubscription(editReq, OTP);

    assertEquals("PENDING_RECONCILIATION", result.getChanges().get("status"));
    assertEquals(Boolean.TRUE, result.getChanges().get("uncertainOutcome"));
    assertEquals("EDIT", result.getChanges().get("operationType"));
    verify(applicationEventPublisher, never()).publishEvent(any());
  }

  @Test
  void deleteSubscription_whenGatewayTimesOut_keepsOtpConsumedAndPreservesLocalEnrollment() {
    doThrow(
            new SinpeGatewayUncertainOutcomeException(
                "deleteSubscription", "gateway_read_timeout", null))
        .when(sinpeExternalApiClient)
        .deleteSubscription(PHONE);
    when(subscriptionOperationRepository.saveAndFlush(any()))
        .thenAnswer(invocation -> invocation.getArgument(0));

    CommandProcessingResult result = service.deleteSubscription(PHONE, OTP);

    assertEquals("PENDING_RECONCILIATION", result.getChanges().get("status"));
    assertEquals(Boolean.TRUE, result.getChanges().get("uncertainOutcome"));
    assertEquals("DELETE", result.getChanges().get("operationType"));
    verify(registration).markConsumed();
    verify(sinpeRepository, never()).delete(any());
    verify(applicationEventPublisher, never()).publishEvent(any());
  }

  @Test
  void deleteSubscription_whenDefinitivelyRejected_marksDispatchingFailedWithoutPendingRecord() {
    doThrow(new SinpeGatewayRejectedException("deleteSubscription", "gateway_client_error", 400))
        .when(sinpeExternalApiClient)
        .deleteSubscription(PHONE);

    assertThrows(SinpeGatewayRejectedException.class, () -> service.deleteSubscription(PHONE, OTP));

    ArgumentCaptor<SelfServiceSinpeSubscriptionOperation> opCaptor =
        ArgumentCaptor.forClass(SelfServiceSinpeSubscriptionOperation.class);
    verify(subscriptionOperationRepository, times(2)).saveAndFlush(opCaptor.capture());
    assertEquals(
        SelfServiceSinpeSubscriptionOperation.Status.FAILED, opCaptor.getValue().getStatus());
    assertEquals("gateway_client_error", opCaptor.getValue().getErrorReason());
    verify(sinpeRepository, never()).delete(any());
    verify(applicationEventPublisher, never()).publishEvent(any());
  }

  @Test
  void reconcileSubscriptionOperation_whenDeleteConfirmed_deletesEnrollmentAndNotifies() {
    SelfServiceSinpeSubscriptionOperation pendingOp =
        SelfServiceSinpeSubscriptionOperation.builder()
            .operationReference("OP-REF-1")
            .appSelfServiceUserId(USER_ID)
            .clientId(OWN_CLIENT_ID)
            .phoneNumber(PHONE)
            .operationType(SelfServiceSinpeSubscriptionOperation.OperationType.DELETE)
            .status(SelfServiceSinpeSubscriptionOperation.Status.PENDING_RECONCILIATION)
            .createdAt(LocalDateTime.now())
            .updatedAt(LocalDateTime.now())
            .build();
    SelfServiceSinpeEnrollment enrollment =
        new SelfServiceSinpeEnrollment(USER_ID, OWN_CLIENT_ID, PHONE);
    when(subscriptionOperationRepository.findByOperationReference("OP-REF-1"))
        .thenReturn(Optional.of(pendingOp));
    when(appSelfServiceUserRepository.findById(USER_ID)).thenReturn(Optional.of(user));
    when(sinpeRepository.findByAppSelfServiceUserIdAndMobileNumber(USER_ID, PHONE))
        .thenReturn(Optional.of(enrollment));

    CommandProcessingResult result = service.reconcileSubscriptionOperation("OP-REF-1", true);

    assertEquals("COMPLETED", result.getChanges().get("status"));
    assertFalse((Boolean) result.getChanges().get("uncertainOutcome"));
    verify(sinpeRepository).delete(enrollment);
    ArgumentCaptor<SelfServiceNotificationEvent> eventCaptor =
        ArgumentCaptor.forClass(SelfServiceNotificationEvent.class);
    verify(applicationEventPublisher).publishEvent(eventCaptor.capture());
    assertEquals(
        SelfServiceNotificationEvent.Type.SINPE_SUBSCRIPTION_DELETED,
        eventCaptor.getValue().getType());
  }

  @Test
  void reconcileSubscriptionOperation_whenConfirmedFailed_marksFailedWithoutDeletingEnrollment() {
    SelfServiceSinpeSubscriptionOperation pendingOp =
        SelfServiceSinpeSubscriptionOperation.builder()
            .operationReference("OP-REF-2")
            .appSelfServiceUserId(USER_ID)
            .clientId(OWN_CLIENT_ID)
            .phoneNumber(PHONE)
            .operationType(SelfServiceSinpeSubscriptionOperation.OperationType.DELETE)
            .status(SelfServiceSinpeSubscriptionOperation.Status.PENDING_RECONCILIATION)
            .createdAt(LocalDateTime.now())
            .updatedAt(LocalDateTime.now())
            .build();
    when(subscriptionOperationRepository.findByOperationReference("OP-REF-2"))
        .thenReturn(Optional.of(pendingOp));

    CommandProcessingResult result = service.reconcileSubscriptionOperation("OP-REF-2", false);

    assertEquals("FAILED", result.getChanges().get("status"));
    assertEquals(SelfServiceSinpeSubscriptionOperation.Status.FAILED, pendingOp.getStatus());
    verify(sinpeRepository, never()).delete(any());
    verify(applicationEventPublisher, never()).publishEvent(any());
  }

  @Test
  void reconcileSubscriptionOperation_whenCreateConfirmedByStaff_includesIbanAndAuditFields() {
    SelfServiceSinpeSubscriptionOperation pendingOp =
        SelfServiceSinpeSubscriptionOperation.builder()
            .operationReference("OP-REF-CREATE")
            .appSelfServiceUserId(USER_ID)
            .clientId(OWN_CLIENT_ID)
            .phoneNumber(PHONE)
            .iban("CR120152010010000001")
            .operationType(SelfServiceSinpeSubscriptionOperation.OperationType.CREATE)
            .status(SelfServiceSinpeSubscriptionOperation.Status.PENDING_RECONCILIATION)
            .createdAt(LocalDateTime.now())
            .updatedAt(LocalDateTime.now())
            .build();
    when(subscriptionOperationRepository.findByOperationReference("OP-REF-CREATE"))
        .thenReturn(Optional.of(pendingOp));
    when(appSelfServiceUserRepository.findById(USER_ID)).thenReturn(Optional.of(user));

    CommandProcessingResult result =
        service.reconcileSubscriptionOperation(
            "OP-REF-CREATE", true, 99L, "Confirmed active in SINPE admin portal");

    assertEquals("COMPLETED", result.getChanges().get("status"));
    assertEquals(99L, pendingOp.getReconciledBy());
    assertEquals("Confirmed active in SINPE admin portal", pendingOp.getReconciliationNotes());
    ArgumentCaptor<SelfServiceNotificationEvent> eventCaptor =
        ArgumentCaptor.forClass(SelfServiceNotificationEvent.class);
    verify(applicationEventPublisher).publishEvent(eventCaptor.capture());
    assertEquals(
        SelfServiceNotificationEvent.Type.SINPE_SUBSCRIPTION_CREATED,
        eventCaptor.getValue().getType());
    assertEquals("CR120152010010000001", eventCaptor.getValue().getContextData().get("iban"));
  }

  @Test
  void reconcileSubscriptionOperation_whenStaffNotesMissing_throwsIllegalArgument() {
    assertThrows(
        IllegalArgumentException.class,
        () -> service.reconcileSubscriptionOperation("OP-REF-CREATE", true, 99L, " "));
  }

  @Test
  void reconcileSubscriptionOperation_whenConcurrentClaimFails_throwsIllegalState() {
    SelfServiceSinpeSubscriptionOperation pendingOp =
        SelfServiceSinpeSubscriptionOperation.builder()
            .operationReference("OP-REF-RACE")
            .appSelfServiceUserId(USER_ID)
            .clientId(OWN_CLIENT_ID)
            .phoneNumber(PHONE)
            .operationType(SelfServiceSinpeSubscriptionOperation.OperationType.EDIT)
            .status(SelfServiceSinpeSubscriptionOperation.Status.PENDING_RECONCILIATION)
            .createdAt(LocalDateTime.now())
            .updatedAt(LocalDateTime.now())
            .build();
    when(subscriptionOperationRepository.findByOperationReference("OP-REF-RACE"))
        .thenReturn(Optional.of(pendingOp));
    when(subscriptionOperationRepository.transitionStatus(any(), any(), any(), any()))
        .thenReturn(0);

    assertThrows(
        IllegalStateException.class,
        () -> service.reconcileSubscriptionOperation("OP-REF-RACE", true));
  }

  @Test
  void verifyAndReconcileSubscriptionOperation_whenDeleteAndGateway404_completesAndDeletesLocal() {
    SelfServiceSinpeSubscriptionOperation pendingOp =
        SelfServiceSinpeSubscriptionOperation.builder()
            .operationReference("OP-REF-DEL-404")
            .appSelfServiceUserId(USER_ID)
            .clientId(OWN_CLIENT_ID)
            .phoneNumber(PHONE)
            .operationType(SelfServiceSinpeSubscriptionOperation.OperationType.DELETE)
            .status(SelfServiceSinpeSubscriptionOperation.Status.PENDING_RECONCILIATION)
            .createdAt(LocalDateTime.now())
            .updatedAt(LocalDateTime.now())
            .build();
    SelfServiceSinpeEnrollment enrollment =
        new SelfServiceSinpeEnrollment(USER_ID, OWN_CLIENT_ID, PHONE);
    when(subscriptionOperationRepository.findByOperationReference("OP-REF-DEL-404"))
        .thenReturn(Optional.of(pendingOp));
    when(sinpeExternalApiClient.getPhoneInfo(PHONE))
        .thenThrow(new SinpeGatewayRejectedException("getPhoneInfo", "gateway_client_error", 404));
    when(sinpeRepository.findByAppSelfServiceUserIdAndMobileNumber(USER_ID, PHONE))
        .thenReturn(Optional.of(enrollment));
    when(appSelfServiceUserRepository.findById(USER_ID)).thenReturn(Optional.of(user));

    CommandProcessingResult result =
        service.verifyAndReconcileSubscriptionOperation("OP-REF-DEL-404", 55L, null);

    assertEquals("COMPLETED", result.getChanges().get("status"));
    assertEquals(SelfServiceSinpeSubscriptionOperation.Status.COMPLETED, pendingOp.getStatus());
    assertEquals(55L, pendingOp.getReconciledBy());
    verify(sinpeRepository).delete(enrollment);
    verify(applicationEventPublisher).publishEvent(any(SelfServiceNotificationEvent.class));
  }

  @Test
  void verifyAndReconcileSubscriptionOperation_whenCreateAndGateway404_marksFailed() {
    SelfServiceSinpeSubscriptionOperation pendingOp =
        SelfServiceSinpeSubscriptionOperation.builder()
            .operationReference("OP-REF-CRE-404")
            .appSelfServiceUserId(USER_ID)
            .clientId(OWN_CLIENT_ID)
            .phoneNumber(PHONE)
            .operationType(SelfServiceSinpeSubscriptionOperation.OperationType.CREATE)
            .status(SelfServiceSinpeSubscriptionOperation.Status.PENDING_RECONCILIATION)
            .createdAt(LocalDateTime.now())
            .updatedAt(LocalDateTime.now())
            .build();
    when(subscriptionOperationRepository.findByOperationReference("OP-REF-CRE-404"))
        .thenReturn(Optional.of(pendingOp));
    when(sinpeExternalApiClient.getPhoneInfo(PHONE))
        .thenThrow(new SinpeGatewayRejectedException("getPhoneInfo", "gateway_client_error", 404));

    CommandProcessingResult result =
        service.verifyAndReconcileSubscriptionOperation("OP-REF-CRE-404", 55L, null);

    assertEquals("FAILED", result.getChanges().get("status"));
    assertEquals(SelfServiceSinpeSubscriptionOperation.Status.FAILED, pendingOp.getStatus());
    verify(applicationEventPublisher, never()).publishEvent(any());
  }

  @Test
  void
      verifyAndReconcileSubscriptionOperation_whenCreateAndGateway200_requiresManualConfirmation() {
    SelfServiceSinpeSubscriptionOperation pendingOp =
        SelfServiceSinpeSubscriptionOperation.builder()
            .operationReference("OP-REF-CRE-200")
            .appSelfServiceUserId(USER_ID)
            .clientId(OWN_CLIENT_ID)
            .phoneNumber(PHONE)
            .operationType(SelfServiceSinpeSubscriptionOperation.OperationType.CREATE)
            .status(SelfServiceSinpeSubscriptionOperation.Status.PENDING_RECONCILIATION)
            .errorReason("gateway_read_timeout")
            .createdAt(LocalDateTime.now())
            .updatedAt(LocalDateTime.now())
            .build();
    when(subscriptionOperationRepository.findByOperationReference("OP-REF-CRE-200"))
        .thenReturn(Optional.of(pendingOp));
    when(sinpeExternalApiClient.getPhoneInfo(PHONE)).thenReturn("{\"subscribed\":true}");

    CommandProcessingResult result =
        service.verifyAndReconcileSubscriptionOperation("OP-REF-CRE-200", 55L, null);

    assertEquals("PENDING_RECONCILIATION", result.getChanges().get("status"));
    assertEquals(Boolean.TRUE, result.getChanges().get("requiresManualConfirmation"));
    assertEquals(Boolean.FALSE, result.getChanges().get("autoResolved"));
    assertEquals(Boolean.TRUE, result.getChanges().get("gatewaySubscribed"));
    verify(applicationEventPublisher, never()).publishEvent(any());
  }

  @Test
  void verifyAndReconcileSubscriptionOperation_whenDeleteAndGateway200_keepsPendingAndEnrollment() {
    SelfServiceSinpeSubscriptionOperation pendingOp =
        SelfServiceSinpeSubscriptionOperation.builder()
            .operationReference("OP-REF-DEL-200")
            .appSelfServiceUserId(USER_ID)
            .clientId(OWN_CLIENT_ID)
            .phoneNumber(PHONE)
            .operationType(SelfServiceSinpeSubscriptionOperation.OperationType.DELETE)
            .status(SelfServiceSinpeSubscriptionOperation.Status.PENDING_RECONCILIATION)
            .errorReason("gateway_read_timeout")
            .createdAt(LocalDateTime.now())
            .updatedAt(LocalDateTime.now())
            .build();
    when(subscriptionOperationRepository.findByOperationReference("OP-REF-DEL-200"))
        .thenReturn(Optional.of(pendingOp));
    when(sinpeExternalApiClient.getPhoneInfo(PHONE)).thenReturn("{\"subscribed\":true}");

    CommandProcessingResult result =
        service.verifyAndReconcileSubscriptionOperation("OP-REF-DEL-200", 55L, null);

    assertEquals("PENDING_RECONCILIATION", result.getChanges().get("status"));
    assertEquals(Boolean.TRUE, result.getChanges().get("requiresManualConfirmation"));
    verify(sinpeRepository, never()).delete(any());
    verify(applicationEventPublisher, never()).publishEvent(any());
  }

  @Test
  void retrievePendingSubscriptionOperationsForReconciliation_returnsOrderedViews() {
    SelfServiceSinpeSubscriptionOperation op =
        SelfServiceSinpeSubscriptionOperation.builder()
            .operationReference("OP-LIST-1")
            .appSelfServiceUserId(USER_ID)
            .clientId(OWN_CLIENT_ID)
            .phoneNumber(PHONE)
            .iban("CR120152010010000001")
            .operationType(SelfServiceSinpeSubscriptionOperation.OperationType.CREATE)
            .status(SelfServiceSinpeSubscriptionOperation.Status.DISPATCHING)
            .createdAt(LocalDateTime.of(2026, 1, 2, 10, 0))
            .updatedAt(LocalDateTime.of(2026, 1, 2, 10, 1))
            .build();
    when(subscriptionOperationRepository.findByStatusInOrderByIdAsc(any())).thenReturn(List.of(op));

    List<Map<String, Object>> pending =
        service.retrievePendingSubscriptionOperationsForReconciliation();

    assertEquals(1, pending.size());
    assertEquals("OP-LIST-1", pending.get(0).get("operationReference"));
    assertEquals("DISPATCHING", pending.get(0).get("status"));
    assertTrue(pending.get(0).containsKey("iban"));
  }

  private static void assertSingleError(
      PlatformApiDataValidationException ex, String parameter, String code) {
    List<ApiParameterError> errors = ex.getErrors();
    assertEquals(1, errors.size());
    assertEquals(parameter, errors.get(0).getParameterName());
    assertEquals(code, errors.get(0).getUserMessageGlobalisationCode());
  }

  private SinpeSubscriptionRequest subscriptionRequest(String customerId) {
    SinpeSubscriptionRequest request = new SinpeSubscriptionRequest();
    request.setPhoneNumber(PHONE);
    request.setCustomerId(customerId);
    return request;
  }

  private SinpeSubscriptionRequest sentRequest() {
    ArgumentCaptor<SinpeSubscriptionRequest> captor =
        ArgumentCaptor.forClass(SinpeSubscriptionRequest.class);
    verify(sinpeExternalApiClient).createSubscription(captor.capture());
    return captor.getValue();
  }
}
