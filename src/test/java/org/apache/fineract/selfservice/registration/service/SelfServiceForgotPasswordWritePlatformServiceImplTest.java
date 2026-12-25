/**
 * Licensed to the Apache Software Foundation (ASF) under one or more contributor license
 * agreements. See the NOTICE file distributed with this work for additional information regarding
 * copyright ownership. The ASF licenses this file to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance with the License. You may obtain a
 * copy of the License at
 *
 * <p>http://www.apache.org/licenses/LICENSE-2.0
 *
 * <p>Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either
 * express or implied. See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.fineract.selfservice.registration.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.infrastructure.security.service.PlatformPasswordEncoder;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.selfservice.notification.NotificationCooldownCache;
import org.apache.fineract.selfservice.notification.SelfServiceNotificationEvent;
import org.apache.fineract.selfservice.notification.service.SelfServiceNotificationService;
import org.apache.fineract.selfservice.notification.util.NotificationDeliveryModeUtil;
import org.apache.fineract.selfservice.registration.SelfServiceApiConstants;
import org.apache.fineract.selfservice.registration.data.SelfServiceForgotPasswordDataValidator;
import org.apache.fineract.selfservice.registration.data.SelfServiceForgotPasswordDataValidator.RenewPasswordData;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRegistration;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRegistrationRepository;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRequestType;
import org.apache.fineract.selfservice.registration.exception.SelfServicePasswordResetNoContactException;
import org.apache.fineract.selfservice.registration.exception.SelfServicePasswordResetSmsUnavailableException;
import org.apache.fineract.selfservice.registration.exception.SelfServicePasswordResetTokenException;
import org.apache.fineract.selfservice.registration.exception.SelfServiceUserNotFoundException;
import org.apache.fineract.selfservice.security.service.SelfServiceAuthenticationTokenService;
import org.apache.fineract.selfservice.stepup.service.StepUpSettings;
import org.apache.fineract.selfservice.stepup.service.StepUpSettingsProvider;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserClientMapping;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserRepository;
import org.apache.fineract.useradministration.domain.PasswordValidationPolicy;
import org.apache.fineract.useradministration.domain.PasswordValidationPolicyRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.env.Environment;
import org.springframework.transaction.PlatformTransactionManager;

@ExtendWith(MockitoExtension.class)
class SelfServiceForgotPasswordWritePlatformServiceImplTest {

  @Mock private SelfServiceForgotPasswordDataValidator dataValidator;
  @Mock private AppSelfServiceUserRepository appSelfServiceUserRepository;
  @Mock private SelfServiceRegistrationRepository selfServiceRegistrationRepository;
  @Mock private PasswordValidationPolicyRepository passwordValidationPolicyRepository;
  @Mock private PlatformPasswordEncoder platformPasswordEncoder;
  @Mock private SelfServiceAuthorizationTokenService selfServiceAuthorizationTokenService;
  @Mock private ApplicationEventPublisher applicationEventPublisher;
  @Mock private Environment env;
  @Mock private TransactionDateUtil transactionDateUtil;
  @Mock private NotificationDeliveryModeUtil notificationDeliveryModeUtil;
  @Mock private NotificationCooldownCache notificationCooldownCache;
  @Mock private StepUpSettingsProvider stepUpSettingsProvider;
  @Mock private SelfServiceAuthenticationTokenService authenticationTokenService;
  @Mock private SelfServiceNotificationService notificationService;
  @Mock private PlatformTransactionManager transactionManager;

  private SelfServiceForgotPasswordWritePlatformServiceImpl service;

  @BeforeEach
  void setUp() {
    service =
        new SelfServiceForgotPasswordWritePlatformServiceImpl(
            dataValidator,
            appSelfServiceUserRepository,
            selfServiceRegistrationRepository,
            passwordValidationPolicyRepository,
            platformPasswordEncoder,
            selfServiceAuthorizationTokenService,
            applicationEventPublisher,
            env,
            transactionDateUtil,
            notificationDeliveryModeUtil,
            notificationCooldownCache,
            stepUpSettingsProvider,
            authenticationTokenService,
            notificationService,
            transactionManager);

    ThreadLocalContextUtil.setTenant(
        new FineractPlatformTenant(1L, "default", "Default", "UTC", null));
  }

  @AfterEach
  void tearDown() {
    ThreadLocalContextUtil.reset();
  }

  // -------------------------------------------------------------------------
  // createForgotPasswordRequest
  // -------------------------------------------------------------------------

  @Test
  void createForgotPasswordRequest_persistsPasswordResetRequest() {
    // Given
    LocalDateTime createdAt = LocalDateTime.of(2026, 4, 13, 12, 0, 0);
    LocalDateTime expectedExpiry = LocalDateTime.of(2026, 4, 13, 12, 0, 30);
    stubResetRequest(createdAt, expectedExpiry);

    // When
    SelfServiceRegistration result = service.createForgotPasswordRequest("{\"username\":\"jdoe\"}");

    // Then
    assertNotNull(result);
    assertEquals(SelfServiceRequestType.PASSWORD_RESET, result.getRequestType());
    assertEquals("123456", result.getExternalAuthorizationToken());
    assertEquals(expectedExpiry, result.getExpiresAt());

    verify(selfServiceRegistrationRepository)
        .saveAndFlush(argThat(request -> expectedExpiry.equals(request.getExpiresAt())));

    ArgumentCaptor<SelfServiceNotificationEvent> eventCaptor =
        ArgumentCaptor.forClass(SelfServiceNotificationEvent.class);
    verify(applicationEventPublisher).publishEvent(eventCaptor.capture());
    SelfServiceNotificationEvent event = eventCaptor.getValue();
    assertEquals(SelfServiceNotificationEvent.Type.PASSWORD_RESET_REQUESTED, event.getType());
    assertEquals("jdoe", event.getUsername());
    assertEquals("test@test.com", event.getEmail());
    assertEquals("5551234567", event.getMobileNumber());
    // A 30-second token is announced as 1 minute, not the old hardcoded 10.
    assertEquals(1, event.getContextData().get("expirationMinutes"));
  }

  @ParameterizedTest
  @CsvSource({"30, 1", "60, 1", "61, 2", "600, 10", "3600, 60"})
  void createForgotPasswordRequest_messageShowsTheRealTokenLifetime(
      long expirySeconds, int expectedMinutes) {
    LocalDateTime createdAt = LocalDateTime.of(2026, 4, 13, 12, 0, 0);
    stubResetRequest(createdAt, createdAt.plusSeconds(expirySeconds));

    service.createForgotPasswordRequest("{\"username\":\"jdoe\"}");

    ArgumentCaptor<SelfServiceNotificationEvent> eventCaptor =
        ArgumentCaptor.forClass(SelfServiceNotificationEvent.class);
    verify(applicationEventPublisher).publishEvent(eventCaptor.capture());
    assertEquals(expectedMinutes, eventCaptor.getValue().getContextData().get("expirationMinutes"));
  }

  /**
   * Stubs a reset request for user "jdoe" whose token is created and expires at the given times.
   */
  private void stubResetRequest(LocalDateTime createdAt, LocalDateTime expiry) {
    lenient()
        .when(dataValidator.validateAndExtractUsername("{\"username\":\"jdoe\"}"))
        .thenReturn("jdoe");
    when(selfServiceAuthorizationTokenService.generateToken()).thenReturn("123456");
    when(transactionDateUtil.getCurrentTenantLocalDateTime()).thenReturn(createdAt);
    when(selfServiceAuthorizationTokenService.calculateExpiry(any())).thenReturn(expiry);

    AppSelfServiceUser appUser = mock(AppSelfServiceUser.class);
    when(appUser.getId()).thenReturn(1L);
    when(appUser.getEmail()).thenReturn("test@test.com");
    when(appUser.getFirstname()).thenReturn("John");
    when(appUser.getLastname()).thenReturn("Doe");
    when(appUser.getUsername()).thenReturn("jdoe");

    Client client = mock(Client.class);
    when(client.getAccountNumber()).thenReturn("0001");
    when(client.getMobileNo()).thenReturn("5551234567");

    AppSelfServiceUserClientMapping mapping = mock(AppSelfServiceUserClientMapping.class);
    when(mapping.getClient()).thenReturn(client);
    Set<AppSelfServiceUserClientMapping> mappings = new HashSet<>();
    mappings.add(mapping);
    when(appUser.getAppUserClientMappings()).thenReturn(mappings);

    when(appSelfServiceUserRepository.findAppSelfServiceUserByName("jdoe")).thenReturn(appUser);
    lenient().when(notificationDeliveryModeUtil.determineMode(any(), any())).thenReturn(true);
  }

  @Test
  void createForgotPasswordRequest_sendsToTheMobileNumberWhenTheCallerAsksForIt() {
    LocalDateTime createdAt = LocalDateTime.of(2026, 4, 13, 12, 0, 0);
    stubResetRequest(createdAt, createdAt.plusSeconds(600));
    String body = "{\"username\":\"jdoe\",\"authenticationMode\":\"mobile\"}";
    when(dataValidator.validateAndExtractUsername(body)).thenReturn("jdoe");
    when(dataValidator.extractDeliveryPreference(body)).thenReturn("mobile");
    when(notificationDeliveryModeUtil.determineMode("test@test.com", "5551234567", "mobile"))
        .thenReturn(false);
    when(notificationService.canReachMobile(true, "test@test.com"))
        .thenReturn(CompletableFuture.completedFuture(true));

    service.createForgotPasswordRequest(body);

    // the channel check waits with no transaction open
    InOrder order = inOrder(transactionManager, notificationService);
    order.verify(transactionManager).getTransaction(any());
    order.verify(transactionManager).commit(any());
    order.verify(notificationService).canReachMobile(true, "test@test.com");
    order.verify(transactionManager).getTransaction(any());
    order.verify(transactionManager).commit(any());

    ArgumentCaptor<SelfServiceNotificationEvent> eventCaptor =
        ArgumentCaptor.forClass(SelfServiceNotificationEvent.class);
    verify(applicationEventPublisher).publishEvent(eventCaptor.capture());
    assertFalse(eventCaptor.getValue().isEmailMode());
    verify(notificationDeliveryModeUtil, never()).determineMode(any(), any());
  }

  @Test
  void createForgotPasswordRequest_keepsTheConfiguredPreferenceWithoutAChannel() {
    LocalDateTime createdAt = LocalDateTime.of(2026, 4, 13, 12, 0, 0);
    stubResetRequest(createdAt, createdAt.plusSeconds(600));

    service.createForgotPasswordRequest("{\"username\":\"jdoe\"}");

    ArgumentCaptor<SelfServiceNotificationEvent> eventCaptor =
        ArgumentCaptor.forClass(SelfServiceNotificationEvent.class);
    verify(applicationEventPublisher).publishEvent(eventCaptor.capture());
    assertTrue(eventCaptor.getValue().isEmailMode());
    verify(notificationDeliveryModeUtil).determineMode("test@test.com", "5551234567");
  }

  @ParameterizedTest
  @CsvSource({"mobile, true", ", false"})
  void createForgotPasswordRequest_refusesWhenTheMobileNumberCannotBeReached(
      String preference, boolean smsOrWhatsappOnly) {
    stubMobileRequest(preference);
    when(notificationService.canReachMobile(smsOrWhatsappOnly, "test@test.com"))
        .thenReturn(CompletableFuture.completedFuture(false));

    assertMobileRefused();
  }

  @Test
  void createForgotPasswordRequest_refusesWhenTheChannelCheckFails() {
    stubMobileRequest("mobile");
    when(notificationService.canReachMobile(true, "test@test.com"))
        .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("down")));

    assertMobileRefused();
  }

  @Test
  void createForgotPasswordRequest_doesNotWaitForeverForTheChannelCheck() {
    stubMobileRequest("mobile");
    when(notificationService.canReachMobile(true, "test@test.com"))
        .thenReturn(new CompletableFuture<>());

    assertTimeoutPreemptively(Duration.ofSeconds(15), this::assertMobileRefused);
  }

  /** User "jdoe" with an e-mail address and a mobile number, whose code goes to the mobile. */
  private void stubMobileRequest(String preference) {
    when(dataValidator.validateAndExtractUsername(any())).thenReturn("jdoe");
    when(dataValidator.extractDeliveryPreference(any())).thenReturn(preference);
    lenient().when(notificationDeliveryModeUtil.determineMode(any(), any())).thenReturn(false);
    lenient()
        .when(notificationDeliveryModeUtil.determineMode(any(), any(), any()))
        .thenReturn(false);
    Client client = mock(Client.class);
    when(client.getMobileNo()).thenReturn("5551234567");
    AppSelfServiceUserClientMapping mapping = mock(AppSelfServiceUserClientMapping.class);
    when(mapping.getClient()).thenReturn(client);
    AppSelfServiceUser appUser = mock(AppSelfServiceUser.class);
    when(appUser.getEmail()).thenReturn("test@test.com");
    when(appUser.getAppUserClientMappings()).thenReturn(Set.of(mapping));
    when(appSelfServiceUserRepository.findAppSelfServiceUserByName("jdoe")).thenReturn(appUser);
  }

  /** Refused with its own code, and nothing is created or sent. */
  private void assertMobileRefused() {
    SelfServicePasswordResetSmsUnavailableException refused =
        assertThrows(
            SelfServicePasswordResetSmsUnavailableException.class,
            () -> service.createForgotPasswordRequest("{}"));
    assertEquals(
        SelfServiceApiConstants.ERROR_SMS_UNAVAILABLE, refused.getGlobalisationMessageCode());
    verify(selfServiceRegistrationRepository, never())
        .saveAndFlush(any(SelfServiceRegistration.class));
    verify(applicationEventPublisher, never()).publishEvent(any());
  }

  @Test
  void createForgotPasswordRequest_throwsUserNotFoundWhenUserMissing() {
    when(dataValidator.validateAndExtractUsername("{\"username\":\"nonexistent\"}"))
        .thenReturn("nonexistent");
    when(appSelfServiceUserRepository.findAppSelfServiceUserByName("nonexistent")).thenReturn(null);

    assertThrows(
        SelfServiceUserNotFoundException.class,
        () -> service.createForgotPasswordRequest("{\"username\":\"nonexistent\"}"));

    verify(selfServiceRegistrationRepository, never())
        .saveAndFlush(any(SelfServiceRegistration.class));
    verify(applicationEventPublisher, never()).publishEvent(any());
  }

  @Test
  void createForgotPasswordRequest_throwsNoContactWhenUserHasNoEmailOrMobile() {
    when(dataValidator.validateAndExtractUsername("{\"username\":\"jdoe\"}")).thenReturn("jdoe");

    AppSelfServiceUser appUser = mock(AppSelfServiceUser.class);
    when(appUser.getEmail()).thenReturn(null);
    when(appUser.getAppUserClientMappings()).thenReturn(new HashSet<>());
    when(appSelfServiceUserRepository.findAppSelfServiceUserByName("jdoe")).thenReturn(appUser);

    assertThrows(
        SelfServicePasswordResetNoContactException.class,
        () -> service.createForgotPasswordRequest("{\"username\":\"jdoe\"}"));

    verify(selfServiceRegistrationRepository, never())
        .saveAndFlush(any(SelfServiceRegistration.class));
    verify(applicationEventPublisher, never()).publishEvent(any());
  }

  @Test
  void createForgotPasswordRequest_throwsValidationWhenUsernameBlank() {
    when(dataValidator.validateAndExtractUsername("{\"username\":\"\"}"))
        .thenThrow(new PlatformApiDataValidationException(java.util.List.of()));

    assertThrows(
        PlatformApiDataValidationException.class,
        () -> service.createForgotPasswordRequest("{\"username\":\"\"}"));

    verify(selfServiceRegistrationRepository, never())
        .saveAndFlush(any(SelfServiceRegistration.class));
    verify(appSelfServiceUserRepository, never()).findAppSelfServiceUserByName(any());
  }

  // -------------------------------------------------------------------------
  // renewPassword
  // -------------------------------------------------------------------------

  @Test
  void renewPassword_updatesEncodedPasswordFromExternalToken() {
    when(stepUpSettingsProvider.currentStrict()).thenReturn(StepUpSettings.defaults());
    SelfServiceRegistration request = mock(SelfServiceRegistration.class);
    AppSelfServiceUser appUser = stubSuccessfulRenew(request);

    CommandProcessingResult result = service.renewPassword("{}");

    assertNotNull(result);
    assertEquals(7L, result.getResourceId());
    verify(appUser).updatePassword("Strong#Abc123"); // first call with plain text
    verify(appUser).updatePassword("encoded-password"); // second call with encoded
    verify(appUser).updatePasswordResetRequired(false);
    verify(appUser).unlock();
    verify(appUser, never()).enable();
    verify(appSelfServiceUserRepository).saveAndFlush(appUser);
    verify(request).markConsumed();
    verify(selfServiceRegistrationRepository).saveAndFlush(request);
    verify(applicationEventPublisher).publishEvent(any(SelfServiceNotificationEvent.class));
  }

  @Test
  void renewPassword_revokesAllSessionsWhenSettingIsOn() {
    when(stepUpSettingsProvider.currentStrict())
        .thenReturn(
            StepUpSettings.fromProperties(Map.of("invalidateSessionsOnPasswordChange", "true")));
    stubSuccessfulRenew(mock(SelfServiceRegistration.class));

    service.renewPassword("{}");

    verify(authenticationTokenService).invalidateAllForUser(7L);
  }

  @Test
  void renewPassword_keepsSessionsWhenSettingIsOff() {
    when(stepUpSettingsProvider.currentStrict())
        .thenReturn(
            StepUpSettings.fromProperties(Map.of("invalidateSessionsOnPasswordChange", "false")));
    stubSuccessfulRenew(mock(SelfServiceRegistration.class));

    service.renewPassword("{}");

    verify(authenticationTokenService, never()).invalidateAllForUser(any());
  }

  @Test
  void renewPassword_failsWhenSettingsCannotBeRead() {
    when(stepUpSettingsProvider.currentStrict())
        .thenThrow(new IllegalStateException("settings unavailable"));
    when(dataValidator.validateForRenew("{}"))
        .thenReturn(
            new RenewPasswordData("Strong#Abc123", "Strong#Abc123", "external-token", null));
    SelfServiceRegistration request = mock(SelfServiceRegistration.class);
    when(request.getUsername()).thenReturn("jdoe");
    when(selfServiceRegistrationRepository.getRequestByExternalAuthorizationToken(
            "external-token", SelfServiceRequestType.PASSWORD_RESET))
        .thenReturn(request);
    AppSelfServiceUser appUser = mock(AppSelfServiceUser.class);
    when(appUser.getId()).thenReturn(7L);
    when(appSelfServiceUserRepository.findAppSelfServiceUserByName("jdoe")).thenReturn(appUser);
    when(appSelfServiceUserRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(appUser));

    assertThrows(IllegalStateException.class, () -> service.renewPassword("{}"));

    verify(authenticationTokenService, never()).invalidateAllForUser(any());
    verify(applicationEventPublisher, never()).publishEvent(any());
  }

  /** Stubs a valid, unconsumed, unexpired reset token for user "jdoe" (id 7). */
  private AppSelfServiceUser stubSuccessfulRenew(SelfServiceRegistration request) {
    RenewPasswordData data =
        new RenewPasswordData("Strong#Abc123", "Strong#Abc123", "external-token", null);
    when(dataValidator.validateForRenew("{}")).thenReturn(data);

    PasswordValidationPolicy policy = mock(PasswordValidationPolicy.class);
    when(passwordValidationPolicyRepository.findActivePasswordValidationPolicy())
        .thenReturn(policy);
    // validatePasswordAgainstPolicy is void – do nothing (default)

    when(request.getUsername()).thenReturn("jdoe");
    when(request.isConsumed()).thenReturn(false);
    when(request.isExpired(any())).thenReturn(false);
    when(selfServiceRegistrationRepository.getRequestByExternalAuthorizationToken(
            "external-token", SelfServiceRequestType.PASSWORD_RESET))
        .thenReturn(request);

    AppSelfServiceUser appUser = mock(AppSelfServiceUser.class);
    when(appUser.getId()).thenReturn(7L);
    when(appUser.getUsername()).thenReturn("jdoe");
    when(appUser.getFirstname()).thenReturn("John");
    when(appUser.getLastname()).thenReturn("Doe");
    when(appUser.getEmail()).thenReturn("test@test.com");
    when(appUser.getAppUserClientMappings()).thenReturn(new HashSet<>());
    when(appSelfServiceUserRepository.findAppSelfServiceUserByName("jdoe")).thenReturn(appUser);
    // renewPassword locks the row by id before mutating the password hash.
    when(appSelfServiceUserRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(appUser));
    when(platformPasswordEncoder.encode(any())).thenReturn("encoded-password");
    when(notificationDeliveryModeUtil.determineMode(any(), any())).thenReturn(true);
    return appUser;
  }

  @Test
  void renewPassword_throwsWhenTokenNotFound() {
    RenewPasswordData data =
        new RenewPasswordData("Strong#Abc123", "Strong#Abc123", "invalid-token", null);
    when(dataValidator.validateForRenew("{}")).thenReturn(data);

    when(passwordValidationPolicyRepository.findActivePasswordValidationPolicy()).thenReturn(null);

    when(selfServiceRegistrationRepository.getRequestByExternalAuthorizationToken(
            "invalid-token", SelfServiceRequestType.PASSWORD_RESET))
        .thenReturn(null);

    assertThrows(SelfServicePasswordResetTokenException.class, () -> service.renewPassword("{}"));

    verify(appSelfServiceUserRepository, never()).saveAndFlush(any());
  }

  @Test
  void renewPassword_throwsValidationWhenPasswordsDoNotMatch() {
    when(dataValidator.validateForRenew("{}"))
        .thenThrow(new PlatformApiDataValidationException(java.util.List.of()));

    assertThrows(PlatformApiDataValidationException.class, () -> service.renewPassword("{}"));

    verify(selfServiceRegistrationRepository, never())
        .getRequestByExternalAuthorizationToken(any(), any());
    verify(appSelfServiceUserRepository, never()).saveAndFlush(any());
  }

  @Test
  void renewPassword_throwsWhenTokenAlreadyConsumed() {
    RenewPasswordData data =
        new RenewPasswordData("Strong#Abc123", "Strong#Abc123", "external-token", null);
    when(dataValidator.validateForRenew("{}")).thenReturn(data);

    when(passwordValidationPolicyRepository.findActivePasswordValidationPolicy()).thenReturn(null);

    SelfServiceRegistration request = mock(SelfServiceRegistration.class);
    when(request.isConsumed()).thenReturn(true);
    when(selfServiceRegistrationRepository.getRequestByExternalAuthorizationToken(
            "external-token", SelfServiceRequestType.PASSWORD_RESET))
        .thenReturn(request);

    assertThrows(SelfServicePasswordResetTokenException.class, () -> service.renewPassword("{}"));

    verify(appSelfServiceUserRepository, never()).saveAndFlush(any());
  }

  @Test
  void renewPassword_throwsWhenTokenExpired() {
    RenewPasswordData data =
        new RenewPasswordData("Strong#Abc123", "Strong#Abc123", "external-token", null);
    when(dataValidator.validateForRenew("{}")).thenReturn(data);

    when(passwordValidationPolicyRepository.findActivePasswordValidationPolicy()).thenReturn(null);

    SelfServiceRegistration request = mock(SelfServiceRegistration.class);
    when(request.isConsumed()).thenReturn(false);
    when(request.isExpired(any())).thenReturn(true);
    when(selfServiceRegistrationRepository.getRequestByExternalAuthorizationToken(
            "external-token", SelfServiceRequestType.PASSWORD_RESET))
        .thenReturn(request);
    when(transactionDateUtil.getCurrentTenantLocalDateTime())
        .thenReturn(LocalDateTime.of(2026, 4, 13, 12, 0, 0));

    assertThrows(SelfServicePasswordResetTokenException.class, () -> service.renewPassword("{}"));

    verify(appSelfServiceUserRepository, never()).saveAndFlush(any());
  }

  // -------------------------------------------------------------------------
  // renewPassword with the username
  // -------------------------------------------------------------------------

  private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 24, 12, 0, 0);

  @Test
  void renewPassword_withTheUsername_acceptsTheCodeOfThatUser() {
    when(stepUpSettingsProvider.currentStrict()).thenReturn(StepUpSettings.defaults());
    SelfServiceRegistration code = resetRequest("111111", NOW.plusMinutes(10));
    AppSelfServiceUser appUser = mock(AppSelfServiceUser.class);
    when(appUser.getId()).thenReturn(7L);
    when(appSelfServiceUserRepository.findAppSelfServiceUserByName("jdoe")).thenReturn(appUser);
    when(appSelfServiceUserRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(appUser));
    stubCodesOfUser(code);

    assertEquals(7L, renewWithUsername("111111").getResourceId());

    assertTrue(code.isConsumed());
    verify(selfServiceRegistrationRepository, never())
        .getRequestByExternalAuthorizationToken(any(), any());
  }

  @Test
  void renewPassword_withTheUsername_theFifthWrongCodeEndsTheCode() {
    SelfServiceRegistration code = resetRequest("111111", NOW.plusMinutes(10));
    stubCodesOfUser(code);

    for (int attempt = 1; attempt <= 4; attempt++) {
      assertRenewFails("999999", SelfServiceApiConstants.ERROR_TOKEN_INVALID);
      assertEquals(attempt, code.getFailedAttempts());
    }
    assertRenewFails("999999", SelfServiceApiConstants.ERROR_TOKEN_EXPIRED);
    assertRenewFails("111111", SelfServiceApiConstants.ERROR_TOKEN_EXPIRED);

    verify(appSelfServiceUserRepository, never()).saveAndFlush(any());
  }

  @Test
  void renewPassword_withTheUsername_countsOnlyOnTheCodesThatStillWork() {
    SelfServiceRegistration expired = resetRequest("111111", NOW.minusMinutes(1));
    SelfServiceRegistration used = resetRequest("222222", NOW.plusMinutes(10));
    used.markConsumed();
    SelfServiceRegistration first = resetRequest("333333", NOW.plusMinutes(5));
    SelfServiceRegistration second = resetRequest("444444", NOW.plusMinutes(10));
    stubCodesOfUser(second, first, used, expired);

    assertRenewFails("999999", SelfServiceApiConstants.ERROR_TOKEN_INVALID);

    assertEquals(1, first.getFailedAttempts());
    assertEquals(1, second.getFailedAttempts());
    assertEquals(0, used.getFailedAttempts());
    assertEquals(0, expired.getFailedAttempts());
    assertRenewFails("222222", SelfServiceApiConstants.ERROR_TOKEN_CONSUMED);
    assertRenewFails("111111", SelfServiceApiConstants.ERROR_TOKEN_EXPIRED);
  }

  @Test
  void renewPassword_withAUsernameWithoutCodes_isAnInvalidCode() {
    stubCodesOfUser();
    assertRenewFails("111111", SelfServiceApiConstants.ERROR_TOKEN_INVALID);
  }

  private static SelfServiceRegistration resetRequest(String code, LocalDateTime expiresAt) {
    return SelfServiceRegistration.instance(
        null,
        "0001",
        "John",
        null,
        "Doe",
        null,
        "test@test.com",
        code,
        code,
        "jdoe",
        "PASSWORD_RESET",
        SelfServiceRequestType.PASSWORD_RESET,
        expiresAt,
        NOW.minusMinutes(5));
  }

  private void stubCodesOfUser(SelfServiceRegistration... newestFirst) {
    when(selfServiceRegistrationRepository.findByUsernameForUpdate(
            "jdoe", SelfServiceRequestType.PASSWORD_RESET))
        .thenReturn(List.of(newestFirst));
    when(transactionDateUtil.getCurrentTenantLocalDateTime()).thenReturn(NOW);
  }

  private CommandProcessingResult renewWithUsername(String code) {
    when(dataValidator.validateForRenew("{}"))
        .thenReturn(new RenewPasswordData("Strong#Abc123", "Strong#Abc123", code, "jdoe"));
    return service.renewPassword("{}");
  }

  private void assertRenewFails(String code, String error) {
    assertEquals(
        error,
        assertThrows(SelfServicePasswordResetTokenException.class, () -> renewWithUsername(code))
            .getGlobalisationMessageCode());
  }
}
