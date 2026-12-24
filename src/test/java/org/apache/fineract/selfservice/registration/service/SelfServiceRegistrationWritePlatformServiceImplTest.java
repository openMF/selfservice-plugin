/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.registration.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import jakarta.servlet.http.HttpServletRequest;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import org.apache.fineract.command.core.CommandDispatcher;
import org.apache.fineract.infrastructure.businessdate.domain.BusinessDateType;
import org.apache.fineract.infrastructure.core.api.JsonCommand;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.infrastructure.core.service.TransactionDateManagementService;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.infrastructure.security.service.PlatformPasswordEncoder;
import org.apache.fineract.onboarding.service.SelfServiceOnboardingStepService;
import org.apache.fineract.organisation.office.domain.Office;
import org.apache.fineract.portfolio.client.data.ClientIdentifierCreateResponse;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.portfolio.client.domain.ClientRepositoryWrapper;
import org.apache.fineract.portfolio.client.exception.ClientNotFoundException;
import org.apache.fineract.portfolio.client.service.ClientWritePlatformService;
import org.apache.fineract.selfservice.registration.SelfServiceApiConstants;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRegistration;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRegistrationRepository;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRequestType;
import org.apache.fineract.selfservice.registration.exception.SelfServiceEnrollmentConflictException;
import org.apache.fineract.selfservice.registration.exception.SelfServiceRegistrationNotFoundException;
import org.apache.fineract.selfservice.registration.exception.SelfServiceUserInactivatedException;
import org.apache.fineract.selfservice.security.service.SelfServiceDeviceFingerprintService;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserClientMappingRepository;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserRepository;
import org.apache.fineract.selfservice.useradministration.domain.SelfServiceUserDomainService;
import org.apache.fineract.selfservice.useradministration.service.AppSelfServiceUserReadPlatformService;
import org.apache.fineract.useradministration.domain.AppUser;
import org.apache.fineract.useradministration.domain.AppUserRepository;
import org.apache.fineract.useradministration.domain.PasswordValidationPolicy;
import org.apache.fineract.useradministration.domain.PasswordValidationPolicyRepository;
import org.apache.fineract.useradministration.domain.Role;
import org.apache.fineract.useradministration.domain.RoleRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unchecked")
class SelfServiceRegistrationWritePlatformServiceImplTest {

  @Mock private SelfServiceRegistrationRepository selfServiceRegistrationRepository;
  @Mock private FromJsonHelper fromApiJsonHelper;

  @Mock
  private SelfServiceRegistrationReadPlatformService selfServiceRegistrationReadPlatformService;

  @Mock private ClientRepositoryWrapper clientRepository;
  @Mock private PasswordValidationPolicyRepository passwordValidationPolicyRepository;
  @Mock private SelfServiceUserDomainService userDomainService;
  @Mock private AppSelfServiceUserReadPlatformService appUserReadPlatformService;
  @Mock private RoleRepository roleRepository;
  @Mock private AppSelfServiceUserClientMappingRepository appUserClientMappingRepository;
  @Mock private JdbcTemplate jdbcTemplate;
  @Mock private AppUserRepository appUserRepository;
  @Mock private ClientWritePlatformService clientWritePlatformService;
  @Mock private Environment env;
  @Mock private PlatformPasswordEncoder platformPasswordEncoder;
  @Mock private AppSelfServiceUserRepository appSelfServiceUserRepository;
  @Mock private SelfServiceAuthorizationTokenService selfServiceAuthorizationTokenService;
  @Mock private ApplicationEventPublisher applicationEventPublisher;
  @Mock private TransactionDateUtil transactionDateUtil;
  @Mock private TransactionDateManagementService transactionDateManagementService;
  @Mock private CommandDispatcher commandDispatcher;
  @Mock private SelfServiceDeviceFingerprintService deviceFingerprintService;
  @Mock private SelfServiceOnboardingStepService onboardingStepService;
  @Mock private HttpServletRequest httpServletRequest;

  private SelfServiceRegistrationWritePlatformServiceImpl service;

