/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.domain.ExternalId;
import org.apache.fineract.infrastructure.core.exception.GeneralPlatformDomainRuleException;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.selfservice.account.data.SinpeSubscriptionEditRequest;
import org.apache.fineract.selfservice.account.data.SinpeSubscriptionRequest;
import org.apache.fineract.selfservice.account.domain.SelfServiceSinpeEnrollmentRepository;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRegistration;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRegistrationRepository;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRequestType;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserClientMapping;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SelfServiceSinpeEnrollmentWritePlatformServiceImplTest {

  private static final Long OWN_CLIENT_ID = 7L;
  private static final String OWN_CEDULA = "1-1111-1111";
  private static final String OTHER_CEDULA = "2-2222-2222";
  private static final String PHONE = "88887777";
  private static final String OTP = "123456";

  @Mock private PlatformSelfServiceSecurityContext context;
  @Mock private SelfServiceRegistrationRepository registrationRepository;
  @Mock private SelfServiceSinpeEnrollmentRepository sinpeRepository;
  @Mock private ApplicationEventPublisher applicationEventPublisher;
  @Mock private SinpeExternalApiClient sinpeExternalApiClient;
  @Mock private TransactionDateUtil transactionDateUtil;

  @InjectMocks private SelfServiceSinpeEnrollmentWritePlatformServiceImpl service;

  private Client client;

  @BeforeEach
  void setUp() {
    client = mock(Client.class);
    when(client.getId()).thenReturn(OWN_CLIENT_ID);
    AppSelfServiceUserClientMapping mapping = mock(AppSelfServiceUserClientMapping.class);
    when(mapping.getClient()).thenReturn(client);
    AppSelfServiceUser user = mock(AppSelfServiceUser.class);
    when(user.getAppUserClientMappings()).thenReturn(Set.of(mapping));
    when(context.authenticatedSelfServiceUser()).thenReturn(user);

    SelfServiceRegistration registration = mock(SelfServiceRegistration.class);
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
  @ResourceLock(Resources.LOCALE)
  void createSubscription_normalizesIbanIndependentlyOfDefaultLocale() {
    when(client.getExternalId()).thenReturn(new ExternalId(OWN_CEDULA));
    final SinpeSubscriptionRequest request = subscriptionRequest(null);
    request.setIban("cr12 abci");
    final Locale original = Locale.getDefault();
    final Locale display = Locale.getDefault(Locale.Category.DISPLAY);
    final Locale format = Locale.getDefault(Locale.Category.FORMAT);
    try {
      Locale.setDefault(Locale.forLanguageTag("tr-TR"));
      service.createSubscription(request, OTP);
      assertEquals("CR12ABCI", sentRequest().getIban());
    } finally {
      Locale.setDefault(original);
      Locale.setDefault(Locale.Category.DISPLAY, display);
      Locale.setDefault(Locale.Category.FORMAT, format);
    }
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
  void requestEnrollment_userWithoutLinkedClient_isRejected() {
    loginUserWithoutLinkedClient();
    when(transactionDateUtil.getCurrentTenantLocalDateTime()).thenReturn(LocalDateTime.now());

    assertNoLinkedClientError(() -> service.requestEnrollment(PHONE));
  }

  @Test
  void confirmEnrollment_userWithoutLinkedClient_isRejected() {
    loginUserWithoutLinkedClient();

    assertNoLinkedClientError(() -> service.confirmEnrollment(PHONE, OTP));
  }

  @Test
  void createSubscription_userWithoutLinkedClient_isRejected() {
    loginUserWithoutLinkedClient();

    assertNoLinkedClientError(() -> service.createSubscription(subscriptionRequest(null), OTP));
  }

  @Test
  void editSubscription_userWithoutLinkedClient_isRejected() {
    loginUserWithoutLinkedClient();
    SinpeSubscriptionEditRequest request =
        SinpeSubscriptionEditRequest.builder().phoneNumber(PHONE).build();

    assertNoLinkedClientError(() -> service.editSubscription(request, OTP));
  }

  @Test
  void requestDeleteSubscription_userWithoutLinkedClient_isRejected() {
    loginUserWithoutLinkedClient();
    when(transactionDateUtil.getCurrentTenantLocalDateTime()).thenReturn(LocalDateTime.now());

    assertNoLinkedClientError(() -> service.requestDeleteSubscription(PHONE));
  }

  @Test
  void deleteSubscription_userWithoutLinkedClient_isRejected() {
    loginUserWithoutLinkedClient();

    assertNoLinkedClientError(() -> service.deleteSubscription(PHONE, OTP));
  }

  @Test
  void deleteSubscription_userWithNullClientMappings_isRejected() {
    AppSelfServiceUser user = mock(AppSelfServiceUser.class);
    when(user.getAppUserClientMappings()).thenReturn(null);
    when(context.authenticatedSelfServiceUser()).thenReturn(user);

    assertNoLinkedClientError(() -> service.deleteSubscription(PHONE, OTP));
  }

  private void loginUserWithoutLinkedClient() {
    AppSelfServiceUser user = mock(AppSelfServiceUser.class);
    when(user.getAppUserClientMappings()).thenReturn(Set.of());
    when(context.authenticatedSelfServiceUser()).thenReturn(user);
  }

  private void assertNoLinkedClientError(Executable call) {
    GeneralPlatformDomainRuleException ex =
        assertThrows(GeneralPlatformDomainRuleException.class, call);

    assertEquals("error.msg.sinpe.no.client.mapping", ex.getGlobalisationMessageCode());
    verify(registrationRepository, never()).saveAndFlush(any());
    verifyNoInteractions(sinpeExternalApiClient);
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
