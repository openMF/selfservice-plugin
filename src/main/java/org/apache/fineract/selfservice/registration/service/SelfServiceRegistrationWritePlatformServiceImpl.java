/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.registration.service;

import com.google.gson.*;
import com.google.gson.reflect.TypeToken;
import jakarta.persistence.PersistenceException;
import jakarta.servlet.http.HttpServletRequest;
import java.lang.reflect.Type;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.fineract.command.core.CommandDispatcher;
import org.apache.fineract.infrastructure.businessdate.domain.BusinessDateType;
import org.apache.fineract.infrastructure.core.api.JsonCommand;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
import org.apache.fineract.infrastructure.core.data.DataValidatorBuilder;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.exception.ErrorHandler;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.exception.PlatformDataIntegrityException;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.infrastructure.core.service.TransactionDateManagementService;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.infrastructure.security.domain.BasicPasswordEncodablePlatformUser;
import org.apache.fineract.infrastructure.security.service.PlatformPasswordEncoder;
import org.apache.fineract.onboarding.domain.OnboardingProgressData;
import org.apache.fineract.onboarding.service.SelfServiceOnboardingStepService;
import org.apache.fineract.portfolio.client.command.ClientIdentifierCreateCommand;
import org.apache.fineract.portfolio.client.data.ClientIdentifierCreateRequest;
import org.apache.fineract.portfolio.client.data.ClientIdentifierCreateResponse;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.portfolio.client.domain.ClientRepositoryWrapper;
import org.apache.fineract.portfolio.client.domain.LegalForm;
import org.apache.fineract.portfolio.client.exception.ClientNotFoundException;
import org.apache.fineract.portfolio.client.service.ClientWritePlatformService;
import org.apache.fineract.selfservice.api.data.TransactionDateRequest;
import org.apache.fineract.selfservice.notification.SelfServiceNotificationEvent;
import org.apache.fineract.selfservice.notification.util.BusinessDatesContext;
import org.apache.fineract.selfservice.registration.SelfServiceApiConstants;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRegistration;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRegistrationRepository;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRequestType;
import org.apache.fineract.selfservice.registration.exception.SelfServiceEnrollmentConflictException;
import org.apache.fineract.selfservice.registration.exception.SelfServiceRegistrationNotFoundException;
import org.apache.fineract.selfservice.registration.exception.SelfServiceUserInactivatedException;
import org.apache.fineract.selfservice.registration.exception.SelfServiceUserNotFoundException;
import org.apache.fineract.selfservice.security.service.SelfServiceDeviceFingerprintService;
import org.apache.fineract.selfservice.security.util.DeviceFingerprintUtil;
import org.apache.fineract.selfservice.security.util.DeviceFingerprintUtil.DeviceSignals;
import org.apache.fineract.selfservice.shareholder.domain.CompanyActivatedEvent;
import org.apache.fineract.selfservice.shareholder.domain.CompanyEnrolledEvent;
import org.apache.fineract.selfservice.shareholder.domain.OwnershipDeclaration;
import org.apache.fineract.selfservice.shareholder.service.OwnershipParser;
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
import org.apache.fineract.useradministration.exception.RoleNotFoundException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Slf4j
@RequiredArgsConstructor
public class SelfServiceRegistrationWritePlatformServiceImpl
    implements SelfServiceRegistrationWritePlatformService {

  private final SelfServiceRegistrationRepository selfServiceRegistrationRepository;
  private final FromJsonHelper fromApiJsonHelper;
  private final SelfServiceRegistrationReadPlatformService
      selfServiceRegistrationReadPlatformService;
  private final ClientRepositoryWrapper clientRepository;
  private final PasswordValidationPolicyRepository passwordValidationPolicy;
  private final SelfServiceUserDomainService userDomainService;
  private final AppSelfServiceUserReadPlatformService appUserReadPlatformService;
  private final RoleRepository roleRepository;
  private final AppSelfServiceUserClientMappingRepository appUserClientMappingRepository;
  private final JdbcTemplate jdbcTemplate;
  private final AppUserRepository appUserRepository;
  private final ClientWritePlatformService clientWritePlatformService;
  private final Environment env;
  private final PlatformPasswordEncoder platformPasswordEncoder;
  private final AppSelfServiceUserRepository appSelfServiceUserRepository;
  private final SelfServiceAuthorizationTokenService selfServiceAuthorizationTokenService;
  private final ApplicationEventPublisher applicationEventPublisher;

  /** Centralized multi-tenant date/time helpers (LocalDate / LocalDateTime / format). */
  private final TransactionDateUtil transactionDateUtil;

  /**
   * Higher-level date processing for API payloads (validates + formats via TransactionDateUtil).
   * Ensures any client-supplied transaction/submitted dates are normalized tenant-safely before
   * being overridden by policy where required.
   */
  private final TransactionDateManagementService transactionDateManagementService;

  private final CommandDispatcher commandDispatcher;

  private final SelfServiceDeviceFingerprintService deviceFingerprintService;

  private final SelfServiceOnboardingStepService onboardingStepService;

  /**
   * Numeric last-resort fallback only used when the tenant actually has an active code value with
   * this id under "Customer Identifier". Prefer {@link #resolveDefaultDocumentTypeId()}.
   */
  private static final long FALLBACK_DOCUMENT_TYPE_ID = 1L;

  /** Standard Fineract code name for client identity document types. */
  private static final String CUSTOMER_IDENTIFIER_CODE_NAME = "Customer Identifier";

  /** Steps completed by a full self-enroll payload (doc type, id, personal, password). */
  private static final String ONBOARDING_UP_TO_PASSWORD = "PASSWORD_SETUP";

  /** Steps completed after enrollment token confirmation. */
  private static final String ONBOARDING_UP_TO_CONFIRMATION = "CONFIRMATION_CODE";

  /** Fineract legal form id for Person. */
  private static final int LEGAL_FORM_PERSON = 1;

  /** Fineract legal form id for Entity (non-person). */
  private static final int LEGAL_FORM_ENTITY = 2;

  /** Unique constraint that allows only one self-service user per client. */
  private static final String CLIENT_MAPPING_UNIQUE_CONSTRAINT = "unique_self_client";

  @Override
  public SelfServiceRegistration createRegistrationRequest(String apiRequestBodyAsJson) {
    Gson gson = new Gson();
    final Type typeOfMap = new TypeToken<Map<String, Object>>() {}.getType();
    final List<ApiParameterError> dataValidationErrors = new ArrayList<>();
    final DataValidatorBuilder baseDataValidator =
        new DataValidatorBuilder(dataValidationErrors).resource("user");
    this.fromApiJsonHelper.checkForUnsupportedParameters(
        typeOfMap,
        apiRequestBodyAsJson,
        SelfServiceApiConstants.REGISTRATION_REQUEST_DATA_PARAMETERS);
    JsonElement element = gson.fromJson(apiRequestBodyAsJson.toString(), JsonElement.class);

    String accountNumber =
        this.fromApiJsonHelper.extractStringNamed(
            SelfServiceApiConstants.accountNumberParamName, element);
    baseDataValidator
        .reset()
        .parameter(SelfServiceApiConstants.accountNumberParamName)
        .value(accountNumber)
        .notNull()
        .notBlank()
        .notExceedingLengthOf(100);

    String firstName =
        this.fromApiJsonHelper.extractStringNamed(
            SelfServiceApiConstants.firstNameParamName, element);
    baseDataValidator
        .reset()
        .parameter(SelfServiceApiConstants.firstNameParamName)
        .value(firstName)
        .notBlank()
        .notExceedingLengthOf(100);

    String middleName =
        this.fromApiJsonHelper.extractStringNamed(
            SelfServiceApiConstants.middleNameParamName, element);
    baseDataValidator
        .reset()
        .parameter(SelfServiceApiConstants.middleNameParamName)
        .value(middleName)
        .ignoreIfNull()
        .notExceedingLengthOf(100);

    String lastName =
        this.fromApiJsonHelper.extractStringNamed(
            SelfServiceApiConstants.lastNameParamName, element);
    baseDataValidator
        .reset()
        .parameter(SelfServiceApiConstants.lastNameParamName)
        .value(lastName)
        .notBlank()
        .notExceedingLengthOf(100);

    String username =
        this.fromApiJsonHelper.extractStringNamed(
            SelfServiceApiConstants.usernameParamName, element);
    baseDataValidator
        .reset()
        .parameter(SelfServiceApiConstants.usernameParamName)
        .value(username)
        .notBlank()
        .notExceedingLengthOf(100);

    String password =
        this.fromApiJsonHelper.extractStringNamed(
            SelfServiceApiConstants.passwordParamName, element);
    final PasswordValidationPolicy validationPolicy =
        this.passwordValidationPolicy.findActivePasswordValidationPolicy();
    baseDataValidator
        .reset()
        .parameter(SelfServiceApiConstants.passwordParamName)
        .value(password)
        // matchesRegularExpression() skips null, so without this a missing password ends in a 500
        .notBlank()
        .matchesRegularExpression(validationPolicy.getRegex(), validationPolicy.getDescription())
        .notExceedingLengthOf(100);

    String authenticationMode =
        this.fromApiJsonHelper.extractStringNamed(
            SelfServiceApiConstants.authenticationModeParamName, element);
    baseDataValidator
        .reset()
        .parameter(SelfServiceApiConstants.authenticationModeParamName)
        .value(authenticationMode)
        .notBlank()
        .isOneOfTheseStringValues(
            SelfServiceApiConstants.emailModeParamName,
            SelfServiceApiConstants.mobileModeParamName);

    String email =
        this.fromApiJsonHelper.extractStringNamed(SelfServiceApiConstants.emailParamName, element);
    baseDataValidator
        .reset()
        .parameter(SelfServiceApiConstants.emailParamName)
        .value(email)
        .notNull()
        .notBlank()
        .notExceedingLengthOf(100);

    boolean isEmailAuthenticationMode =
        SelfServiceApiConstants.emailModeParamName.equalsIgnoreCase(authenticationMode);

    String mobileNumber = null;
    if (SelfServiceApiConstants.mobileModeParamName.equalsIgnoreCase(authenticationMode)) {
      mobileNumber =
          this.fromApiJsonHelper.extractStringNamed(
              SelfServiceApiConstants.mobileNumberParamName, element);
      baseDataValidator
          .reset()
          .parameter(SelfServiceApiConstants.mobileNumberParamName)
          .value(mobileNumber)
          .notNull()
          .ignoreIfNull()
          .validatePhoneNumber();
    }
    // Report bad input as a 400 before the duplicate-username check can turn it into a 409
    if (!dataValidationErrors.isEmpty()) {
      throw new PlatformApiDataValidationException(dataValidationErrors);
    }
    validateForDuplicateUsername(username);

    validateClientExists(
        accountNumber, firstName, middleName, lastName, mobileNumber, isEmailAuthenticationMode);

    // Only checked once the caller has matched the client, so an account number alone doesn't
    // reveal whether the client has a self-service user.
    Client client = this.clientRepository.getClientByAccountNumber(accountNumber);
    if (this.appUserClientMappingRepository.existsByClientId(client.getId())) {
      throw buildClientAlreadyRegisteredConflict();
    }

    String authenticationToken = selfServiceAuthorizationTokenService.generateToken();
    // Tenant-aware clock — never system LocalDateTime.now()
    LocalDateTime createdAt = transactionDateUtil.getCurrentTenantLocalDateTime();

    SelfServiceRegistration selfServiceRegistration =
        SelfServiceRegistration.instance(
            client,
            accountNumber,
            firstName,
            middleName,
            lastName,
            mobileNumber,
            email,
            authenticationToken,
            authenticationToken,
            username,
            encodePassword(password),
            SelfServiceRequestType.REGISTRATION,
            selfServiceAuthorizationTokenService.calculateExpiry(createdAt));

    this.selfServiceRegistrationRepository.saveAndFlush(selfServiceRegistration);

    publishEnrollmentTokenEvent(selfServiceRegistration, isEmailAuthenticationMode);

    return selfServiceRegistration;
  }

  public void validateForDuplicateUsername(String username) {
    if (!this.appUserReadPlatformService.isUsernameExist(username)) {
      return;
    }
    throw buildDuplicateUsernameConflict(username);
  }

  /**
   * Always throws. Returns duplicate username conflict without exposing existing user's ID,
   * confirmation state, or onboarding details to anonymous callers.
   */
  private SelfServiceEnrollmentConflictException buildDuplicateUsernameConflict(String username) {
    return new SelfServiceEnrollmentConflictException(
        "error.msg.user.duplicate.username",
        "Username already exists",
        SelfServiceApiConstants.usernameParamName);
  }

  /**
   * A client can have only one self-service user. The caller isn't logged in, so the message names
   * neither the client nor its existing user.
   */
  private SelfServiceEnrollmentConflictException buildClientAlreadyRegisteredConflict() {
    return new SelfServiceEnrollmentConflictException(
        "error.msg.self.service.client.already.linked",
        "This client already has a self-service user.",
        SelfServiceApiConstants.accountNumberParamName);
  }

  private void validateClientExists(
      String accountNumber,
      String firstName,
      String middleName,
      String lastName,
      String mobileNumber,
      boolean isEmailAuthenticationMode) {
    boolean isClientExist =
        this.selfServiceRegistrationReadPlatformService.isClientExist(
            accountNumber,
            firstName,
            middleName,
            lastName,
            mobileNumber,
            isEmailAuthenticationMode);
    if (!isClientExist) {
      throw new ClientNotFoundException();
    }
  }

  @Transactional(rollbackFor = Exception.class)
  @Override
  public AppSelfServiceUser createSelfServiceUser(
      String apiRequestBodyAsJson, HttpServletRequest httpRequest) {
    JsonCommand command = null;
    String username = null;
    try {
      Gson gson = new Gson();
      final Type typeOfMap = new TypeToken<Map<String, Object>>() {}.getType();
      final List<ApiParameterError> dataValidationErrors = new ArrayList<>();
      final DataValidatorBuilder baseDataValidator =
          new DataValidatorBuilder(dataValidationErrors).resource("user");
      this.fromApiJsonHelper.checkForUnsupportedParameters(
          typeOfMap,
          apiRequestBodyAsJson,
          SelfServiceApiConstants.CREATE_USER_REQUEST_DATA_PARAMETERS);
      JsonElement element = gson.fromJson(apiRequestBodyAsJson.toString(), JsonElement.class);

      SelfServiceRegistration selfServiceRegistration =
          resolveRegistrationRequest(element, baseDataValidator, dataValidationErrors);
      if (!dataValidationErrors.isEmpty()) {
        throw new PlatformApiDataValidationException(dataValidationErrors);
      }

      command = JsonCommand.fromJsonElement(selfServiceRegistration.getId(), element);
      username = selfServiceRegistration.getUsername();
      // Another request with the same username may have been confirmed after this one was made
      validateForDuplicateUsername(username);
      Client client = selfServiceRegistration.getClient();
      final boolean passwordNeverExpire = true;
      final boolean isSelfServiceUser = true;
      final Collection<SimpleGrantedAuthority> authorities = new ArrayList<>();
      authorities.add(
          new SimpleGrantedAuthority("DUMMY_ROLE_NOT_USED_OR_PERSISTED_TO_AVOID_EXCEPTION"));
      final Set<Role> allRoles = new HashSet<>();
      Role role = this.roleRepository.getRoleByName(SelfServiceApiConstants.SELF_SERVICE_USER_ROLE);
      if (role != null) {
        allRoles.add(role);
      } else {
        throw new RoleNotFoundException(SelfServiceApiConstants.SELF_SERVICE_USER_ROLE);
      }
      List<Client> clients = new ArrayList<>();
      User user =
          new User(
              selfServiceRegistration.getUsername(),
              selfServiceRegistration.getPassword(),
              true, // enabled, the registration token was already checked in this step
              true, // accountNonExpired
              true, // credentialsNonExpired
              true, // accountNonLocked
              authorities);

      // Safe names for person and entity (entity clients often have null firstname/lastname)
      String userFirstName =
          StringUtils.isNotBlank(client.getFirstname())
              ? client.getFirstname()
              : StringUtils.defaultIfBlank(client.getDisplayName(), username);
      String userLastName =
          StringUtils.isNotBlank(client.getLastname()) ? client.getLastname() : "";

      AppSelfServiceUser appUser =
          new AppSelfServiceUser(
              client.getOffice(),
              user,
              allRoles,
              selfServiceRegistration.getEmail(),
              userFirstName,
              userLastName,
              null,
              passwordNeverExpire,
              isSelfServiceUser,
              clients,
              null);
      appUser.updatePassword(selfServiceRegistration.getPassword());
      selfServiceRegistration.markConsumed();
      this.selfServiceRegistrationRepository.saveAndFlush(selfServiceRegistration);
      this.appSelfServiceUserRepository.saveAndFlush(appUser);
      this.appUserClientMappingRepository.saveClientUserMapping(appUser.getId(), client.getId());
      try {
        JsonObject body = JsonParser.parseString(apiRequestBodyAsJson).getAsJsonObject();
        DeviceSignals signals = DeviceFingerprintUtil.from(httpRequest, body);
        deviceFingerprintService.registerOrTouch(appUser.getId(), signals, true);
      } catch (Exception e) {
        log.warn(
            "Self-enrollment: could not persist device fingerprint for userId={}",
            appUser.getId(),
            e);
      }

      initOnboardingThroughConfirmation(appUser.getId());

      publishUserCreatedEvent(appUser, selfServiceRegistration);
      return appUser;

    } catch (final JpaSystemException | DataIntegrityViolationException dve) {
      handleDataIntegrityIssues(command, dve.getMostSpecificCause(), dve, username);
      return null;
    } catch (final PersistenceException | AuthenticationServiceException dve) {
      Throwable throwable = ExceptionUtils.getRootCause(dve);
      handleDataIntegrityIssues(command, throwable != null ? throwable : dve, dve, username);
      return null;
    }
  }

  @Transactional(rollbackFor = Exception.class)
  @Override
  public AppSelfServiceUser createSelfServiceUserOrEnroll(
      String apiRequestBodyAsJson, HttpServletRequest httpRequest) {
    return createSelfServiceUser(apiRequestBodyAsJson, httpRequest);
  }

  private void handleDataIntegrityIssues(
      final JsonCommand command, final Throwable realCause, final Exception dve, String username) {
    // Broaden the check to catch any DB constraint violation related to "username"
    if (realCause != null && realCause.getMessage() != null) {
      String normalizedMessage = realCause.getMessage().toLowerCase();
      if (normalizedMessage.contains("username") || normalizedMessage.contains("username_org")) {
        throw buildDuplicateUsernameConflict(username);
      }
      // A registration created before the client got its user, or two registrations for the same
      // client at once, pass the check in createRegistrationRequest and only fail here.
      if (normalizedMessage.contains(CLIENT_MAPPING_UNIQUE_CONSTRAINT)) {
        throw buildClientAlreadyRegisteredConflict();
      }
    }
    throw ErrorHandler.getMappable(
        dve,
        "error.msg.unknown.data.integrity.issue",
        "Unknown data integrity issue with resource.");
  }

  @Transactional(rollbackFor = Exception.class)
  @Override
  public SelfServiceRegistration selfEnroll(
      String apiRequestBodyAsJson, HttpServletRequest httpRequest) {
    // The request body is not logged: it holds the password and the person's details
    Gson gson = new Gson();
    final Type typeOfMap = new TypeToken<Map<String, Object>>() {}.getType();
    final List<ApiParameterError> dataValidationErrors = new ArrayList<>();
    final DataValidatorBuilder baseDataValidator =
        new DataValidatorBuilder(dataValidationErrors).resource("user");
    this.fromApiJsonHelper.checkForUnsupportedParameters(
        typeOfMap, apiRequestBodyAsJson, SelfServiceApiConstants.SELF_ENROLLMENT_DATA_PARAMETERS);
    JsonElement element = gson.fromJson(apiRequestBodyAsJson.toString(), JsonElement.class);

    String username =
        this.fromApiJsonHelper.extractStringNamed(
            SelfServiceApiConstants.usernameParamName, element);
    baseDataValidator
        .reset()
        .parameter(SelfServiceApiConstants.usernameParamName)
        .value(username)
        .notBlank()
        .notExceedingLengthOf(100);

    String password =
        this.fromApiJsonHelper.extractStringNamed(
            SelfServiceApiConstants.passwordParamName, element);
    final PasswordValidationPolicy validationPolicy =
        this.passwordValidationPolicy.findActivePasswordValidationPolicy();
    baseDataValidator
        .reset()
        .parameter(SelfServiceApiConstants.passwordParamName)
        .value(password)
        // matchesRegularExpression() skips null, so without this a missing password ends in a 500
        .notBlank()
        .matchesRegularExpression(validationPolicy.getRegex(), validationPolicy.getDescription())
        .notExceedingLengthOf(100);

    String authenticationMode =
        this.fromApiJsonHelper.extractStringNamed(
            SelfServiceApiConstants.authenticationModeParamName, element);
    baseDataValidator
        .reset()
        .parameter(SelfServiceApiConstants.authenticationModeParamName)
        .value(authenticationMode)
        .notBlank()
        .isOneOfTheseStringValues(
            SelfServiceApiConstants.emailModeParamName,
            SelfServiceApiConstants.mobileModeParamName,
            SelfServiceApiConstants.anyModeParamName);

    String email =
        this.fromApiJsonHelper.extractStringNamed(SelfServiceApiConstants.emailParamName, element);
    baseDataValidator
        .reset()
        .parameter(SelfServiceApiConstants.emailParamName)
        .value(email)
        .notExceedingLengthOf(100);

    boolean isEmailAuthenticationMode =
        authenticationMode != null
            && authenticationMode.equalsIgnoreCase(SelfServiceApiConstants.emailModeParamName);
    if (isEmailAuthenticationMode) {
      baseDataValidator
          .reset()
          .parameter(SelfServiceApiConstants.emailParamName)
          .value(email)
          .notBlank();
    }

    String mobileNumber =
        this.fromApiJsonHelper.extractStringNamed(
            SelfServiceApiConstants.mobileNumberParamName, element);
    if (!isEmailAuthenticationMode) {
      baseDataValidator
          .reset()
          .parameter(SelfServiceApiConstants.mobileNumberParamName)
          .value(mobileNumber)
          .notBlank()
          .validatePhoneNumber();
    } else if (mobileNumber != null) {
      baseDataValidator
          .reset()
          .parameter(SelfServiceApiConstants.mobileNumberParamName)
          .value(mobileNumber)
          .validatePhoneNumber();
    }

    if (!dataValidationErrors.isEmpty()) {
      throw new PlatformApiDataValidationException(dataValidationErrors);
    }

    JsonObject originalJson = JsonParser.parseString(apiRequestBodyAsJson).getAsJsonObject();
    // a bad legalFormId must be a 400 even when the username already exists (409)
    if (originalJson.has(SelfServiceApiConstants.legalFormIdParamName)) {
      legalFormIdFrom(originalJson.get(SelfServiceApiConstants.legalFormIdParamName));
    }
    if (originalJson.has(SelfServiceApiConstants.officeIdParamName)
        && !originalJson.get(SelfServiceApiConstants.officeIdParamName).isJsonNull()) {
      officeIdFrom(originalJson.get(SelfServiceApiConstants.officeIdParamName));
    }

    // Checked before anything is created
    final Optional<OwnershipDeclaration> ownership =
        OwnershipParser.isSent(originalJson)
            ? OwnershipParser.parse(
                originalJson, enrollmentLegalForm(originalJson) == LEGAL_FORM_ENTITY)
            : Optional.empty();

    validateForDuplicateUsernameForEnrollment(username);

    // CRITICAL: normalize + force tenant dates (override any client-submitted submittedOnDate /
    // activationDate). Supports both Person (legalFormId=1) and Entity (legalFormId=2).
    JsonObject sanitizedJson = normalizeSelfEnrollmentClientPayload(originalJson);
    JsonElement parsedSanitizedElement = sanitizedJson;

    String auditUsername = env.getProperty("fineract.selfservice.enrollment.audit-user", "mifos");
    final Authentication previousAuth = SecurityContextHolder.getContext().getAuthentication();
    AppUser auditUser = resolveEnrollmentAuditUser(auditUsername);
    Authentication auth =
        new UsernamePasswordAuthenticationToken(auditUser, null, auditUser.getAuthorities());
    SecurityContextHolder.getContext().setAuthentication(auth);

    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCompletion(int status) {
            if (previousAuth != null) {
              SecurityContextHolder.getContext().setAuthentication(previousAuth);
            } else {
              SecurityContextHolder.clearContext();
            }
          }
        });

    try {
      JsonCommand command =
          JsonCommand.fromJsonElement(null, parsedSanitizedElement, this.fromApiJsonHelper);
      CommandProcessingResult result = clientWritePlatformService.createClient(command);
      Long newClientId = result.getResourceId();
      createClientIdentifierFromEnrollment(newClientId, originalJson);

      Client client = clientRepository.findOneWithNotFoundDetection(newClientId);
      Role ssRole = roleRepository.getRoleByName(SelfServiceApiConstants.SELF_SERVICE_USER_ROLE);
      if (ssRole == null) {
        throw new RoleNotFoundException(SelfServiceApiConstants.SELF_SERVICE_USER_ROLE);
      }
      Collection<SimpleGrantedAuthority> authorities = new ArrayList<>();
      authorities.add(
          new SimpleGrantedAuthority("DUMMY_ROLE_NOT_USED_OR_PERSISTED_TO_AVOID_EXCEPTION"));

      User springConfigUser = new User(username, password, false, true, true, true, authorities);

      // Safe names: entity clients (legalFormId=2) typically have null firstname/lastname
      String userFirstName =
          StringUtils.isNotBlank(client.getFirstname())
              ? client.getFirstname()
              : StringUtils.defaultIfBlank(client.getDisplayName(), username);
      String userLastName =
          StringUtils.isNotBlank(client.getLastname()) ? client.getLastname() : "";

      AppSelfServiceUser appUser =
          new AppSelfServiceUser(
              client.getOffice(),
              springConfigUser,
              Collections.singleton(ssRole),
              email,
              userFirstName,
              userLastName,
              null,
              true,
              true,
              Collections.emptyList(),
              null);

      userDomainService.create(appUser, false);
      appUserClientMappingRepository.saveClientUserMapping(appUser.getId(), client.getId());
      try {
        JsonObject body = JsonParser.parseString(apiRequestBodyAsJson).getAsJsonObject();
        DeviceSignals signals = DeviceFingerprintUtil.from(httpRequest, body);
        deviceFingerprintService.registerOrTouch(appUser.getId(), signals, true);
      } catch (Exception e) {
        log.warn(
            "Self-enrollment: could not persist device fingerprint for userId={}",
            appUser.getId(),
            e);
      }

      initOnboardingThroughPassword(appUser.getId());

      String authenticationToken = selfServiceAuthorizationTokenService.generateToken();
      LocalDateTime createdAt = transactionDateUtil.getCurrentTenantLocalDateTime();

      // Prefer person names; fall back to displayName for entities
      String regFirstName =
          StringUtils.isNotBlank(client.getFirstname())
              ? client.getFirstname()
              : StringUtils.defaultIfBlank(client.getDisplayName(), username);
      String regMiddleName = client.getMiddlename();
      String regLastName = StringUtils.isNotBlank(client.getLastname()) ? client.getLastname() : "";

      SelfServiceRegistration registration =
          SelfServiceRegistration.instance(
              client,
              client.getAccountNumber(),
              regFirstName,
              regMiddleName,
              regLastName,
              mobileNumber,
              email,
              authenticationToken,
              authenticationToken,
              username,
              encodePassword(password),
              SelfServiceRequestType.ENROLLMENT,
              selfServiceAuthorizationTokenService.calculateExpiry(createdAt));

      this.selfServiceRegistrationRepository.saveAndFlush(registration);

      ownership.ifPresent(
          declared ->
              applicationEventPublisher.publishEvent(
                  new CompanyEnrolledEvent(newClientId, declared)));

      publishEnrollmentTokenEvent(registration, isEmailAuthenticationMode);

      log.info(
          "Self-enrollment created (pending confirmation): clientId={}, userId={}",
          newClientId,
          appUser.getId());
      return registration;

    } catch (PlatformDataIntegrityException pie) {
      throw translateEnrollmentConflict(pie, username);
    } catch (DataIntegrityViolationException dve) {
      throw translateEnrollmentFailure(dve, username);
    } catch (PersistenceException dve) {
      throw translateEnrollmentFailure(dve, username);
    }
  }

  /**
   * Confirms a pending self-enrollment (or a password-reset token for a not-yet-activated user).
   *
   * <p>Accepted token types:
   *
   * <ul>
   *   <li>{@link SelfServiceRequestType#ENROLLMENT}
   *   <li>{@link SelfServiceRequestType#REGISTRATION}
   *   <li>{@link SelfServiceRequestType#PASSWORD_RESET} — only if the user is still disabled
   * </ul>
   *
   * <p>A user inactivated by staff is never activated here, whatever the token type.
   *
   * <p>For PASSWORD_RESET the endpoint only activates the user; it does not change the password.
   * Use {@code /self/password/renew} to set a new password for an already-activated user.
   */
  @Transactional(rollbackFor = Exception.class)
  @Override
  public AppSelfServiceUser confirmEnrollment(String apiRequestBodyAsJson) {
    Gson gson = new Gson();
    final Type typeOfMap = new TypeToken<Map<String, Object>>() {}.getType();
    final List<ApiParameterError> dataValidationErrors = new ArrayList<>();
    final DataValidatorBuilder baseDataValidator =
        new DataValidatorBuilder(dataValidationErrors).resource("user");
    this.fromApiJsonHelper.checkForUnsupportedParameters(
        typeOfMap,
        apiRequestBodyAsJson,
        SelfServiceApiConstants.CREATE_USER_REQUEST_DATA_PARAMETERS);
    JsonElement element = gson.fromJson(apiRequestBodyAsJson, JsonElement.class);

    SelfServiceRegistration request =
        resolveEnrollmentRequest(element, baseDataValidator, dataValidationErrors);
    if (!dataValidationErrors.isEmpty()) {
      throw new PlatformApiDataValidationException(dataValidationErrors);
    }

    AppSelfServiceUser userByUsername =
        this.appSelfServiceUserRepository.findAppSelfServiceUserByName(request.getUsername());
    if (userByUsername == null) {
      throw new PlatformDataIntegrityException(
          "error.msg.user.notfound.username",
          "User with username " + request.getUsername() + " not found.",
          SelfServiceApiConstants.usernameParamName,
          request.getUsername());
    }

    // Locked so staff can't inactivate the user between this check and the activation below.
    AppSelfServiceUser appUser =
        this.appSelfServiceUserRepository
            .findByIdForUpdate(userByUsername.getId())
            .filter(user -> !user.isDeleted())
            .orElseThrow(() -> new SelfServiceUserNotFoundException(request.getUsername()));

    // Only staff can activate a user they inactivated. Checked before the token is consumed.
    if (appUser.isInactivatedByStaff()) {
      throw new SelfServiceUserInactivatedException();
    }

    // PASSWORD_RESET is only valid on this endpoint when the user has not been activated yet
    if (request.getRequestType() == SelfServiceRequestType.PASSWORD_RESET) {
      if (appUser.isEnabled()) {
        final List<ApiParameterError> errors = new ArrayList<>();
        errors.add(
            ApiParameterError.parameterError(
                "error.msg.password.reset.confirm.user.already.activated",
                "Password-reset token cannot be used on confirm-enrollment because the user is"
                    + " already activated. Use /self/password/renew instead.",
                SelfServiceApiConstants.externalAuthenticationTokenParamName));
        throw new PlatformApiDataValidationException(errors);
      }
      log.info(
          "Confirm-enrollment accepting PASSWORD_RESET token for not-yet-activated user '{}'",
          appUser.getUsername());
    }

    try {
      request.markConsumed();
      this.selfServiceRegistrationRepository.saveAndFlush(request);
    } catch (OptimisticLockingFailureException e) {
      throw new PlatformDataIntegrityException(
          "error.msg.self.service.request.token.invalid",
          "The supplied self-service token is expired or already used.",
          SelfServiceApiConstants.externalAuthenticationTokenParamName);
    }

    appUser.enable();
    this.appSelfServiceUserRepository.saveAndFlush(appUser);

    FineractPlatformTenant capturedTenant = null;
    try {
      capturedTenant = ThreadLocalContextUtil.getTenant();
    } catch (IllegalStateException ignored) {
    }
    final FineractPlatformTenant tenantSnapshot = capturedTenant;
    final HashMap<BusinessDateType, LocalDate> businessDatesSnapshot;
    HashMap<BusinessDateType, LocalDate> tempDates = null;
    try {
      Map<BusinessDateType, LocalDate> dates = BusinessDatesContext.get();
      tempDates = dates != null ? new HashMap<>(dates) : null;
    } catch (IllegalArgumentException e) {
    }
    businessDatesSnapshot = tempDates;

    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            try {

              OnboardingProgressData onboardingData =
                  onboardingStepService.getOrInitProgress(appUser.getId());

              if (onboardingData != null && onboardingData.isOnboardingComplete()) {
                applicationEventPublisher.publishEvent(
                    new SelfServiceNotificationEvent(
                        SelfServiceRegistrationWritePlatformServiceImpl.this,
                        SelfServiceNotificationEvent.Type.USER_ACTIVATED,
                        appUser.getId(),
                        appUser.getFirstname(),
                        appUser.getLastname(),
                        appUser.getUsername(),
                        request.getEmail(),
                        request.getMobileNumber(),
                        isEmailMode(request),
                        null,
                        LocaleContextHolder.getLocale(),
                        tenantSnapshot,
                        businessDatesSnapshot));
              } else {
                log.info(
                    "USER_ACTIVATED notification skipped for userId={}: Onboarding is not complete",
                    appUser.getId());
              }
            } catch (Exception e) {
              log.warn(
                  "Failed to publish USER_ACTIVATED notification for userId={}",
                  appUser.getId(),
                  e);
            }
          }
        });

    // The shareholders of a company are invited once its representative is active
    final Client confirmedClient = request.getClient();
    if (confirmedClient != null
        && LegalForm.ENTITY.getValue().equals(confirmedClient.getLegalForm())) {
      applicationEventPublisher.publishEvent(new CompanyActivatedEvent(confirmedClient.getId()));
    }

    initOnboardingThroughConfirmation(appUser.getId());

    log.info(
        "Self-enrollment confirmed: userId={}, requestType={}",
        appUser.getId(),
        request.getRequestType());
    return appUser;
  }

  private void publishUserCreatedEvent(
      AppSelfServiceUser appUser, SelfServiceRegistration registration) {
    FineractPlatformTenant capturedTenant = null;
    try {
      capturedTenant = ThreadLocalContextUtil.getTenant();
    } catch (IllegalStateException ignored) {
    }
    final FineractPlatformTenant tenantSnapshot = capturedTenant;

    final HashMap<BusinessDateType, LocalDate> businessDatesSnapshot;
    HashMap<BusinessDateType, LocalDate> tempDates = null;
    try {
      Map<BusinessDateType, LocalDate> dates = BusinessDatesContext.get();
      tempDates = dates != null ? new HashMap<>(dates) : null;
    } catch (IllegalArgumentException e) {
    }
    businessDatesSnapshot = tempDates;

    Runnable publishTask =
        () -> {
          try {
            applicationEventPublisher.publishEvent(
                new SelfServiceNotificationEvent(
                    SelfServiceRegistrationWritePlatformServiceImpl.this,
                    SelfServiceNotificationEvent.Type.USER_CREATED,
                    appUser.getId(),
                    appUser.getFirstname(),
                    appUser.getLastname(),
                    appUser.getUsername(),
                    registration.getEmail(),
                    registration.getMobileNumber(),
                    isEmailMode(registration),
                    null,
                    LocaleContextHolder.getLocale(),
                    tenantSnapshot,
                    businessDatesSnapshot));
          } catch (Exception e) {
            log.warn(
                "Failed to publish USER_CREATED notification for userId={}", appUser.getId(), e);
          }
        };

    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              publishTask.run();
            }
          });
    } else {
      publishTask.run();
    }
  }

  private void publishEnrollmentTokenEvent(
      SelfServiceRegistration registration, boolean isEmailMode) {
    FineractPlatformTenant capturedTenant = null;
    try {
      capturedTenant = ThreadLocalContextUtil.getTenant();
    } catch (IllegalStateException ignored) {
    }
    final FineractPlatformTenant tenantSnapshot = capturedTenant;

    final HashMap<BusinessDateType, LocalDate> businessDatesSnapshot;
    HashMap<BusinessDateType, LocalDate> tempDates = null;
    try {
      Map<BusinessDateType, LocalDate> dates = BusinessDatesContext.get();
      tempDates = dates != null ? new HashMap<>(dates) : null;
    } catch (IllegalArgumentException e) {
    }
    businessDatesSnapshot = tempDates;

    Map<String, Object> contextData = new HashMap<>();
    contextData.put("requestId", String.valueOf(registration.getId()));
    contextData.put("authCode", registration.getAuthenticationToken());

    Runnable publishTask =
        () -> {
          try {
            applicationEventPublisher.publishEvent(
                new SelfServiceNotificationEvent(
                    SelfServiceRegistrationWritePlatformServiceImpl.this,
                    SelfServiceNotificationEvent.Type.ENROLLMENT_TOKEN,
                    registration.getId(),
                    registration.getFirstName(),
                    registration.getLastName(),
                    registration.getUsername(),
                    registration.getEmail(),
                    registration.getMobileNumber(),
                    isEmailMode,
                    null,
                    LocaleContextHolder.getLocale(),
                    tenantSnapshot,
                    businessDatesSnapshot,
                    contextData));
          } catch (Exception e) {
            log.warn(
                "Failed to publish ENROLLMENT_TOKEN notification for registrationId={}",
                registration.getId(),
                e);
          }
        };

    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              publishTask.run();
            }
          });
    } else {
      publishTask.run();
    }
  }

  /**
   * Resolves the audit/OTP row for confirm-enrollment.
   *
   * <p>Lookup order for {@code externalAuthenticationToken}:
   *
   * <ol>
   *   <li>{@link SelfServiceRequestType#ENROLLMENT}
   *   <li>{@link SelfServiceRequestType#REGISTRATION}
   *   <li>{@link SelfServiceRequestType#PASSWORD_RESET} (activation-only; enforced in {@link
   *       #confirmEnrollment})
   * </ol>
   */
  private SelfServiceRegistration resolveEnrollmentRequest(
      JsonElement element,
      DataValidatorBuilder baseDataValidator,
      List<ApiParameterError> dataValidationErrors) {
    String externalToken =
        this.fromApiJsonHelper.extractStringNamed(
            SelfServiceApiConstants.externalAuthenticationTokenParamName, element);
    if (externalToken != null) {
      baseDataValidator
          .reset()
          .parameter(SelfServiceApiConstants.externalAuthenticationTokenParamName)
          .value(externalToken)
          .notBlank()
          .notExceedingLengthOf(100);
      if (!dataValidationErrors.isEmpty()) {
        return null;
      }

      // 1) ENROLLMENT (self-enroll flow)
      SelfServiceRegistration request =
          this.selfServiceRegistrationRepository.getRequestByExternalAuthorizationToken(
              externalToken, SelfServiceRequestType.ENROLLMENT);

      // 2) REGISTRATION (legacy / create-registration-request flow)
      if (request == null) {
        request =
            this.selfServiceRegistrationRepository.getRequestByExternalAuthorizationToken(
                externalToken, SelfServiceRequestType.REGISTRATION);
      }

      // 3) PASSWORD_RESET — only for not-yet-activated users (checked in confirmEnrollment)
      if (request == null) {
        request =
            this.selfServiceRegistrationRepository.getRequestByExternalAuthorizationToken(
                externalToken, SelfServiceRequestType.PASSWORD_RESET);
      }

      validateRequestState(request, externalToken);
      return request;
    }

    // Legacy requestId + authenticationToken path (ENROLLMENT only)
    Long id =
        this.fromApiJsonHelper.extractLongNamed(
            SelfServiceApiConstants.requestIdParamName, element);
    baseDataValidator
        .reset()
        .parameter(SelfServiceApiConstants.requestIdParamName)
        .value(id)
        .notNull()
        .longGreaterThanZero();
    String authenticationToken =
        this.fromApiJsonHelper.extractStringNamed(
            SelfServiceApiConstants.authenticationTokenParamName, element);
    baseDataValidator
        .reset()
        .parameter(SelfServiceApiConstants.authenticationTokenParamName)
        .value(authenticationToken)
        .notBlank()
        .notNull()
        .notExceedingLengthOf(100);
    if (!dataValidationErrors.isEmpty()) {
      return null;
    }
    SelfServiceRegistration request =
        this.selfServiceRegistrationRepository.getRequestByIdAndAuthenticationToken(
            id, authenticationToken, SelfServiceRequestType.ENROLLMENT);
    validateRequestState(request, id, authenticationToken);
    return request;
  }

  private AppUser resolveEnrollmentAuditUser(String auditUsername) {
    try {
      Long auditUserId =
          jdbcTemplate.queryForObject(
              "SELECT id FROM m_appuser WHERE username = ?", Long.class, auditUsername);
      if (auditUserId == null)
        throw new IllegalStateException(
            "Self-enrollment audit user '"
                + auditUsername
                + "' is configured but no matching m_appuser id was returned.");
      return appUserRepository
          .findById(auditUserId)
          .orElseThrow(
              () ->
                  new IllegalStateException(
                      "Self-enrollment audit user '"
                          + auditUsername
                          + "' was found in m_appuser lookup but could not be loaded from the"
                          + " repository."));
    } catch (EmptyResultDataAccessException e) {
      throw new IllegalStateException(
          "Configured self-enrollment audit user '"
              + auditUsername
              + "' does not exist. Set fineract.selfservice.enrollment.audit-user to a valid"
              + " username.",
          e);
    }
  }

  /** Person or company, with the default of the installation when it is not sent. */
  private int enrollmentLegalForm(final JsonObject originalJson) {
    return originalJson.has(SelfServiceApiConstants.legalFormIdParamName)
        ? legalFormIdFrom(originalJson.get(SelfServiceApiConstants.legalFormIdParamName))
        : Integer.parseInt(
            env.getProperty("fineract.selfservice.enrollment.default-legal-form-id", "1"));
  }

  private void validateForDuplicateUsernameForEnrollment(String username) {
    boolean isDuplicateUserName = this.appUserReadPlatformService.isUsernameExist(username);
    if (isDuplicateUserName) throw buildDuplicateUsernameConflict(username);
  }

  private SelfServiceEnrollmentConflictException enrollmentConflict(
      String code, String message, String parameterName) {
    return new SelfServiceEnrollmentConflictException(code, message, parameterName);
  }

  /**
   * Resolves an existing Fineract client id by externalId (person or entity). Used when entity
   * self-enrollment hits a duplicate externalId so the API can return clientId for the legal
   * representative and let the caller continue registration.
   */
  private Long resolveClientIdByExternalId(String externalId) {
    if (StringUtils.isBlank(externalId)) {
      return null;
    }
    try {
      return jdbcTemplate.queryForObject(
          "SELECT id FROM m_client WHERE external_id = ? LIMIT 1", Long.class, externalId.trim());
    } catch (EmptyResultDataAccessException e) {
      return null;
    } catch (Exception e) {
      log.warn(
          "Self-enrollment: could not resolve client by externalId (non-fatal): {}",
          e.getMessage());
      return null;
    }
  }

  /**
   * Builds a structured conflict for duplicate externalId, including the existing clientId when
   * found (typical case: legal representative already registered as a person).
   */
  private SelfServiceEnrollmentConflictException buildDuplicateExternalIdConflict(
      String externalId) {
    Long clientId = resolveClientIdByExternalId(externalId);
    log.info(
        "Self-enrollment: duplicate externalId → existing clientId={} (legal representative /"
            + " prior client)",
        clientId);
    return SelfServiceEnrollmentConflictException.duplicateExternalId(externalId, clientId);
  }

  private RuntimeException translateEnrollmentConflict(
      PlatformDataIntegrityException exception, String username) {
    String code = exception.getGlobalisationMessageCode();
    if ("error.msg.client.duplicate.mobileNo".equals(code)) {
      return enrollmentConflict(code, exception.getDefaultUserMessage(), "mobileNo");
    }
    if ("error.msg.client.duplicate.email".equals(code)) {
      return enrollmentConflict(code, exception.getDefaultUserMessage(), "email");
    }
    if ("error.msg.client.duplicate.externalId".equals(code)
        || "error.msg.client.duplicate.externalid".equalsIgnoreCase(code)) {
      String externalId = extractExternalIdFromIntegrityException(exception);
      if (StringUtils.isBlank(externalId)) {
        externalId = extractQuotedValue(exception.getDefaultUserMessage());
      }
      return buildDuplicateExternalIdConflict(externalId);
    }
    if ("error.msg.user.duplicate.username".equals(code)) {
      return buildDuplicateUsernameConflict(username);
    }
    return exception;
  }

  private RuntimeException translateEnrollmentFailure(Exception exception, String username) {
    Throwable rootCause = ExceptionUtils.getRootCause(exception);
    Throwable mostSpecificCause = rootCause != null ? rootCause : exception;
    String message = mostSpecificCause.getMessage();
    if (message == null) {
      return ErrorHandler.getMappable(
          exception, "error.msg.unknown.data.integrity.issue", "Unknown data integrity issue");
    }
    String normalized = message.toLowerCase();
    if (normalized.contains("username") || normalized.contains("username_org")) {
      return buildDuplicateUsernameConflict(username);
    }
    if (normalized.contains("mobile_no") || normalized.contains("mobileno")) {
      return enrollmentConflict(
          "error.msg.client.duplicate.mobileNo", "Mobile number already exists", "mobileNo");
    }
    if (normalized.contains("email")
        && !normalized.contains("external_id")
        && !normalized.contains("externalid")) {
      return enrollmentConflict(
          "error.msg.client.duplicate.email", "Email already exists", "email");
    }
    // Duplicate external_id — legal representative or prior client already exists
    if (normalized.contains("external_id")
        || normalized.contains("externalid")
        || normalized.contains("external id")) {
      String externalId = extractQuotedValue(message);
      return buildDuplicateExternalIdConflict(externalId);
    }
    return ErrorHandler.getMappable(
        exception, "error.msg.unknown.data.integrity.issue", "Unknown data integrity issue");
  }

  /**
   * Best-effort extraction of externalId from {@link PlatformDataIntegrityException}.
   *
   * <p>This Fineract build does not expose {@code getArgs()} on the exception type, so we parse the
   * default user message (e.g. {@code Client with externalId `111050918` already exists}).
   */
  private String extractExternalIdFromIntegrityException(PlatformDataIntegrityException exception) {
    if (exception == null) {
      return null;
    }
    String fromMessage = extractQuotedValue(exception.getDefaultUserMessage());
    if (StringUtils.isNotBlank(fromMessage)) {
      return fromMessage;
    }
    // Some wrappers put the detail only in getMessage()
    return extractQuotedValue(exception.getMessage());
  }

  /** Pulls the first backtick- or single-quoted token from a message, e.g. `111050918`. */
  private String extractQuotedValue(String message) {
    if (StringUtils.isBlank(message)) {
      return null;
    }
    // Prefer backticks as used by Fineract: Client with externalId `111050918` already exists
    int start = message.indexOf('`');
    if (start >= 0) {
      int end = message.indexOf('`', start + 1);
      if (end > start) {
        return message.substring(start + 1, end).trim();
      }
    }
    start = message.indexOf('\'');
    if (start >= 0) {
      int end = message.indexOf('\'', start + 1);
      if (end > start) {
        return message.substring(start + 1, end).trim();
      }
    }
    return null;
  }

  /** Reads legalFormId from the request; anything but 1 (person) or 2 (entity) is a 400. */
  private static int legalFormIdFrom(JsonElement value) {
    try {
      if (value.isJsonPrimitive()) {
        // intValueExact so 2.5 or 4294967297 is refused instead of truncated to a valid id
        final int legalFormId = value.getAsBigDecimal().intValueExact();
        if (legalFormId == LEGAL_FORM_PERSON || legalFormId == LEGAL_FORM_ENTITY) {
          return legalFormId;
        }
      }
    } catch (NumberFormatException | ArithmeticException e) {
      // falls through to the validation error
    }
    throw new PlatformApiDataValidationException(
        List.of(
            ApiParameterError.parameterErrorWithValue(
                "validation.msg.user.legalFormId.is.not.one.of.expected.enumerations",
                "The parameter `legalFormId` must be 1 (person) or 2 (entity).",
                SelfServiceApiConstants.legalFormIdParamName,
                value.toString())));
  }

  /** Reads officeId from the request; anything but a positive whole number is a 400. */
  private static long officeIdFrom(JsonElement value) {
    try {
      if (value.isJsonPrimitive()) {
        // longValueExact so 2.7 is refused instead of truncated to office 2
        final long officeId = value.getAsBigDecimal().longValueExact();
        if (officeId > 0) {
          return officeId;
        }
      }
    } catch (NumberFormatException | ArithmeticException e) {
      // falls through to the validation error
    }
    throw new PlatformApiDataValidationException(
        List.of(
            ApiParameterError.parameterErrorWithValue(
                "validation.msg.user.officeId.not.greater.than.zero",
                "The parameter `officeId` must be a whole number greater than 0.",
                SelfServiceApiConstants.officeIdParamName,
                value.toString())));
  }

  /**
   * Builds the Fineract client-create payload for self-enrollment.
   *
   * <p>Supports both:
   *
   * <ul>
   *   <li><b>Person</b> ({@code legalFormId = 1}): firstname / middlename / lastname
   *   <li><b>Entity</b> ({@code legalFormId = 2}): fullname + clientNonPersonDetails
   * </ul>
   *
   * <p><b>Date policy (centralized, multi-tenant):</b>
   *
   * <ul>
   *   <li>{@code submittedOnDate} and {@code activationDate} are <em>always</em> set from the
   *       tenant clock via {@link TransactionDateUtil} / {@link TransactionDateManagementService}.
   *       Any value submitted by the REST client for those fields is discarded.
   *   <li>Personal attributes such as {@code dateOfBirth} remain client-supplied (not overridden).
   * </ul>
   */
  private JsonObject normalizeSelfEnrollmentClientPayload(JsonObject originalJson) {
    JsonObject sanitizedJson = new JsonObject();

    int legalFormId = enrollmentLegalForm(originalJson);
    sanitizedJson.addProperty(SelfServiceApiConstants.legalFormIdParamName, legalFormId);

    final boolean isEntity = legalFormId == LEGAL_FORM_ENTITY;

    if (isEntity) {
      // Entity / non-person: Fineract ClientDataValidator requires non-blank "fullname"
      // and must NOT receive firstname/middlename/lastname (or it fails with
      // .no.name.details.passed when both styles are mixed / neither is present).
      String entityFullName =
          firstNonBlankString(
              originalJson,
              SelfServiceApiConstants.fullnameParamName,
              SelfServiceApiConstants.firstnameParamName,
              SelfServiceApiConstants.firstNameParamName,
              "displayName");
      if (StringUtils.isBlank(entityFullName)) {
        final List<ApiParameterError> nameErrors = new ArrayList<>();
        nameErrors.add(
            ApiParameterError.parameterError(
                "validation.msg.client.fullname.cannot.be.blank",
                "Entity self-enrollment requires non-blank fullname (company / sociedad name).",
                SelfServiceApiConstants.fullnameParamName));
        throw new PlatformApiDataValidationException(nameErrors);
      }
      sanitizedJson.addProperty(SelfServiceApiConstants.fullnameParamName, entityFullName.trim());
      copyIfPresent(
          originalJson,
          sanitizedJson,
          SelfServiceApiConstants.clientNonPersonDetailsParamName,
          SelfServiceApiConstants.clientNonPersonDetailsParamName);
      log.info(
          "Self-enrollment ENTITY payload: legalFormId=2, fullname='{}',"
              + " hasClientNonPersonDetails={}",
          entityFullName.trim(),
          originalJson.has(SelfServiceApiConstants.clientNonPersonDetailsParamName));
    } else {
      // Person: firstname required by Fineract; do not send fullname
      copyFirstPresent(
          originalJson,
          sanitizedJson,
          SelfServiceApiConstants.firstnameParamName,
          SelfServiceApiConstants.firstnameParamName,
          SelfServiceApiConstants.firstNameParamName);
      copyFirstPresent(
          originalJson,
          sanitizedJson,
          SelfServiceApiConstants.middlenameParamName,
          SelfServiceApiConstants.middlenameParamName,
          SelfServiceApiConstants.middleNameParamName);
      copyFirstPresent(
          originalJson,
          sanitizedJson,
          SelfServiceApiConstants.lastnameParamName,
          SelfServiceApiConstants.lastnameParamName,
          SelfServiceApiConstants.lastNameParamName);
      log.info(
          "Self-enrollment PERSON payload: legalFormId={}, firstname present={}, lastname"
              + " present={}",
          legalFormId,
          sanitizedJson.has(SelfServiceApiConstants.firstnameParamName),
          sanitizedJson.has(SelfServiceApiConstants.lastnameParamName));
    }

    copyIfPresent(
        originalJson, sanitizedJson, "mobileNo", SelfServiceApiConstants.mobileNumberParamName);
    copyIfPresent(
        originalJson, sanitizedJson, "emailAddress", SelfServiceApiConstants.emailParamName);
    copyIfPresent(
        originalJson,
        sanitizedJson,
        SelfServiceApiConstants.clientTypeIdParamName,
        SelfServiceApiConstants.clientTypeIdParamName);
    copyIfPresent(
        originalJson,
        sanitizedJson,
        SelfServiceApiConstants.clientClassificationIdParamName,
        SelfServiceApiConstants.clientClassificationIdParamName);
    // dateOfBirth is a personal attribute — do NOT override with tenant business date
    copyIfPresent(
        originalJson,
        sanitizedJson,
        SelfServiceApiConstants.dateOfBirthParamName,
        SelfServiceApiConstants.dateOfBirthParamName);
    copyIfPresent(
        originalJson,
        sanitizedJson,
        SelfServiceApiConstants.genderIdParamName,
        SelfServiceApiConstants.genderIdParamName);
    copyIfPresent(
        originalJson,
        sanitizedJson,
        SelfServiceApiConstants.addressParamName,
        SelfServiceApiConstants.addressParamName);
    copyIfPresent(
        originalJson,
        sanitizedJson,
        SelfServiceApiConstants.datatablesParamName,
        SelfServiceApiConstants.datatablesParamName);
    copyIfPresent(
        originalJson,
        sanitizedJson,
        SelfServiceApiConstants.familyMembersParamName,
        SelfServiceApiConstants.familyMembersParamName);
    copyFirstPresent(
        originalJson,
        sanitizedJson,
        SelfServiceApiConstants.externalIdParamName,
        SelfServiceApiConstants.externalIdParamName,
        SelfServiceApiConstants.externalIDParamName);

    // officeId: prefer request value, else configured default
    long officeId;
    if (originalJson.has(SelfServiceApiConstants.officeIdParamName)
        && !originalJson.get(SelfServiceApiConstants.officeIdParamName).isJsonNull()) {
      officeId = officeIdFrom(originalJson.get(SelfServiceApiConstants.officeIdParamName));
    } else {
      officeId =
          Long.parseLong(env.getProperty("fineract.selfservice.enrollment.default-office-id", "1"));
    }
    sanitizedJson.addProperty(SelfServiceApiConstants.officeIdParamName, officeId);

    // Self-service customers are never staff, so a value sent by the caller is ignored
    sanitizedJson.addProperty(SelfServiceApiConstants.isStaffParamName, false);

    String clientDateFormat =
        stringValueOrDefault(originalJson, SelfServiceApiConstants.dateFormatParamName, null);
    String clientSubmittedOnDate =
        stringValueOrDefault(originalJson, SelfServiceApiConstants.submittedOnDateParamName, null);

    if (StringUtils.isBlank(clientDateFormat)) {
      if (looksIsoDate(clientSubmittedOnDate)) {
        clientDateFormat = "yyyy-MM-dd";
      } else {
        clientDateFormat =
            env.getProperty("fineract.selfservice.enrollment.default-date-format", "yyyy-MM-dd");
      }
    }
    sanitizedJson.addProperty(SelfServiceApiConstants.dateFormatParamName, clientDateFormat);

    String locale =
        stringValueOrDefault(
            originalJson,
            SelfServiceApiConstants.localeParamName,
            env.getProperty("fineract.selfservice.enrollment.default-locale", "en"));
    sanitizedJson.addProperty(SelfServiceApiConstants.localeParamName, locale);

    boolean isActive =
        Boolean.parseBoolean(
            env.getProperty("fineract.selfservice.enrollment.default-active", "false"));
    if (originalJson.has(SelfServiceApiConstants.activeParamName)
        && !originalJson.get(SelfServiceApiConstants.activeParamName).isJsonNull()) {
      log.debug(
          "Self-enrollment: client sent active={}, policy defaultActive={}",
          originalJson.get(SelfServiceApiConstants.activeParamName),
          isActive);
    }
    sanitizedJson.addProperty(SelfServiceApiConstants.activeParamName, isActive);

    // --- Centralized date override (ignore any date submitted by the REST API) ---
    if (StringUtils.isNotBlank(clientSubmittedOnDate)) {
      log.info(
          "Self-enrollment: discarding client-submitted submittedOnDate='{}' in favour of tenant"
              + " date",
          clientSubmittedOnDate);
      TransactionDateRequest dateRequest =
          new TransactionDateRequest(clientSubmittedOnDate, clientDateFormat, locale);
      OffsetDateTime processed =
          transactionDateManagementService.processAndValidateTransactionDate(dateRequest);
      log.debug("Client date processed via TransactionDateManagementService → {}", processed);
    }

    final String tenantToday =
        transactionDateUtil.getCurrentDateForFineract(clientDateFormat, locale);

    sanitizedJson.addProperty(SelfServiceApiConstants.submittedOnDateParamName, tenantToday);
    if (isActive) {
      sanitizedJson.addProperty(SelfServiceApiConstants.activationDateParamName, tenantToday);
    }

    log.info(
        "Self-enrollment client payload dates forced to tenant date='{}' (format='{}', locale='{}',"
            + " legalFormId={}, isEntity={})",
        tenantToday,
        clientDateFormat,
        locale,
        legalFormId,
        isEntity);

    return sanitizedJson;
  }

  private void copyIfPresent(
      JsonObject source, JsonObject target, String targetKey, String sourceKey) {
    if (source.has(sourceKey)) target.add(targetKey, source.get(sourceKey));
  }

  private void copyFirstPresent(
      JsonObject source, JsonObject target, String targetKey, String... sourceKeys) {
    for (String sourceKey : sourceKeys) {
      if (source.has(sourceKey)) {
        target.add(targetKey, source.get(sourceKey));
        return;
      }
    }
  }

  /**
   * Returns the first non-blank string value among the given keys on {@code json}, or null if none
   * are present / blank. Used to resolve entity {@code fullname} from several aliases.
   */
  private String firstNonBlankString(JsonObject json, String... keys) {
    if (json == null || keys == null) {
      return null;
    }
    for (String key : keys) {
      if (!json.has(key) || json.get(key).isJsonNull()) {
        continue;
      }
      try {
        String value = json.get(key).getAsString();
        if (StringUtils.isNotBlank(value)) {
          return value.trim();
        }
      } catch (Exception e) {
        log.debug("firstNonBlankString: key={} not a string: {}", key, e.getMessage());
      }
    }
    return null;
  }

  private String stringValueOrDefault(JsonObject json, String key, String defaultValue) {
    if (json.has(key) && !json.get(key).isJsonNull()) return json.get(key).getAsString();
    return defaultValue;
  }

  private boolean looksIsoDate(String value) {
    return StringUtils.isNotBlank(value) && value.matches("\\d{4}-\\d{2}-\\d{2}");
  }

  private SelfServiceRegistration resolveRegistrationRequest(
      JsonElement element,
      DataValidatorBuilder baseDataValidator,
      List<ApiParameterError> dataValidationErrors) {
    String externalToken =
        this.fromApiJsonHelper.extractStringNamed(
            SelfServiceApiConstants.externalAuthenticationTokenParamName, element);
    if (externalToken != null) {
      baseDataValidator
          .reset()
          .parameter(SelfServiceApiConstants.externalAuthenticationTokenParamName)
          .value(externalToken)
          .notBlank()
          .notExceedingLengthOf(100);
      if (!dataValidationErrors.isEmpty()) return null;
      SelfServiceRegistration request =
          this.selfServiceRegistrationRepository.getRequestByExternalAuthorizationToken(
              externalToken, SelfServiceRequestType.REGISTRATION);
      validateRequestState(request, externalToken);
      return request;
    }
    Long id =
        this.fromApiJsonHelper.extractLongNamed(
            SelfServiceApiConstants.requestIdParamName, element);
    baseDataValidator
        .reset()
        .parameter(SelfServiceApiConstants.requestIdParamName)
        .value(id)
        .notNull()
        .longGreaterThanZero();
    String authenticationToken =
        this.fromApiJsonHelper.extractStringNamed(
            SelfServiceApiConstants.authenticationTokenParamName, element);
    baseDataValidator
        .reset()
        .parameter(SelfServiceApiConstants.authenticationTokenParamName)
        .value(authenticationToken)
        .notBlank()
        .notNull()
        .notExceedingLengthOf(100);
    if (!dataValidationErrors.isEmpty()) return null;
    SelfServiceRegistration request =
        this.selfServiceRegistrationRepository.getRequestByIdAndAuthenticationToken(
            id, authenticationToken, SelfServiceRequestType.REGISTRATION);
    validateRequestState(request, id, authenticationToken);
    return request;
  }

  private void validateRequestState(SelfServiceRegistration request, String externalToken) {
    if (request == null) throw new SelfServiceRegistrationNotFoundException(externalToken);
    if (request.isConsumed()
        || request.isExpired(transactionDateUtil.getCurrentTenantLocalDateTime()))
      throw new PlatformDataIntegrityException(
          "error.msg.self.service.request.token.invalid",
          "The supplied self-service token is expired or already used.",
          SelfServiceApiConstants.externalAuthenticationTokenParamName,
          externalToken);
  }

  private void validateRequestState(
      SelfServiceRegistration request, Long requestId, String authenticationToken) {
    if (request == null)
      throw new SelfServiceRegistrationNotFoundException(requestId, authenticationToken);
    if (request.isConsumed()
        || request.isExpired(transactionDateUtil.getCurrentTenantLocalDateTime()))
      throw new PlatformDataIntegrityException(
          "error.msg.self.service.request.token.invalid",
          "The supplied self-service token is expired or already used.",
          SelfServiceApiConstants.authenticationTokenParamName,
          authenticationToken);
  }

  private String encodePassword(String rawPassword) {
    return platformPasswordEncoder.encode(
        new BasicPasswordEncodablePlatformUser().setPassword(rawPassword));
  }

  private boolean isEmailMode(SelfServiceRegistration request) {
    boolean hasEmail = StringUtils.isNotBlank(request.getEmail());
    boolean hasMobile = StringUtils.isNotBlank(request.getMobileNumber());
    if (hasEmail && !hasMobile) return true;
    if (hasMobile && !hasEmail) return false;
    String pref =
        env.getProperty("fineract.selfservice.notification.login.delivery-preference", "email");
    return "email".equalsIgnoreCase(pref);
  }

  private void createClientIdentifierFromEnrollment(Long clientId, JsonObject originalJson) {
    if (clientId == null || originalJson == null) {
      return;
    }

    String documentKey = resolveDocumentKey(originalJson);
    if (StringUtils.isBlank(documentKey)) {
      log.debug(
          "Self-enrollment: skipping client identifier (clientId={}): no documentKey/externalID",
          clientId);
      return;
    }

    Long documentTypeId =
        extractLong(originalJson, SelfServiceApiConstants.documentTypeIdParamName);

    if (documentTypeId == null || !isValidDocumentTypeId(documentTypeId)) {
      Long resolved = resolveDefaultDocumentTypeId();
      if (resolved != null) {
        log.info(
            "Self-enrollment: documentTypeId missing/invalid, using resolved Customer Identifier"
                + " id={}",
            resolved);
        documentTypeId = resolved;
      } else {
        log.warn(
            "Self-enrollment: no active Customer Identifier code value found for tenant – "
                + "skipping client identifier for clientId={}",
            clientId);
        return;
      }
    }

    tryAddClientIdentifier(clientId, documentTypeId, documentKey);
  }

  private boolean tryAddClientIdentifier(Long clientId, Long documentTypeId, String documentKey) {
    if (!isValidDocumentTypeId(documentTypeId)) {
      log.warn(
          "Self-enrollment: documentTypeId={} is not a valid active code value – skipping",
          documentTypeId);
      return false;
    }

    try {
      ClientIdentifierCreateRequest request =
          ClientIdentifierCreateRequest.builder()
              .clientId(clientId)
              .documentTypeId(documentTypeId)
              .documentKey(documentKey)
              .status("Active")
              .description("")
              .build();

      ClientIdentifierCreateCommand command = new ClientIdentifierCreateCommand();
      command.setPayload(request);

      ClientIdentifierCreateResponse response =
          (ClientIdentifierCreateResponse) commandDispatcher.dispatch(command).get();

      log.info(
          "Self-enrollment: client identifier created clientId={}, documentTypeId={},"
              + " resourceId={}",
          clientId,
          documentTypeId,
          response != null ? response.getResourceId() : null);
      return true;
    } catch (Exception e) {
      log.error(
          "Self-enrollment: failed to create client identifier for clientId={}, documentTypeId={}",
          clientId,
          documentTypeId,
          e);
      return false;
    }
  }

  private Long resolveDefaultDocumentTypeId() {
    try {
      Long id =
          jdbcTemplate.queryForObject(
              """
              SELECT cv.id
              FROM m_code_value cv
              INNER JOIN m_code c ON c.id = cv.code_id
              WHERE c.code_name = ?
                AND cv.is_active = true
              ORDER BY cv.order_position ASC, cv.id ASC
              LIMIT 1
              """,
              Long.class,
              CUSTOMER_IDENTIFIER_CODE_NAME);
      return id;
    } catch (EmptyResultDataAccessException e) {
      if (isValidDocumentTypeId(FALLBACK_DOCUMENT_TYPE_ID)) {
        return FALLBACK_DOCUMENT_TYPE_ID;
      }
      return null;
    } catch (Exception e) {
      log.warn(
          "Self-enrollment: could not resolve Customer Identifier code value (non-fatal): {}",
          e.getMessage());
      return null;
    }
  }

  private boolean isValidDocumentTypeId(Long documentTypeId) {
    if (documentTypeId == null || documentTypeId <= 0) {
      return false;
    }
    try {
      Integer count =
          jdbcTemplate.queryForObject(
              """
              SELECT COUNT(1)
              FROM m_code_value cv
              INNER JOIN m_code c ON c.id = cv.code_id
              WHERE cv.id = ?
                AND c.code_name = ?
                AND cv.is_active = true
              """,
              Integer.class,
              documentTypeId,
              CUSTOMER_IDENTIFIER_CODE_NAME);
      return count != null && count > 0;
    } catch (Exception e) {
      log.warn(
          "Self-enrollment: documentTypeId validity check failed for id={}: {}",
          documentTypeId,
          e.getMessage());
      return false;
    }
  }

  private String resolveDocumentKey(JsonObject originalJson) {
    String explicitKey =
        stringValueOrDefault(originalJson, SelfServiceApiConstants.documentKeyParamName, null);
    if (StringUtils.isNotBlank(explicitKey)) {
      return explicitKey.trim();
    }
    String externalId =
        stringValueOrDefault(originalJson, SelfServiceApiConstants.externalIdParamName, null);
    if (StringUtils.isBlank(externalId)) {
      externalId =
          stringValueOrDefault(originalJson, SelfServiceApiConstants.externalIDParamName, null);
    }
    return StringUtils.isNotBlank(externalId) ? externalId.trim() : null;
  }

  private Long extractLong(JsonObject json, String key) {
    if (json == null || !json.has(key) || json.get(key).isJsonNull()) {
      return null;
    }
    try {
      if (json.get(key).isJsonPrimitive() && json.get(key).getAsJsonPrimitive().isNumber()) {
        return json.get(key).getAsLong();
      }
      String asString = json.get(key).getAsString();
      if (StringUtils.isBlank(asString)) {
        return null;
      }
      return Long.valueOf(asString.trim());
    } catch (Exception e) {
      log.warn("Could not parse long for key '{}': {}", key, e.getMessage());
      return null;
    }
  }

  private void initOnboardingThroughPassword(Long appUserId) {
    if (appUserId == null || onboardingStepService == null) {
      return;
    }
    try {
      onboardingStepService.initializeSteps(appUserId);
      onboardingStepService.completeStepsUpTo(appUserId, ONBOARDING_UP_TO_PASSWORD);
      log.info(
          "Onboarding: steps through {} marked for userId={}",
          ONBOARDING_UP_TO_PASSWORD,
          appUserId);
    } catch (Exception e) {
      log.warn(
          "Onboarding: failed to init/complete steps through {} for userId={} (non-fatal)",
          ONBOARDING_UP_TO_PASSWORD,
          appUserId,
          e);
    }
  }

  private void initOnboardingThroughConfirmation(Long appUserId) {
    if (appUserId == null || onboardingStepService == null) {
      return;
    }
    try {
      onboardingStepService.initializeSteps(appUserId);
      onboardingStepService.completeStepsUpTo(appUserId, ONBOARDING_UP_TO_CONFIRMATION);
      log.info(
          "Onboarding: steps through {} marked for userId={}",
          ONBOARDING_UP_TO_CONFIRMATION,
          appUserId);
    } catch (Exception e) {
      log.warn(
          "Onboarding: failed to complete steps through {} for userId={} (non-fatal)",
          ONBOARDING_UP_TO_CONFIRMATION,
          appUserId,
          e);
    }
  }
}