  @BeforeEach
  void setUp() {
    service =
        new SelfServiceRegistrationWritePlatformServiceImpl(
            selfServiceRegistrationRepository,
            fromApiJsonHelper,
            selfServiceRegistrationReadPlatformService,
            clientRepository,
            passwordValidationPolicyRepository,
            userDomainService,
            appUserReadPlatformService,
            roleRepository,
            appUserClientMappingRepository,
            jdbcTemplate,
            appUserRepository,
            clientWritePlatformService,
            env,
            platformPasswordEncoder,
            appSelfServiceUserRepository,
            selfServiceAuthorizationTokenService,
            applicationEventPublisher,
            transactionDateUtil,
            transactionDateManagementService,
            commandDispatcher,
            deviceFingerprintService,
            onboardingStepService);

    LocalDate businessDate = LocalDate.of(2026, 1, 2);
    HashMap<BusinessDateType, LocalDate> businessDates = new HashMap<>();
    businessDates.put(BusinessDateType.BUSINESS_DATE, businessDate);
    businessDates.put(BusinessDateType.COB_DATE, businessDate.minusDays(1));
    ThreadLocalContextUtil.setBusinessDates(businessDates);
    ThreadLocalContextUtil.setTenant(
        new FineractPlatformTenant(1L, "default", "Default", "UTC", null));
  }

  @AfterEach
  void tearDown() {
    ThreadLocalContextUtil.reset();
  }

  @Test
  void createRegistrationRequest_throwsOnInvalidPayload() {
    org.mockito.Mockito.lenient()
        .when(
            fromApiJsonHelper.extractStringNamed(
                eq(SelfServiceApiConstants.accountNumberParamName), any()))
        .thenReturn(null);
    org.mockito.Mockito.lenient()
        .when(
            fromApiJsonHelper.extractStringNamed(
                eq(SelfServiceApiConstants.authenticationModeParamName), any()))
        .thenReturn("email");

    PasswordValidationPolicy policy = mock(PasswordValidationPolicy.class);
    when(passwordValidationPolicyRepository.findActivePasswordValidationPolicy())
        .thenReturn(policy);

    assertThrows(
        PlatformApiDataValidationException.class, () -> service.createRegistrationRequest("{}"));
  }

  @Test
  void createRegistrationRequest_throwsClientNotFound() {
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.accountNumberParamName), any()))
        .thenReturn("12345");
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.firstNameParamName), any()))
        .thenReturn("John");
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.middleNameParamName), any()))
        .thenReturn(null);
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.lastNameParamName), any()))
        .thenReturn("Doe");
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.usernameParamName), any()))
        .thenReturn("jdoe");
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.passwordParamName), any()))
        .thenReturn("Strong#Abc123");
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.authenticationModeParamName), any()))
        .thenReturn("email");
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.emailParamName), any()))
        .thenReturn("john@test.com");

    PasswordValidationPolicy policy = mock(PasswordValidationPolicy.class);
    when(policy.getRegex()).thenReturn(".*");
    when(passwordValidationPolicyRepository.findActivePasswordValidationPolicy())
        .thenReturn(policy);
    when(appUserReadPlatformService.isUsernameExist("jdoe")).thenReturn(false);
    when(selfServiceRegistrationReadPlatformService.isClientExist(
            anyString(), anyString(), any(), anyString(), any(), anyBoolean()))
        .thenReturn(false);

    assertThrows(ClientNotFoundException.class, () -> service.createRegistrationRequest("{}"));
    // An unmatched caller must not learn whether the account number has a self-service user
    verify(appUserClientMappingRepository, never()).existsByClientId(any());
  }

  @Test
  void createRegistrationRequest_persistsRegistration() {
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.accountNumberParamName), any()))
        .thenReturn("12345");
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.firstNameParamName), any()))
        .thenReturn("John");
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.middleNameParamName), any()))
        .thenReturn(null);
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.lastNameParamName), any()))
        .thenReturn("Doe");
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.usernameParamName), any()))
        .thenReturn("jdoe");
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.passwordParamName), any()))
        .thenReturn("Strong#Abc123");
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.authenticationModeParamName), any()))
        .thenReturn("email");
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.emailParamName), any()))
        .thenReturn("john@test.com");

    PasswordValidationPolicy policy = mock(PasswordValidationPolicy.class);
    when(policy.getRegex()).thenReturn(".*");
    when(passwordValidationPolicyRepository.findActivePasswordValidationPolicy())
        .thenReturn(policy);
    when(appUserReadPlatformService.isUsernameExist("jdoe")).thenReturn(false);
    when(selfServiceRegistrationReadPlatformService.isClientExist(
            anyString(), anyString(), any(), anyString(), any(), anyBoolean()))
        .thenReturn(true);

    Client client = mock(Client.class);
    when(clientRepository.getClientByAccountNumber("12345")).thenReturn(client);
    when(selfServiceAuthorizationTokenService.generateToken()).thenReturn("123456");

    LocalDateTime createdAt = LocalDateTime.of(2026, 1, 2, 10, 0, 0);
    LocalDateTime expectedExpiry = LocalDateTime.of(2026, 1, 2, 10, 0, 30);
    when(transactionDateUtil.getCurrentTenantLocalDateTime()).thenReturn(createdAt);
    when(selfServiceAuthorizationTokenService.calculateExpiry(any())).thenReturn(expectedExpiry);
    when(platformPasswordEncoder.encode(any())).thenReturn("encoded-password");

    SelfServiceRegistration result = service.createRegistrationRequest("{}");
    assertNotNull(result);
    assertEquals("encoded-password", result.getPassword());
  }

  @Test
  void createRegistrationRequest_rejectsClientThatAlreadyHasUser() {
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.accountNumberParamName), any()))
        .thenReturn("12345");
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.firstNameParamName), any()))
        .thenReturn("John");
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.middleNameParamName), any()))
        .thenReturn(null);
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.lastNameParamName), any()))
        .thenReturn("Doe");
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.usernameParamName), any()))
        .thenReturn("jdoe2");
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.passwordParamName), any()))
        .thenReturn("Strong#Abc123");
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.authenticationModeParamName), any()))
        .thenReturn("email");
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.emailParamName), any()))
        .thenReturn("john@test.com");

    PasswordValidationPolicy policy = mock(PasswordValidationPolicy.class);
    when(policy.getRegex()).thenReturn(".*");
    when(passwordValidationPolicyRepository.findActivePasswordValidationPolicy())
        .thenReturn(policy);
    when(appUserReadPlatformService.isUsernameExist("jdoe2")).thenReturn(false);
    when(selfServiceRegistrationReadPlatformService.isClientExist(
            anyString(), anyString(), any(), anyString(), any(), anyBoolean()))
        .thenReturn(true);

    Client client = mock(Client.class);
    when(client.getId()).thenReturn(7L);
    when(clientRepository.getClientByAccountNumber("12345")).thenReturn(client);
    when(appUserClientMappingRepository.existsByClientId(7L)).thenReturn(true);

    SelfServiceEnrollmentConflictException ex =
        assertThrows(
            SelfServiceEnrollmentConflictException.class,
            () -> service.createRegistrationRequest("{}"));
    assertEquals(
        "error.msg.self.service.client.already.linked", ex.getUserMessageGlobalisationCode());
    assertEquals(SelfServiceApiConstants.accountNumberParamName, ex.getParameterName());
    // Rejected before a token is created, stored or sent
    verify(selfServiceAuthorizationTokenService, never()).generateToken();
    verify(selfServiceRegistrationRepository, never()).saveAndFlush(any());
    verifyNoInteractions(applicationEventPublisher);
  }

  @Test
  void createSelfServiceUser_throwsOnInvalidPayload() {
    when(fromApiJsonHelper.extractLongNamed(eq(SelfServiceApiConstants.requestIdParamName), any()))
        .thenReturn(null);

    assertThrows(
        PlatformApiDataValidationException.class,
        () -> service.createSelfServiceUser("{}", httpServletRequest));
  }

  @Test
  void createSelfServiceUser_throwsNotFound() {
    when(fromApiJsonHelper.extractLongNamed(eq(SelfServiceApiConstants.requestIdParamName), any()))
        .thenReturn(1L);
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.externalAuthenticationTokenParamName), any()))
        .thenReturn(null);
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.authenticationTokenParamName), any()))
        .thenReturn("123456");
    when(selfServiceRegistrationRepository.getRequestByIdAndAuthenticationToken(
            1L, "123456", SelfServiceRequestType.REGISTRATION))
        .thenReturn(null);

    assertThrows(
        SelfServiceRegistrationNotFoundException.class,
        () -> service.createSelfServiceUser("{}", httpServletRequest));
  }

  @Test
  void createSelfServiceUser_acceptsRequestIdAboveIntRange() {
    when(fromApiJsonHelper.extractLongNamed(eq(SelfServiceApiConstants.requestIdParamName), any()))
        .thenReturn(3000000000L);
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.externalAuthenticationTokenParamName), any()))
        .thenReturn(null);
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.authenticationTokenParamName), any()))
        .thenReturn("abc");

    assertThrows(
        SelfServiceRegistrationNotFoundException.class,
        () -> service.createSelfServiceUser("{}", httpServletRequest));
    verify(selfServiceRegistrationRepository)
        .getRequestByIdAndAuthenticationToken(
            3000000000L, "abc", SelfServiceRequestType.REGISTRATION);
  }

  @Test
  void confirmEnrollment_acceptsRequestIdAboveIntRange() {
    when(fromApiJsonHelper.extractLongNamed(eq(SelfServiceApiConstants.requestIdParamName), any()))
        .thenReturn(3000000000L);
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.externalAuthenticationTokenParamName), any()))
        .thenReturn(null);
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.authenticationTokenParamName), any()))
        .thenReturn("abc");
    String body = "{\"requestId\":3000000000,\"authenticationToken\":\"abc\"}";

    assertThrows(
        SelfServiceRegistrationNotFoundException.class, () -> service.confirmEnrollment(body));
    verify(selfServiceRegistrationRepository)
        .getRequestByIdAndAuthenticationToken(
            3000000000L, "abc", SelfServiceRequestType.ENROLLMENT);
  }

  @ParameterizedTest
  @EnumSource(
      value = SelfServiceRequestType.class,
      names = {"ENROLLMENT", "REGISTRATION", "PASSWORD_RESET"})
  void confirmEnrollment_refusesAUserInactivatedByStaffAndKeepsTheToken(
      SelfServiceRequestType type) {
    SelfServiceRegistration request = mock(SelfServiceRegistration.class);
    when(request.getUsername()).thenReturn("maria");
    AppSelfServiceUser user = mock(AppSelfServiceUser.class);
    when(user.isInactivatedByStaff()).thenReturn(true);
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.externalAuthenticationTokenParamName), any()))
        .thenReturn("123456");
    lenient()
        .when(
            selfServiceRegistrationRepository.getRequestByExternalAuthorizationToken(
                "123456", type))
        .thenReturn(request);
    when(appSelfServiceUserRepository.findAppSelfServiceUserByName("maria")).thenReturn(user);
    when(user.getId()).thenReturn(7L);
    when(appSelfServiceUserRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(user));
    String body = "{\"externalAuthenticationToken\":\"123456\"}";

    assertThrows(
        SelfServiceUserInactivatedException.class, () -> service.confirmEnrollment(body));

    verify(request, never()).markConsumed();
    verify(user, never()).enable();
    verify(appSelfServiceUserRepository, never()).saveAndFlush(any());
  }

  @Test
  void createSelfServiceUser_returnsUserWithId() {
    when(fromApiJsonHelper.extractLongNamed(eq(SelfServiceApiConstants.requestIdParamName), any()))
        .thenReturn(1L);
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.externalAuthenticationTokenParamName), any()))
        .thenReturn(null);
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.authenticationTokenParamName), any()))
        .thenReturn("123456");

    SelfServiceRegistration registration = mock(SelfServiceRegistration.class);
    when(registration.getUsername()).thenReturn("jdoe");
    when(registration.getPassword()).thenReturn("pass");
    when(registration.getEmail()).thenReturn("test@test.com");

    Client client = mock(Client.class);
    when(client.getFirstname()).thenReturn("John");
    when(client.getLastname()).thenReturn("Doe");
    when(registration.getClient()).thenReturn(client);

    Office office = mock(Office.class);
    when(client.getOffice()).thenReturn(office);

    when(selfServiceRegistrationRepository.getRequestByIdAndAuthenticationToken(
            1L, "123456", SelfServiceRequestType.REGISTRATION))
        .thenReturn(registration);

    Role role = mock(Role.class);
    when(roleRepository.getRoleByName(SelfServiceApiConstants.SELF_SERVICE_USER_ROLE))
        .thenReturn(role);

    FineractPlatformTenant tenant =
        new FineractPlatformTenant(1L, "default", "Default", "UTC", null);
    ThreadLocalContextUtil.setTenant(tenant);
    try {
      AppSelfServiceUser result = service.createSelfServiceUser("{}", httpServletRequest);
      assertNotNull(result);
    } finally {
      ThreadLocalContextUtil.setTenant(null);
    }
  }

  @Test
  void createSelfServiceUser_acceptsExternalAuthenticationToken() {
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.externalAuthenticationTokenParamName), any()))
        .thenReturn("external-token");

    SelfServiceRegistration registration = mock(SelfServiceRegistration.class);
    when(registration.getUsername()).thenReturn("jdoe");
    when(registration.getPassword()).thenReturn("encoded-pass");
    when(registration.getEmail()).thenReturn("test@test.com");

    Client client = mock(Client.class);
    Office office = mock(Office.class);
    when(client.getOffice()).thenReturn(office);
    when(client.getFirstname()).thenReturn("John");
    when(client.getLastname()).thenReturn("Doe");
    when(registration.getClient()).thenReturn(client);

    when(selfServiceRegistrationRepository.getRequestByExternalAuthorizationToken(
            "external-token", SelfServiceRequestType.REGISTRATION))
        .thenReturn(registration);

    Role role = mock(Role.class);
    when(roleRepository.getRoleByName(SelfServiceApiConstants.SELF_SERVICE_USER_ROLE))
        .thenReturn(role);

    FineractPlatformTenant tenant =
        new FineractPlatformTenant(1L, "default", "Default", "UTC", null);
    ThreadLocalContextUtil.setTenant(tenant);
    try {
      AppSelfServiceUser result = service.createSelfServiceUser("{}", httpServletRequest);
      assertNotNull(result);
    } finally {
      ThreadLocalContextUtil.setTenant(null);
    }
  }

  @Test
  void createSelfServiceUser_createsAnEnabledUserThatCanLogIn() {
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.externalAuthenticationTokenParamName), any()))
        .thenReturn("external-token");

    SelfServiceRegistration registration = mock(SelfServiceRegistration.class);
    when(registration.getUsername()).thenReturn("jdoe");
    when(registration.getPassword()).thenReturn("encoded-pass");
    when(registration.getEmail()).thenReturn("test@test.com");

    Client client = mock(Client.class);
    when(client.getOffice()).thenReturn(mock(Office.class));
    when(registration.getClient()).thenReturn(client);

    when(selfServiceRegistrationRepository.getRequestByExternalAuthorizationToken(
            "external-token", SelfServiceRequestType.REGISTRATION))
        .thenReturn(registration);
    when(roleRepository.getRoleByName(SelfServiceApiConstants.SELF_SERVICE_USER_ROLE))
        .thenReturn(mock(Role.class));

    ThreadLocalContextUtil.setTenant(
        new FineractPlatformTenant(1L, "default", "Default", "UTC", null));
    try {
      AppSelfServiceUser result = service.createSelfServiceUser("{}", httpServletRequest);
      assertTrue(result.isEnabled());
    } finally {
      ThreadLocalContextUtil.setTenant(null);
    }
  }

  @Test
  void createSelfServiceUser_rejectsClientThatAlreadyHasUser() {
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.externalAuthenticationTokenParamName), any()))
        .thenReturn("external-token");

    SelfServiceRegistration registration = mock(SelfServiceRegistration.class);
    when(registration.getUsername()).thenReturn("jdoe2");
    when(registration.getPassword()).thenReturn("encoded-pass");
    when(registration.getEmail()).thenReturn("test@test.com");

    Client client = mock(Client.class);
    Office office = mock(Office.class);
    when(client.getOffice()).thenReturn(office);
    when(client.getFirstname()).thenReturn("John");
    when(client.getLastname()).thenReturn("Doe");
    when(registration.getClient()).thenReturn(client);

    when(selfServiceRegistrationRepository.getRequestByExternalAuthorizationToken(
            "external-token", SelfServiceRequestType.REGISTRATION))
        .thenReturn(registration);

    Role role = mock(Role.class);
    when(roleRepository.getRoleByName(SelfServiceApiConstants.SELF_SERVICE_USER_ROLE))
        .thenReturn(role);

    // A request created before the client got its user is only caught by the database
    doThrow(
            new DataIntegrityViolationException(
                "could not execute statement",
                new SQLException(
                    "ERROR: duplicate key value violates unique constraint"
                        + " \"unique_self_client\"")))
        .when(appUserClientMappingRepository)
        .saveClientUserMapping(any(), any());

    SelfServiceEnrollmentConflictException ex =
        assertThrows(
            SelfServiceEnrollmentConflictException.class,
            () -> service.createSelfServiceUser("{}", httpServletRequest));
    assertEquals(
        "error.msg.self.service.client.already.linked", ex.getUserMessageGlobalisationCode());
    verifyNoInteractions(applicationEventPublisher);
  }

  @Test
  void createSelfServiceUser_rejectsUsernameTakenAfterTheRequestWasMade() {
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.externalAuthenticationTokenParamName), any()))
        .thenReturn("external-token");

    SelfServiceRegistration registration = mock(SelfServiceRegistration.class);
    when(registration.getUsername()).thenReturn("jdoe");
    when(selfServiceRegistrationRepository.getRequestByExternalAuthorizationToken(
            "external-token", SelfServiceRequestType.REGISTRATION))
        .thenReturn(registration);
    // Another request with the same username was confirmed first
    when(appUserReadPlatformService.isUsernameExist("jdoe")).thenReturn(true);

    SelfServiceEnrollmentConflictException ex =
        assertThrows(
            SelfServiceEnrollmentConflictException.class,
            () -> service.createSelfServiceUser("{}", httpServletRequest));
    assertEquals("error.msg.user.duplicate.username", ex.getUserMessageGlobalisationCode());
    verify(registration, never()).markConsumed();
    verify(appSelfServiceUserRepository, never()).saveAndFlush(any());
    verifyNoInteractions(applicationEventPublisher);
  }

  @Test
  void createSelfServiceUser_throwsWhenConsumedOrExpired() {
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.externalAuthenticationTokenParamName), any()))
        .thenReturn("external-token");

    SelfServiceRegistration registration = mock(SelfServiceRegistration.class);
    when(registration.isExpired(any())).thenReturn(true);
    when(selfServiceRegistrationRepository.getRequestByExternalAuthorizationToken(
            "external-token", SelfServiceRequestType.REGISTRATION))
        .thenReturn(registration);

    assertThrows(
        org.apache.fineract.infrastructure.core.exception.PlatformDataIntegrityException.class,
        () -> service.createSelfServiceUser("{}", httpServletRequest));
  }

  @Test
  void createRegistrationRequest_rejectsMissingPassword() {
    stubRegistrationRequest(null, "email");

    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.createRegistrationRequest("{}"));
    assertOnlyPasswordError(ex);
    verify(appUserReadPlatformService, never()).isUsernameExist(any());
    verify(platformPasswordEncoder, never()).encode(any());
  }

  @Test
  void selfEnroll_rejectsMissingPassword() {
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.usernameParamName), any()))
        .thenReturn("jdoe");
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.passwordParamName), any()))
        .thenReturn(null);
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.authenticationModeParamName), any()))
        .thenReturn("email");
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.emailParamName), any()))
        .thenReturn("john@test.com");
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.mobileNumberParamName), any()))
        .thenReturn(null);

    PasswordValidationPolicy policy = mock(PasswordValidationPolicy.class);
    when(policy.getRegex()).thenReturn(".*");
    when(passwordValidationPolicyRepository.findActivePasswordValidationPolicy())
        .thenReturn(policy);

    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.selfEnroll("{}", httpServletRequest));
    assertOnlyPasswordError(ex);
    verify(clientWritePlatformService, never()).createClient(any());
  }

  @ParameterizedTest
  @ValueSource(strings = {"null", "\"abc\"", "{}", "3", "2.5", "4294967297"})
  void selfEnroll_rejectsAnInvalidLegalFormIdWithA400(String legalFormId) {
    // an existing username must not turn the legalFormId 400 into a 409
    lenient().when(appUserReadPlatformService.isUsernameExist("jdoe")).thenReturn(true);
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.usernameParamName), any()))
        .thenReturn("jdoe");
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.passwordParamName), any()))
        .thenReturn("Strong#Abc123");
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.authenticationModeParamName), any()))
        .thenReturn("email");
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.emailParamName), any()))
        .thenReturn("john@test.com");
    PasswordValidationPolicy policy = mock(PasswordValidationPolicy.class);
    when(policy.getRegex()).thenReturn(".*");
    when(passwordValidationPolicyRepository.findActivePasswordValidationPolicy())
        .thenReturn(policy);

    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () ->
                service.selfEnroll(
                    "{\"legalFormId\":" + legalFormId + ",\"firstname\":\"John\"}",
                    httpServletRequest));

    assertEquals(
        SelfServiceApiConstants.legalFormIdParamName, ex.getErrors().get(0).getParameterName());
    verify(clientWritePlatformService, never()).createClient(any());
  }

  @ParameterizedTest
  @ValueSource(strings = {"\"abc\"", "true", "{}", "[2]", "2.7", "0", "-1"})
  void selfEnroll_rejectsAnInvalidOfficeIdWithA400(String officeId) {
    // an existing username must not turn the officeId 400 into a 409
    lenient().when(appUserReadPlatformService.isUsernameExist("jdoe")).thenReturn(true);
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.usernameParamName), any()))
        .thenReturn("jdoe");
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.passwordParamName), any()))
        .thenReturn("Strong#Abc123");
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.authenticationModeParamName), any()))
        .thenReturn("email");
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.emailParamName), any()))
        .thenReturn("john@test.com");
    PasswordValidationPolicy policy = mock(PasswordValidationPolicy.class);
    when(policy.getRegex()).thenReturn(".*");
    when(passwordValidationPolicyRepository.findActivePasswordValidationPolicy())
        .thenReturn(policy);

    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () ->
                service.selfEnroll(
                    "{\"officeId\":" + officeId + ",\"firstname\":\"John\"}", httpServletRequest));

    assertEquals(
        SelfServiceApiConstants.officeIdParamName, ex.getErrors().get(0).getParameterName());
    verify(clientWritePlatformService, never()).createClient(any());
  }

  @Test
  void selfEnroll_doesNotLogThePassword() {
    Logger logger =
        (Logger) LoggerFactory.getLogger(SelfServiceRegistrationWritePlatformServiceImpl.class);
    ListAppender<ILoggingEvent> logs = new ListAppender<>();
    logs.start();
    logger.addAppender(logs);
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.usernameParamName), any()))
        .thenReturn("jdoe");
    // a blank password stops the request at validation, after the point where the body was logged
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.passwordParamName), any()))
        .thenReturn(null);
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.authenticationModeParamName), any()))
        .thenReturn("email");
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.emailParamName), any()))
        .thenReturn("john@test.com");
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.mobileNumberParamName), any()))
        .thenReturn(null);
    PasswordValidationPolicy policy = mock(PasswordValidationPolicy.class);
    when(policy.getRegex()).thenReturn(".*");
    when(passwordValidationPolicyRepository.findActivePasswordValidationPolicy())
        .thenReturn(policy);

    try {
      assertThrows(
          PlatformApiDataValidationException.class,
          () ->
              service.selfEnroll(
                  "{\"username\":\"jdoe\",\"password\":\"Secret#Pass99\"}", httpServletRequest));
    } finally {
      logger.detachAppender(logs);
    }

    assertTrue(
        logs.list.stream().noneMatch(e -> e.getFormattedMessage().contains("Secret#Pass99")));
  }

  @Test
  void createClientIdentifierFromEnrollment_doesNotLogTheDocumentKey() {
    Logger logger =
        (Logger) LoggerFactory.getLogger(SelfServiceRegistrationWritePlatformServiceImpl.class);
    ListAppender<ILoggingEvent> logs = new ListAppender<>();
    logs.start();
    logger.addAppender(logs);
    when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), any(), any())).thenReturn(1);
    when(commandDispatcher.dispatch(any()))
        .thenReturn(() -> new ClientIdentifierCreateResponse(7L, 1L, 99L));
    JsonObject json =
        JsonParser.parseString("{\"documentKey\":\"1-1234-5678\",\"documentTypeId\":5}")
            .getAsJsonObject();

    try {
      ReflectionTestUtils.invokeMethod(service, "createClientIdentifierFromEnrollment", 7L, json);
    } finally {
      logger.detachAppender(logs);
    }

    verify(commandDispatcher).dispatch(any());
    assertTrue(logs.list.stream().noneMatch(e -> e.getFormattedMessage().contains("1-1234-5678")));
  }

  @Test
  void duplicateExternalIdConflict_doesNotLogTheExternalId() {
    Logger logger =
        (Logger) LoggerFactory.getLogger(SelfServiceRegistrationWritePlatformServiceImpl.class);
    ListAppender<ILoggingEvent> logs = new ListAppender<>();
    logs.start();
    logger.addAppender(logs);
    when(jdbcTemplate.queryForObject(anyString(), eq(Long.class), any())).thenReturn(42L);

    try {
      ReflectionTestUtils.invokeMethod(service, "buildDuplicateExternalIdConflict", "1-1234-5678");
    } finally {
      logger.detachAppender(logs);
    }

    assertTrue(logs.list.stream().noneMatch(e -> e.getFormattedMessage().contains("1-1234-5678")));
  }

  @Test
  void selfEnroll_neverCreatesAStaffClient() {
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.usernameParamName), any()))
        .thenReturn("jdoe");
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.passwordParamName), any()))
        .thenReturn("Strong#Abc123");
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.authenticationModeParamName), any()))
        .thenReturn("email");
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.emailParamName), any()))
        .thenReturn("john@test.com");
    PasswordValidationPolicy policy = mock(PasswordValidationPolicy.class);
    when(policy.getRegex()).thenReturn(".*");
    when(passwordValidationPolicyRepository.findActivePasswordValidationPolicy())
        .thenReturn(policy);
    when(jdbcTemplate.queryForObject(anyString(), eq(Long.class), any())).thenReturn(1L);
    when(appUserRepository.findById(1L)).thenReturn(Optional.of(mock(AppUser.class)));
    ArgumentCaptor<JsonCommand> command = ArgumentCaptor.forClass(JsonCommand.class);
    when(clientWritePlatformService.createClient(command.capture()))
        .thenThrow(new IllegalStateException("stop after createClient"));

    TransactionSynchronizationManager.initSynchronization();
    try {
      assertThrows(
          IllegalStateException.class,
          () ->
              service.selfEnroll(
                  "{\"legalFormId\":1,\"officeId\":1,\"firstname\":\"John\","
                      + "\"lastname\":\"Doe\",\"isStaff\":true}",
                  httpServletRequest));
    } finally {
      TransactionSynchronizationManager.clearSynchronization();
      SecurityContextHolder.clearContext();
    }

    assertFalse(
        command
            .getValue()
            .parsedJson()
            .getAsJsonObject()
            .get(SelfServiceApiConstants.isStaffParamName)
            .getAsBoolean());
  }

  @Test
  void createRegistrationRequest_rejectsMissingAuthenticationMode() {
    stubRegistrationRequest("Strong#Abc123", null);
    lenient().when(appUserReadPlatformService.isUsernameExist("jdoe")).thenReturn(true);

    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.createRegistrationRequest("{}"));
    assertEquals(
        List.of(SelfServiceApiConstants.authenticationModeParamName),
        ex.getErrors().stream().map(ApiParameterError::getParameterName).distinct().toList());
    verifyNoInteractions(appUserReadPlatformService, platformPasswordEncoder);
    verify(selfServiceRegistrationRepository, never()).saveAndFlush(any());
  }

  @Test
  void createRegistrationRequest_rejectsMissingMobileNumberForMobileMode() {
    stubRegistrationRequest("Strong#Abc123", "mobile");

    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.createRegistrationRequest("{}"));
    assertEquals(1, ex.getErrors().size());
    assertEquals(
        SelfServiceApiConstants.mobileNumberParamName, ex.getErrors().get(0).getParameterName());
    verifyNoInteractions(appUserReadPlatformService);
  }

  @Test
  void createRegistrationRequest_rejectsDuplicateUsernameForValidRequest() {
    stubRegistrationRequest("Strong#Abc123", "email");
    when(appUserReadPlatformService.isUsernameExist("jdoe")).thenReturn(true);

    SelfServiceEnrollmentConflictException ex =
        assertThrows(
            SelfServiceEnrollmentConflictException.class,
            () -> service.createRegistrationRequest("{}"));
    assertEquals("error.msg.user.duplicate.username", ex.getUserMessageGlobalisationCode());
    verifyNoInteractions(selfServiceRegistrationReadPlatformService);
  }

  private void stubRegistrationRequest(String password, String authenticationMode) {
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.accountNumberParamName), any()))
        .thenReturn("12345");
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.firstNameParamName), any()))
        .thenReturn("John");
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.middleNameParamName), any()))
        .thenReturn(null);
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.lastNameParamName), any()))
        .thenReturn("Doe");
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.usernameParamName), any()))
        .thenReturn("jdoe");
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.passwordParamName), any()))
        .thenReturn(password);
    when(fromApiJsonHelper.extractStringNamed(
            eq(SelfServiceApiConstants.authenticationModeParamName), any()))
        .thenReturn(authenticationMode);
    when(fromApiJsonHelper.extractStringNamed(eq(SelfServiceApiConstants.emailParamName), any()))
        .thenReturn("john@test.com");

    PasswordValidationPolicy policy = mock(PasswordValidationPolicy.class);
    when(policy.getRegex()).thenReturn(".*");
    when(passwordValidationPolicyRepository.findActivePasswordValidationPolicy())
        .thenReturn(policy);
  }

  private static void assertOnlyPasswordError(PlatformApiDataValidationException ex) {
    assertEquals(1, ex.getErrors().size());
    assertEquals(
        SelfServiceApiConstants.passwordParamName, ex.getErrors().get(0).getParameterName());
  }

  @Test
  void validateForDuplicateUsername_throwsConflictWithoutExposingSensitiveData() {
    when(appUserReadPlatformService.isUsernameExist("existingUser")).thenReturn(true);

    SelfServiceEnrollmentConflictException ex =
        assertThrows(
            SelfServiceEnrollmentConflictException.class,
            () -> service.validateForDuplicateUsername("existingUser"));

    assertEquals("error.msg.user.duplicate.username", ex.getUserMessageGlobalisationCode());
    assertEquals(SelfServiceApiConstants.usernameParamName, ex.getParameterName());
    assertNull(ex.getUserId());
    assertNull(ex.getPendingConfirmation());
    assertNull(ex.getOnboarding());
    verify(appSelfServiceUserRepository, never()).findAppSelfServiceUserByName(anyString());
  }
}
