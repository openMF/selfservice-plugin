/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.service;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResultBuilder;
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
import org.apache.fineract.selfservice.notification.util.NotificationDeliveryModeUtil;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRegistration;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRegistrationRepository;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRequestType;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
@Slf4j
public class SelfServiceSinpeEnrollmentWritePlatformServiceImpl
    implements SelfServiceSinpeEnrollmentWritePlatformService {

  private static final List<SelfServiceSinpeSubscriptionOperation.Status>
      ACTIVE_OR_PENDING_SUBSCRIPTION_STATUSES =
          List.of(
              SelfServiceSinpeSubscriptionOperation.Status.DISPATCHING,
              SelfServiceSinpeSubscriptionOperation.Status.PENDING_RECONCILIATION,
              SelfServiceSinpeSubscriptionOperation.Status.RECONCILING);

  private static final List<SelfServiceSinpeSubscriptionOperation.Status>
      RECONCILABLE_SUBSCRIPTION_STATUSES =
          List.of(
              SelfServiceSinpeSubscriptionOperation.Status.DISPATCHING,
              SelfServiceSinpeSubscriptionOperation.Status.PENDING_RECONCILIATION);

  private final PlatformSelfServiceSecurityContext context;
  private final SelfServiceRegistrationRepository registrationRepository;
  private final SelfServiceSinpeEnrollmentRepository sinpeRepository;
  private final SelfServiceSinpeSubscriptionOperationRepository subscriptionOperationRepository;
  private final AppSelfServiceUserRepository appSelfServiceUserRepository;
  private final ApplicationEventPublisher applicationEventPublisher;
  private final Environment env;
  private final SinpeExternalApiClient sinpeExternalApiClient;
  private final TransactionTemplate transactionTemplate;

  /**
   * Centralized multi-tenant date/time utility. Replaces {@code
   * DateUtils.getLocalDateTimeOfSystem()} so OTP expiry and validation use the tenant clock
   * (aligned with registration & transfer flows).
   */
  private final TransactionDateUtil transactionDateUtil;

  private final NotificationDeliveryModeUtil notificationDeliveryModeUtil;

  // ----------------------------------------------------------------------
  // Helpers – PERSON vs ENTITY aware name resolution
  // ----------------------------------------------------------------------

  /**
   * Resolves a non-blank value for the NOT-NULL {@code firstname} column.
   *
   * <p>Preference order:
   *
   * <ol>
   *   <li>Client.firstname (PERSON)
   *   <li>Client.fullname / Client.displayName (ENTITY)
   *   <li>AppSelfServiceUser.firstname
   *   <li>Stable sentinel "N/A"
   * </ol>
   */
  private static String resolveFirstName(Client client, AppSelfServiceUser user) {
    if (client != null) {
      if (StringUtils.isNotBlank(client.getFirstname())) {
        return client.getFirstname().trim();
      }
      // ENTITY path – fullname / displayName hold the organisation name
      if (StringUtils.isNotBlank(client.getFullname())) {
        return client.getFullname().trim();
      }
      if (StringUtils.isNotBlank(client.getDisplayName())) {
        return client.getDisplayName().trim();
      }
    }
    if (user != null && StringUtils.isNotBlank(user.getFirstname())) {
      return user.getFirstname().trim();
    }
    return "N/A";
  }

  /**
   * Resolves a non-blank value for the NOT-NULL {@code lastname} column.
   *
   * <p>For an ENTITY we deliberately put a short sentinel so the column is never null while still
   * making it obvious in audit reports that this is not a personal surname.
   */
  private static String resolveLastName(Client client, AppSelfServiceUser user) {
    if (client != null) {
      if (StringUtils.isNotBlank(client.getLastname())) {
        return client.getLastname().trim();
      }
      // ENTITY – no personal last name; keep a distinguishable non-null value
      if (isEntity(client)) {
        return "ENTITY";
      }
    }
    if (user != null && StringUtils.isNotBlank(user.getLastname())) {
      return user.getLastname().trim();
    }
    return "N/A";
  }

  private static String resolveMiddleName(Client client) {
    if (client != null && StringUtils.isNotBlank(client.getMiddlename())) {
      return client.getMiddlename().trim();
    }
    return null; // column is nullable
  }

  /**
   * Fineract legal-form enum: 1 = PERSON, 2 = ENTITY (see LegalForm enum). Falls back to presence
   * of fullname when legalForm is not set.
   */
  private static boolean isEntity(Client client) {
    if (client == null) {
      return false;
    }
    Integer legalForm = client.getLegalForm();
    if (legalForm != null) {
      // LegalForm.ENTITY.getValue() == 2
      return legalForm == 2;
    }
    // Heuristic when legal_form_enum is null
    return StringUtils.isNotBlank(client.getFullname())
        && StringUtils.isBlank(client.getFirstname())
        && StringUtils.isBlank(client.getLastname());
  }

  // ----------------------------------------------------------------------
  // requestEnrollment
  // ----------------------------------------------------------------------

  @Override
  @Transactional
  public CommandProcessingResult requestEnrollment(String mobileNumber) {
    AppSelfServiceUser user = context.authenticatedSelfServiceUser();
    log.info(
        "requestEnrollment START userId={}, username={}, mobileNumber={}",
        user.getId(),
        user.getUsername(),
        mobileNumber);

    if (mobileNumber == null || !mobileNumber.matches("\\d{8}")) {
      log.info(
          "requestEnrollment rejected: invalid mobileNumber format (null or not 8 digits)."
              + " value={}",
          mobileNumber);
      throw invalidParameter(
          "mobileNumber", "invalid.format", "Invalid SINPE Móvil phone number. Must be 8 digits.");
    }

    var existingVerified =
        sinpeRepository
            .findByAppSelfServiceUserIdAndMobileNumber(user.getId(), mobileNumber)
            .filter(SelfServiceSinpeEnrollment::isVerified);

    if (existingVerified.isPresent()) {
      log.info(
          "requestEnrollment: already verified enrollment exists for userId={}, mobileNumber={},"
              + " enrollmentId={}. Returning early.",
          user.getId(),
          mobileNumber,
          existingVerified.get().getId());
      return new CommandProcessingResultBuilder().withEntityId(user.getId()).build();
    }

    log.info(
        "requestEnrollment: no verified enrollment found for userId={}, mobileNumber={}",
        user.getId(),
        mobileNumber);

    String otp = String.format("%06d", new SecureRandom().nextInt(999999));
    // Tenant-aware clock — never DateUtils.getLocalDateTimeOfSystem()
    LocalDateTime expiry = transactionDateUtil.getCurrentTenantLocalDateTime().plusMinutes(10);

    log.info("requestEnrollment: generated OTP (len={}), expiry={}", otp.length(), expiry);

    Client client = user.getAppUserClientMappings().iterator().next().getClient();
    log.info(
        "requestEnrollment: resolved clientId={}, accountNumber={}, legalForm={}, isEntity={}",
        client.getId(),
        client.getAccountNumber(),
        client.getLegalForm(),
        isEntity(client));

    final String firstName = resolveFirstName(client, user);
    final String middleName = resolveMiddleName(client);
    final String lastName = resolveLastName(client, user);

    SelfServiceRegistration request =
        SelfServiceRegistration.instance(
            client,
            client.getAccountNumber(),
            firstName,
            middleName,
            lastName,
            mobileNumber,
            user.getEmail(),
            otp,
            otp,
            user.getUsername(),
            "SINPE_OTP",
            SelfServiceRequestType.SINPE_ENROLLMENT,
            expiry);

    registrationRepository.saveAndFlush(request);
    log.info(
        "requestEnrollment: SelfServiceRegistration saved id={}, requestType={}, mobileNumber={},"
            + " expiry={}",
        request.getId(),
        SelfServiceRequestType.SINPE_ENROLLMENT,
        mobileNumber,
        expiry);

    Map<String, Object> contextData = new HashMap<>();
    contextData.put("authCode", otp);
    contextData.put("expirationMinutes", 10);

    boolean emailMode = notificationDeliveryModeUtil.determineMode(user.getEmail(), mobileNumber);
    log.info(
        "requestEnrollment: publishing SINPE_ENROLLMENT_OTP notification emailMode={}, hasEmail={},"
            + " hasMobile={}",
        emailMode,
        StringUtils.isNotBlank(user.getEmail()),
        StringUtils.isNotBlank(mobileNumber));

    applicationEventPublisher.publishEvent(
        SelfServiceNotificationEvent.withTenantContext(
            this,
            SelfServiceNotificationEvent.Type.SINPE_ENROLLMENT_OTP,
            user.getId(),
            firstName, // PERSON or ENTITY safe
            lastName,
            user.getUsername(),
            user.getEmail(),
            mobileNumber,
            emailMode,
            null,
            LocaleContextHolder.getLocale(),
            contextData));

    log.info("requestEnrollment END userId={}, mobileNumber={}", user.getId(), mobileNumber);
    return new CommandProcessingResultBuilder().withEntityId(user.getId()).build();
  }

  // ----------------------------------------------------------------------
  // confirmEnrollment
  // ----------------------------------------------------------------------

  @Override
  @Transactional
  public CommandProcessingResult confirmEnrollment(String mobileNumber, String otp) {
    AppSelfServiceUser user = context.authenticatedSelfServiceUser();
    log.info(
        "confirmEnrollment START userId={}, username={}, mobileNumber={}, otpPresent={}, otpLen={}",
        user.getId(),
        user.getUsername(),
        mobileNumber,
        StringUtils.isNotBlank(otp),
        otp != null ? otp.length() : 0);

    Client client = user.getAppUserClientMappings().iterator().next().getClient();
    Long clientId = client.getId();
    log.info(
        "confirmEnrollment: looking up registration for clientId={}, requestType=SINPE_ENROLLMENT",
        clientId);

    SelfServiceRegistration request =
        registrationRepository
            .findTopByClient_IdAndRequestTypeAndAuthenticationTokenOrderByCreatedAtDesc(
                clientId, SelfServiceRequestType.SINPE_ENROLLMENT, otp)
            .orElse(null);

    if (request == null) {
      log.info(
          "confirmEnrollment: no SelfServiceRegistration found for clientId={} and provided OTP",
          clientId);
      throw invalidOtp();
    }

    boolean consumed = request.isConsumed();
    boolean expired = request.isExpired(transactionDateUtil.getCurrentTenantLocalDateTime());
    log.info(
        "confirmEnrollment: found registration id={}, consumed={}, expired={},"
            + " registrationMobile={}",
        request.getId(),
        consumed,
        expired,
        request.getMobileNumber());

    if (consumed || expired) {
      log.info(
          "confirmEnrollment: OTP rejected (consumed={}, expired={}) for registrationId={}",
          consumed,
          expired,
          request.getId());
      throw invalidOtp();
    }

    if (!request.getMobileNumber().equals(mobileNumber)) {
      log.info(
          "confirmEnrollment: phone mismatch. requestMobile={}, providedMobile={}",
          request.getMobileNumber(),
          mobileNumber);
      throw invalidParameter("mobileNumber", "does.not.match.otp", "Phone number mismatch.");
    }

    request.markConsumed();
    registrationRepository.saveAndFlush(request);
    log.info("confirmEnrollment: registration id={} marked as consumed", request.getId());

    SelfServiceSinpeEnrollment enrollment =
        sinpeRepository
            .findByAppSelfServiceUserIdAndMobileNumber(user.getId(), mobileNumber)
            .orElse(
                new SelfServiceSinpeEnrollment(
                    user.getId(), request.getClient().getId(), mobileNumber));

    boolean wasNew = enrollment.getId() == null;
    enrollment.markAsVerified();
    sinpeRepository.saveAndFlush(enrollment);
    log.info(
        "confirmEnrollment: enrollment {} id={}, userId={}, clientId={}, mobileNumber={},"
            + " verified=true",
        wasNew ? "created" : "updated",
        enrollment.getId(),
        user.getId(),
        request.getClient().getId(),
        mobileNumber);

    Map<String, Object> contextData = new HashMap<>();
    contextData.put("mobileNumber", mobileNumber);

    boolean emailMode = notificationDeliveryModeUtil.determineMode(user.getEmail(), mobileNumber);
    log.info(
        "confirmEnrollment: publishing SINPE_ENROLLMENT_SUCCESS notification emailMode={}",
        emailMode);

    // client is now in scope
    final String firstName = resolveFirstName(client, user);
    final String lastName = resolveLastName(client, user);

    applicationEventPublisher.publishEvent(
        SelfServiceNotificationEvent.withTenantContext(
            this,
            SelfServiceNotificationEvent.Type.SINPE_ENROLLMENT_SUCCESS, // <-- correct type
            user.getId(),
            firstName,
            lastName,
            user.getUsername(),
            user.getEmail(),
            mobileNumber,
            emailMode,
            null,
            LocaleContextHolder.getLocale(),
            contextData));

    log.info(
        "confirmEnrollment END userId={}, enrollmentId={}, mobileNumber={}",
        user.getId(),
        enrollment.getId(),
        mobileNumber);
    return new CommandProcessingResultBuilder().withEntityId(enrollment.getId()).build();
  }

  // ----------------------------------------------------------------------
  // createSubscription
  // ----------------------------------------------------------------------

  @Override
  @Transactional
  public CommandProcessingResult createSubscription(SinpeSubscriptionRequest request, String otp) {
    AppSelfServiceUser user = context.authenticatedSelfServiceUser();

    // Resolver y preparar los campos requeridos (CustomerId / ExternalId del cliente)
    sanitizeAndPrepareSubscriptionRequest(request, user);

    log.info(
        "createSubscription START userId={}, phoneNumber={}, customerName={}, customerId={},"
            + " ibanPresent={}, otpPresent={}, otpLen={}",
        user.getId(),
        request != null ? request.getPhoneNumber() : null,
        request != null ? request.getCustomerName() : null,
        request != null ? request.getCustomerId() : null,
        request != null && StringUtils.isNotBlank(request.getIban()),
        StringUtils.isNotBlank(otp),
        otp != null ? otp.length() : 0);

    validateOtp(request.getPhoneNumber(), otp);
    ensureNoPendingSubscriptionOperation(user.getId(), request.getPhoneNumber());
    Long clientId = user.getAppUserClientMappings().iterator().next().getClient().getId();
    SelfServiceSinpeSubscriptionOperation dispatchingOp =
        createDispatchingSubscriptionOperation(
            user.getId(),
            clientId,
            request.getPhoneNumber(),
            request.getIban(),
            SelfServiceSinpeSubscriptionOperation.OperationType.CREATE);
    log.info("createSubscription: OTP validated, calling external API createSubscription");

    try {
      sinpeExternalApiClient.createSubscription(request);
    } catch (SinpeGatewayUncertainOutcomeException e) {
      return markSubscriptionOperationPendingReconciliation(dispatchingOp, e.getReason());
    } catch (SinpeGatewayRejectedException | GeneralPlatformDomainRuleException e) {
      markDispatchingSubscriptionOperationFailed(
          dispatchingOp,
          e instanceof SinpeGatewayRejectedException rejected
              ? rejected.getReason()
              : "gateway_rejected");
      throw e;
    } catch (RuntimeException e) {
      markDispatchingSubscriptionOperationFailed(dispatchingOp, "unexpected_dispatch_error");
      throw e;
    }
    markDispatchingSubscriptionOperationCompleted(dispatchingOp);
    log.info(
        "createSubscription: external API createSubscription completed for phone={}",
        request.getPhoneNumber());

    Map<String, Object> contextData = new HashMap<>();
    contextData.put("phoneNumber", request.getPhoneNumber());
    contextData.put("customerName", request.getCustomerName());
    contextData.put("iban", request.getIban());

    log.info("createSubscription: publishing SINPE_SUBSCRIPTION_CREATED notification");
    applicationEventPublisher.publishEvent(
        SelfServiceNotificationEvent.withTenantContext(
            this,
            SelfServiceNotificationEvent.Type.SINPE_SUBSCRIPTION_CREATED,
            user.getId(),
            user.getFirstname(),
            user.getLastname(),
            user.getUsername(),
            user.getEmail(),
            request.getPhoneNumber(),
            false,
            null,
            LocaleContextHolder.getLocale(),
            contextData));

    log.info(
        "createSubscription END userId={}, phoneNumber={}", user.getId(), request.getPhoneNumber());
    return new CommandProcessingResultBuilder().withEntityId(user.getId()).build();
  }

  // ----------------------------------------------------------------------
  // editSubscription
  // ----------------------------------------------------------------------

  @Override
  @Transactional
  public CommandProcessingResult editSubscription(
      SinpeSubscriptionEditRequest request, String otp) {
    AppSelfServiceUser user = context.authenticatedSelfServiceUser();
    log.info(
        "editSubscription START userId={}, phoneNumber={}, otpPresent={}, otpLen={}",
        user.getId(),
        request != null ? request.getPhoneNumber() : null,
        StringUtils.isNotBlank(otp),
        otp != null ? otp.length() : 0);

    validateOtp(request.getPhoneNumber(), otp);
    ensureNoPendingSubscriptionOperation(user.getId(), request.getPhoneNumber());
    Long clientId = user.getAppUserClientMappings().iterator().next().getClient().getId();
    SelfServiceSinpeSubscriptionOperation dispatchingOp =
        createDispatchingSubscriptionOperation(
            user.getId(),
            clientId,
            request.getPhoneNumber(),
            null,
            SelfServiceSinpeSubscriptionOperation.OperationType.EDIT);
    log.info("editSubscription: OTP validated, calling external API editSubscription");

    try {
      sinpeExternalApiClient.editSubscription(request);
    } catch (SinpeGatewayUncertainOutcomeException e) {
      return markSubscriptionOperationPendingReconciliation(dispatchingOp, e.getReason());
    } catch (SinpeGatewayRejectedException | GeneralPlatformDomainRuleException e) {
      markDispatchingSubscriptionOperationFailed(
          dispatchingOp,
          e instanceof SinpeGatewayRejectedException rejected
              ? rejected.getReason()
              : "gateway_rejected");
      throw e;
    } catch (RuntimeException e) {
      markDispatchingSubscriptionOperationFailed(dispatchingOp, "unexpected_dispatch_error");
      throw e;
    }
    markDispatchingSubscriptionOperationCompleted(dispatchingOp);
    log.info(
        "editSubscription: external API editSubscription completed for phone={}",
        request.getPhoneNumber());

    Map<String, Object> contextData = new HashMap<>();
    contextData.put("phoneNumber", request.getPhoneNumber());

    log.info("editSubscription: publishing SINPE_SUBSCRIPTION_UPDATED notification");
    applicationEventPublisher.publishEvent(
        SelfServiceNotificationEvent.withTenantContext(
            this,
            SelfServiceNotificationEvent.Type.SINPE_SUBSCRIPTION_UPDATED,
            user.getId(),
            user.getFirstname(),
            user.getLastname(),
            user.getUsername(),
            user.getEmail(),
            request.getPhoneNumber(),
            false,
            null,
            LocaleContextHolder.getLocale(),
            contextData));

    log.info(
        "editSubscription END userId={}, phoneNumber={}", user.getId(), request.getPhoneNumber());
    return new CommandProcessingResultBuilder().withEntityId(user.getId()).build();
  }

  // ----------------------------------------------------------------------
  // requestDeleteSubscription  (also fixed for ENTITY)
  // ----------------------------------------------------------------------

  @Override
  @Transactional
  public CommandProcessingResult requestDeleteSubscription(String phoneNumber) {
    AppSelfServiceUser user = context.authenticatedSelfServiceUser();
    log.info(
        "requestDeleteSubscription START userId={}, username={}, phoneNumber={}",
        user.getId(),
        user.getUsername(),
        phoneNumber);

    if (phoneNumber == null || !phoneNumber.replaceAll("\\s+", "").matches("\\d{8}")) {
      log.info(
          "requestDeleteSubscription rejected: invalid phoneNumber format. value={}", phoneNumber);
      throw invalidParameter(
          "mobileNumber", "invalid.format", "Invalid SINPE Móvil phone number. Must be 8 digits.");
    }

    String otp = String.format("%06d", new SecureRandom().nextInt(999999));
    LocalDateTime expiry = transactionDateUtil.getCurrentTenantLocalDateTime().plusMinutes(10);

    Client client = user.getAppUserClientMappings().iterator().next().getClient();

    final String firstName = resolveFirstName(client, user);
    final String middleName = resolveMiddleName(client);
    final String lastName = resolveLastName(client, user);

    SelfServiceRegistration request =
        SelfServiceRegistration.instance(
            client,
            client.getAccountNumber(),
            firstName,
            middleName,
            lastName,
            phoneNumber,
            user.getEmail(),
            otp,
            otp,
            user.getUsername(),
            "SINPE_DELETE_OTP",
            SelfServiceRequestType.SINPE_ENROLLMENT,
            expiry);

    registrationRepository.saveAndFlush(request);

    Map<String, Object> contextData = new HashMap<>();
    contextData.put("authCode", otp);
    contextData.put("expirationMinutes", 10);
    contextData.put("action", "DELETE_SUBSCRIPTION");

    boolean emailMode = notificationDeliveryModeUtil.determineMode(user.getEmail(), phoneNumber);
    applicationEventPublisher.publishEvent(
        SelfServiceNotificationEvent.withTenantContext(
            this,
            SelfServiceNotificationEvent.Type.SINPE_ENROLLMENT_OTP,
            user.getId(),
            firstName,
            lastName,
            user.getUsername(),
            user.getEmail(),
            phoneNumber,
            emailMode,
            null,
            LocaleContextHolder.getLocale(),
            contextData));

    log.info("requestDeleteSubscription END userId={}, phoneNumber={}", user.getId(), phoneNumber);
    return new CommandProcessingResultBuilder().withEntityId(user.getId()).build();
  }

  // ----------------------------------------------------------------------
  // deleteSubscription
  // ----------------------------------------------------------------------

  @Override
  @Transactional
  public CommandProcessingResult deleteSubscription(String phoneNumber, String otp) {
    AppSelfServiceUser user = context.authenticatedSelfServiceUser();
    log.info(
        "deleteSubscription START userId={}, phoneNumber={}, otpPresent={}, otpLen={}",
        user.getId(),
        phoneNumber,
        StringUtils.isNotBlank(otp),
        otp != null ? otp.length() : 0);

    validateAndConsumeOtp(phoneNumber, otp);
    ensureNoPendingSubscriptionOperation(user.getId(), phoneNumber);
    Long clientId = user.getAppUserClientMappings().iterator().next().getClient().getId();
    SelfServiceSinpeSubscriptionOperation dispatchingOp =
        createDispatchingSubscriptionOperation(
            user.getId(),
            clientId,
            phoneNumber,
            null,
            SelfServiceSinpeSubscriptionOperation.OperationType.DELETE);
    log.info("deleteSubscription: OTP validated, calling external API deleteSubscription");

    try {
      sinpeExternalApiClient.deleteSubscription(phoneNumber);
    } catch (SinpeGatewayUncertainOutcomeException e) {
      return markSubscriptionOperationPendingReconciliation(dispatchingOp, e.getReason());
    } catch (SinpeGatewayRejectedException | GeneralPlatformDomainRuleException e) {
      markDispatchingSubscriptionOperationFailed(
          dispatchingOp,
          e instanceof SinpeGatewayRejectedException rejected
              ? rejected.getReason()
              : "gateway_rejected");
      throw e;
    } catch (RuntimeException e) {
      markDispatchingSubscriptionOperationFailed(dispatchingOp, "unexpected_dispatch_error");
      throw e;
    }
    log.info(
        "deleteSubscription: external API deleteSubscription completed for phone={}", phoneNumber);

    sinpeRepository
        .findByAppSelfServiceUserIdAndMobileNumber(user.getId(), phoneNumber)
        .ifPresent(
            enrollment -> {
              sinpeRepository.delete(enrollment);
              sinpeRepository.flush();
              log.info(
                  "deleteSubscription: local enrollment deleted for userId={}, mobileNumber={}",
                  user.getId(),
                  phoneNumber);
            });
    markDispatchingSubscriptionOperationCompleted(dispatchingOp);

    Map<String, Object> contextData = new HashMap<>();
    contextData.put("phoneNumber", phoneNumber);

    log.info("deleteSubscription: publishing SINPE_SUBSCRIPTION_DELETED notification");
    applicationEventPublisher.publishEvent(
        SelfServiceNotificationEvent.withTenantContext(
            this,
            SelfServiceNotificationEvent.Type.SINPE_SUBSCRIPTION_DELETED,
            user.getId(),
            user.getFirstname(),
            user.getLastname(),
            user.getUsername(),
            user.getEmail(),
            phoneNumber,
            false,
            null,
            LocaleContextHolder.getLocale(),
            contextData));

    log.info("deleteSubscription END userId={}, phoneNumber={}", user.getId(), phoneNumber);
    return new CommandProcessingResultBuilder().withEntityId(user.getId()).build();
  }

  @Override
  public List<Map<String, Object>> retrievePendingSubscriptionOperationsForReconciliation() {
    return subscriptionOperationRepository
        .findByStatusInOrderByIdAsc(ACTIVE_OR_PENDING_SUBSCRIPTION_STATUSES)
        .stream()
        .map(this::toPendingSubscriptionView)
        .toList();
  }

  private Map<String, Object> toPendingSubscriptionView(SelfServiceSinpeSubscriptionOperation op) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("operationReference", op.getOperationReference());
    row.put("appSelfServiceUserId", op.getAppSelfServiceUserId());
    row.put("clientId", op.getClientId());
    row.put("phoneNumber", op.getPhoneNumber());
    row.put("iban", op.getIban());
    row.put("operationType", op.getOperationType() != null ? op.getOperationType().name() : null);
    row.put("status", op.getStatus() != null ? op.getStatus().name() : null);
    row.put("errorReason", op.getErrorReason());
    row.put("createdAt", op.getCreatedAt());
    row.put("updatedAt", op.getUpdatedAt());
    return row;
  }

  @Override
  public CommandProcessingResult verifyAndReconcileSubscriptionOperation(
      String operationReference, Long reconciledBy, String notes) {
    if (StringUtils.isBlank(operationReference)) {
      throw new IllegalArgumentException("operationReference is required for reconciliation.");
    }
    String trimmedRef = operationReference.trim();
    SelfServiceSinpeSubscriptionOperation op =
        subscriptionOperationRepository
            .findByOperationReference(trimmedRef)
            .orElseThrow(
                () ->
                    new IllegalArgumentException(
                        "SINPE subscription operation not found: " + operationReference));
    if (!isReconcilableStatus(op.getStatus())) {
      if (op.getStatus() == SelfServiceSinpeSubscriptionOperation.Status.RECONCILING) {
        throw new IllegalStateException(
            "SINPE subscription operation is already being reconciled: " + trimmedRef);
      }
      return buildSubscriptionResult(
          op.getAppSelfServiceUserId(),
          op.getStatus().name(),
          false,
          op.getOperationReference(),
          op.getOperationType().name());
    }

    claimSubscriptionOperationForReconciliation(trimmedRef);
    boolean verifiedFound = false;
    Integer gatewayHttpStatus = null;
    try {
      String phoneInfo = sinpeExternalApiClient.getPhoneInfo(op.getPhoneNumber());
      verifiedFound = phoneInfo != null;
      gatewayHttpStatus = 200;
    } catch (SinpeGatewayRejectedException rejected) {
      if (Integer.valueOf(404).equals(rejected.getHttpStatus())) {
        verifiedFound = false;
        gatewayHttpStatus = 404;
      } else {
        releaseClaimedSubscriptionOperation(trimmedRef, op.getErrorReason());
        throw rejected;
      }
    } catch (RuntimeException e) {
      releaseClaimedSubscriptionOperation(trimmedRef, op.getErrorReason());
      throw e;
    }

    // Only 404 on DELETE (definitely not subscribed -> deleted) and 404 on CREATE (definitely not
    // created -> failed) are unambiguous without comparing IBAN/payloads from a lookup API the
    // gateway does not expose.
    if (gatewayHttpStatus != null && gatewayHttpStatus == 404) {
      if (op.getOperationType() == SelfServiceSinpeSubscriptionOperation.OperationType.DELETE) {
        String effectiveNotes =
            StringUtils.isNotBlank(notes)
                ? notes.trim()
                : "Verified phone is unsubscribed on gateway (HTTP 404).";
        return finalizeSubscriptionReconciliation(op, true, reconciledBy, effectiveNotes);
      }
      if (op.getOperationType() == SelfServiceSinpeSubscriptionOperation.OperationType.CREATE) {
        String effectiveNotes =
            StringUtils.isNotBlank(notes)
                ? notes.trim()
                : "Verified phone is not subscribed on gateway (HTTP 404).";
        return finalizeSubscriptionReconciliation(op, false, reconciledBy, effectiveNotes);
      }
    }

    releaseClaimedSubscriptionOperation(trimmedRef, op.getErrorReason());
    Map<String, Object> changes = new HashMap<>();
    changes.put(
        "status", SelfServiceSinpeSubscriptionOperation.Status.PENDING_RECONCILIATION.name());
    changes.put("uncertainOutcome", true);
    changes.put("operationReference", op.getOperationReference());
    changes.put("operationType", op.getOperationType().name());
    changes.put("verifiedWithGateway", true);
    changes.put("gatewaySubscribed", verifiedFound);
    changes.put("gatewayHttpStatus", gatewayHttpStatus);
    changes.put("autoResolved", false);
    changes.put("requiresManualConfirmation", true);
    return new CommandProcessingResultBuilder()
        .withEntityId(op.getAppSelfServiceUserId())
        .with(changes)
        .build();
  }

  @Override
  public CommandProcessingResult reconcileSubscriptionOperation(
      String operationReference, boolean gatewaySucceeded) {
    return reconcileSubscriptionOperation(operationReference, gatewaySucceeded, null, null);
  }

  @Override
  public CommandProcessingResult reconcileSubscriptionOperation(
      String operationReference, boolean gatewaySucceeded, Long reconciledBy, String notes) {
    if (StringUtils.isBlank(operationReference)) {
      throw new IllegalArgumentException("operationReference is required for reconciliation.");
    }
    if (reconciledBy != null && StringUtils.isBlank(notes)) {
      throw new IllegalArgumentException(
          "Reconciliation notes are required for staff-confirmed subscription reconciliation.");
    }
    String trimmedRef = operationReference.trim();
    SelfServiceSinpeSubscriptionOperation op =
        subscriptionOperationRepository
            .findByOperationReference(trimmedRef)
            .orElseThrow(
                () ->
                    new IllegalArgumentException(
                        "SINPE subscription operation not found: " + operationReference));
    if (!isReconcilableStatus(op.getStatus())) {
      if (op.getStatus() == SelfServiceSinpeSubscriptionOperation.Status.RECONCILING) {
        throw new IllegalStateException(
            "SINPE subscription operation is already being reconciled: " + trimmedRef);
      }
      return buildSubscriptionResult(
          op.getAppSelfServiceUserId(),
          op.getStatus().name(),
          false,
          op.getOperationReference(),
          op.getOperationType().name());
    }

    claimSubscriptionOperationForReconciliation(trimmedRef);
    try {
      return finalizeSubscriptionReconciliation(op, gatewaySucceeded, reconciledBy, notes);
    } catch (RuntimeException e) {
      releaseClaimedSubscriptionOperation(trimmedRef, op.getErrorReason());
      throw e;
    }
  }

  private CommandProcessingResult finalizeSubscriptionReconciliation(
      SelfServiceSinpeSubscriptionOperation op,
      boolean gatewaySucceeded,
      Long reconciledBy,
      String notes) {
    String trimmedNotes = StringUtils.trimToNull(notes);
    return newTransaction()
        .execute(
            status -> {
              LocalDateTime now = currentTenantLocalDateTimeOrNow();
              if (!gatewaySucceeded) {
                op.setStatus(SelfServiceSinpeSubscriptionOperation.Status.FAILED);
                op.setErrorReason("gateway_rejected_on_reconciliation");
                op.setReconciledBy(reconciledBy);
                op.setReconciliationNotes(trimmedNotes);
                op.setUpdatedAt(now);
                op.setReconciledAt(now);
                subscriptionOperationRepository.saveAndFlush(op);
                return buildSubscriptionResult(
                    op.getAppSelfServiceUserId(),
                    SelfServiceSinpeSubscriptionOperation.Status.FAILED.name(),
                    false,
                    op.getOperationReference(),
                    op.getOperationType().name());
              }

              AppSelfServiceUser user =
                  appSelfServiceUserRepository.findById(op.getAppSelfServiceUserId()).orElse(null);

              if (op.getOperationType()
                  == SelfServiceSinpeSubscriptionOperation.OperationType.DELETE) {
                sinpeRepository
                    .findByAppSelfServiceUserIdAndMobileNumber(
                        op.getAppSelfServiceUserId(), op.getPhoneNumber())
                    .ifPresent(
                        enrollment -> {
                          sinpeRepository.delete(enrollment);
                          sinpeRepository.flush();
                        });
                if (user != null) {
                  publishSubscriptionNotification(
                      user,
                      SelfServiceNotificationEvent.Type.SINPE_SUBSCRIPTION_DELETED,
                      op.getPhoneNumber(),
                      op.getIban());
                }
              } else if (op.getOperationType()
                  == SelfServiceSinpeSubscriptionOperation.OperationType.CREATE) {
                if (user != null) {
                  publishSubscriptionNotification(
                      user,
                      SelfServiceNotificationEvent.Type.SINPE_SUBSCRIPTION_CREATED,
                      op.getPhoneNumber(),
                      op.getIban());
                }
              } else if (op.getOperationType()
                  == SelfServiceSinpeSubscriptionOperation.OperationType.EDIT) {
                if (user != null) {
                  publishSubscriptionNotification(
                      user,
                      SelfServiceNotificationEvent.Type.SINPE_SUBSCRIPTION_UPDATED,
                      op.getPhoneNumber(),
                      op.getIban());
                }
              }

              op.setStatus(SelfServiceSinpeSubscriptionOperation.Status.COMPLETED);
              op.setErrorReason(null);
              op.setReconciledBy(reconciledBy);
              op.setReconciliationNotes(trimmedNotes);
              op.setUpdatedAt(now);
              op.setReconciledAt(now);
              subscriptionOperationRepository.saveAndFlush(op);

              return buildSubscriptionResult(
                  op.getAppSelfServiceUserId(),
                  SelfServiceSinpeSubscriptionOperation.Status.COMPLETED.name(),
                  false,
                  op.getOperationReference(),
                  op.getOperationType().name());
            });
  }

  private static boolean isReconcilableStatus(SelfServiceSinpeSubscriptionOperation.Status status) {
    return status == SelfServiceSinpeSubscriptionOperation.Status.DISPATCHING
        || status == SelfServiceSinpeSubscriptionOperation.Status.PENDING_RECONCILIATION;
  }

  private void claimSubscriptionOperationForReconciliation(String operationReference) {
    Integer updated =
        newTransaction()
            .execute(
                status ->
                    subscriptionOperationRepository.transitionStatus(
                        operationReference,
                        RECONCILABLE_SUBSCRIPTION_STATUSES,
                        SelfServiceSinpeSubscriptionOperation.Status.RECONCILING,
                        currentTenantLocalDateTimeOrNow()));
    if (updated == null || updated != 1) {
      throw new IllegalStateException(
          "SINPE subscription operation is already being reconciled or is not awaiting"
              + " reconciliation: "
              + operationReference);
    }
  }

  private void releaseClaimedSubscriptionOperation(
      String operationReference, String preservedErrorReason) {
    newTransaction()
        .executeWithoutResult(
            status -> {
              LocalDateTime now = currentTenantLocalDateTimeOrNow();
              subscriptionOperationRepository.transitionStatus(
                  operationReference,
                  List.of(SelfServiceSinpeSubscriptionOperation.Status.RECONCILING),
                  SelfServiceSinpeSubscriptionOperation.Status.PENDING_RECONCILIATION,
                  now);
              if (preservedErrorReason != null) {
                subscriptionOperationRepository
                    .findByOperationReference(operationReference)
                    .ifPresent(
                        current -> {
                          if (current.getErrorReason() == null) {
                            current.setErrorReason(preservedErrorReason);
                            current.setUpdatedAt(now);
                            subscriptionOperationRepository.saveAndFlush(current);
                          }
                        });
              }
            });
  }

  private void ensureNoPendingSubscriptionOperation(Long userId, String phoneNumber) {
    Optional<SelfServiceSinpeSubscriptionOperation> pending =
        subscriptionOperationRepository
            .findFirstByAppSelfServiceUserIdAndPhoneNumberAndStatusInOrderByIdDesc(
                userId, phoneNumber, ACTIVE_OR_PENDING_SUBSCRIPTION_STATUSES);
    if (pending.isPresent()) {
      throw new GeneralPlatformDomainRuleException(
          "error.msg.sinpe.subscription.pending.reconciliation",
          "A SINPE subscription operation for this phone number has an uncertain outcome and is"
              + " pending reconciliation.");
    }
  }

  private SelfServiceSinpeSubscriptionOperation createDispatchingSubscriptionOperation(
      Long userId,
      Long clientId,
      String phoneNumber,
      String iban,
      SelfServiceSinpeSubscriptionOperation.OperationType operationType) {
    return newTransaction()
        .execute(
            status -> {
              LocalDateTime now = currentTenantLocalDateTimeOrNow();
              SelfServiceSinpeSubscriptionOperation op =
                  SelfServiceSinpeSubscriptionOperation.builder()
                      .operationReference(UUID.randomUUID().toString())
                      .appSelfServiceUserId(userId)
                      .clientId(clientId)
                      .phoneNumber(phoneNumber)
                      .iban(iban)
                      .operationType(operationType)
                      .status(SelfServiceSinpeSubscriptionOperation.Status.DISPATCHING)
                      .createdAt(now)
                      .updatedAt(now)
                      .build();
              SelfServiceSinpeSubscriptionOperation saved =
                  subscriptionOperationRepository.saveAndFlush(op);
              return saved != null ? saved : op;
            });
  }

  private CommandProcessingResult markSubscriptionOperationPendingReconciliation(
      SelfServiceSinpeSubscriptionOperation op, String reason) {
    SelfServiceSinpeSubscriptionOperation saved =
        newTransaction()
            .execute(
                status -> {
                  LocalDateTime now = currentTenantLocalDateTimeOrNow();
                  op.setStatus(SelfServiceSinpeSubscriptionOperation.Status.PENDING_RECONCILIATION);
                  op.setErrorReason(reason);
                  op.setUpdatedAt(now);
                  SelfServiceSinpeSubscriptionOperation persisted =
                      subscriptionOperationRepository.saveAndFlush(op);
                  return persisted != null ? persisted : op;
                });
    return buildSubscriptionResult(
        saved.getAppSelfServiceUserId(),
        SelfServiceSinpeSubscriptionOperation.Status.PENDING_RECONCILIATION.name(),
        true,
        saved.getOperationReference(),
        saved.getOperationType().name());
  }

  private void markDispatchingSubscriptionOperationFailed(
      SelfServiceSinpeSubscriptionOperation op, String reason) {
    newTransaction()
        .executeWithoutResult(
            status -> {
              LocalDateTime now = currentTenantLocalDateTimeOrNow();
              op.setStatus(SelfServiceSinpeSubscriptionOperation.Status.FAILED);
              op.setErrorReason(reason);
              op.setUpdatedAt(now);
              subscriptionOperationRepository.saveAndFlush(op);
            });
  }

  private void markDispatchingSubscriptionOperationCompleted(
      SelfServiceSinpeSubscriptionOperation op) {
    newTransaction()
        .executeWithoutResult(
            status -> {
              LocalDateTime now = currentTenantLocalDateTimeOrNow();
              op.setStatus(SelfServiceSinpeSubscriptionOperation.Status.COMPLETED);
              op.setErrorReason(null);
              op.setUpdatedAt(now);
              subscriptionOperationRepository.saveAndFlush(op);
            });
  }

  private TransactionTemplate newTransaction() {
    TransactionTemplate template =
        new TransactionTemplate(transactionTemplate.getTransactionManager());
    template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    return template;
  }

  private CommandProcessingResult buildSubscriptionResult(
      Long userId,
      String status,
      boolean uncertainOutcome,
      String operationReference,
      String operationType) {
    Map<String, Object> changes = new HashMap<>();
    changes.put("status", status);
    changes.put("uncertainOutcome", uncertainOutcome);
    changes.put("operationReference", operationReference);
    changes.put("operationType", operationType);
    return new CommandProcessingResultBuilder().withEntityId(userId).with(changes).build();
  }

  private void publishSubscriptionNotification(
      AppSelfServiceUser user,
      SelfServiceNotificationEvent.Type eventType,
      String phoneNumber,
      String iban) {
    Map<String, Object> contextData = new HashMap<>();
    contextData.put("phoneNumber", phoneNumber);
    if (StringUtils.isNotBlank(iban)) {
      contextData.put("iban", iban);
    }
    applicationEventPublisher.publishEvent(
        SelfServiceNotificationEvent.withTenantContext(
            this,
            eventType,
            user.getId(),
            user.getFirstname(),
            user.getLastname(),
            user.getUsername(),
            user.getEmail(),
            phoneNumber,
            false,
            null,
            LocaleContextHolder.getLocale(),
            contextData));
  }

  private LocalDateTime currentTenantLocalDateTimeOrNow() {
    LocalDateTime now = transactionDateUtil.getCurrentTenantLocalDateTime();
    return now != null ? now : LocalDateTime.now();
  }

  // ----------------------------------------------------------------------
  // Private helpers
  // ----------------------------------------------------------------------

  /**
   * Sanitiza y sobreescribe los valores de CustomerId, IBAN y PhoneNumber para asegurar la
   * coincidencia exacta de la identidad del cliente contra el Core de Fineract.
   */
  private void sanitizeAndPrepareSubscriptionRequest(
      SinpeSubscriptionRequest request, AppSelfServiceUser user) {
    if (request == null) {
      throw new IllegalArgumentException("SinpeSubscriptionRequest cannot be null");
    }

    // 1. Obtener el cliente asociado al usuario autenticado
    Client client = user.getAppUserClientMappings().iterator().next().getClient();
    if (client == null) {
      throw new IllegalArgumentException("No Client mapped to the authenticated self-service user");
    }

    // 2. Extraer el externalId (Cédula) del wrapper ExternalId de Fineract.
    // Nunca usar el customerId del request: podría ser la cédula de otra persona.
    ExternalId externalIdWrapper = client.getExternalId();
    String rawExternalId =
        (externalIdWrapper != null && !externalIdWrapper.isEmpty())
            ? externalIdWrapper.getValue()
            : null;

    if (StringUtils.isBlank(rawExternalId)) {
      throw new IllegalArgumentException("Client externalId (cédula) is missing or blank");
    }

    // 3. Asignar el CustomerId obtenido directamente del cliente
    request.setCustomerId(rawExternalId.trim());

    // 4. Limpiar espacios e inconsistencias en IBAN y Teléfono
    if (StringUtils.isNotBlank(request.getIban())) {
      request.setIban(request.getIban().replaceAll("\\s+", "").toUpperCase());
    }
    if (StringUtils.isNotBlank(request.getPhoneNumber())) {
      request.setPhoneNumber(request.getPhoneNumber().replaceAll("\\s+", "").trim());
    }
  }

  /**
   * Validates that the provided OTP is valid, not expired, and matches the target phone number.
   * Note: We do not consume the OTP here to allow it to be reused for subsequent edit/delete
   * operations within its validity period.
   *
   * <p>Expiry is evaluated against the tenant clock via {@link TransactionDateUtil}.
   */
  private void validateOtp(String mobileNumber, String otp) {
    log.info(
        "validateOtp START mobileNumber={}, otpPresent={}, otpLen={}",
        mobileNumber,
        StringUtils.isNotBlank(otp),
        otp != null ? otp.length() : 0);

    if (StringUtils.isBlank(otp)) {
      log.info("validateOtp: OTP is blank");
      throw invalidParameter("otp", "cannot.be.blank", "OTP is required for this operation.");
    }

    AppSelfServiceUser user = context.authenticatedSelfServiceUser();
    Long clientId = user.getAppUserClientMappings().iterator().next().getClient().getId();
    log.info(
        "validateOtp: looking up registration clientId={}, requestType=SINPE_ENROLLMENT", clientId);

    SelfServiceRegistration request =
        registrationRepository
            .findTopByClient_IdAndRequestTypeAndAuthenticationTokenOrderByCreatedAtDesc(
                clientId, SelfServiceRequestType.SINPE_ENROLLMENT, otp)
            .orElse(null);

    if (request == null) {
      log.info("validateOtp: no registration found for clientId={} and provided OTP", clientId);
      throw invalidOtp();
    }

    boolean expired = request.isExpired(transactionDateUtil.getCurrentTenantLocalDateTime());
    log.info(
        "validateOtp: found registration id={}, expired={}, registrationMobile={}, consumed={}",
        request.getId(),
        expired,
        request.getMobileNumber(),
        request.isConsumed());

    if (expired) {
      log.info("validateOtp: OTP expired for registrationId={}", request.getId());
      throw invalidOtp();
    }

    if (!request.getMobileNumber().equals(mobileNumber)) {
      log.info(
          "validateOtp: phone mismatch registrationMobile={}, providedMobile={}",
          request.getMobileNumber(),
          mobileNumber);
      throw invalidParameter(
          "phoneNumber", "does.not.match.otp", "Phone number mismatch for the provided OTP.");
    }

    log.info(
        "validateOtp END OK registrationId={}, mobileNumber={}", request.getId(), mobileNumber);
  }

  private void validateAndConsumeOtp(String mobileNumber, String otp) {
    if (StringUtils.isBlank(otp)) {
      throw invalidParameter("otp", "cannot.be.blank", "OTP is required for this operation.");
    }

    AppSelfServiceUser user = context.authenticatedSelfServiceUser();
    Long clientId = user.getAppUserClientMappings().iterator().next().getClient().getId();

    SelfServiceRegistration request =
        registrationRepository
            .findTopByClient_IdAndRequestTypeAndAuthenticationTokenOrderByCreatedAtDesc(
                clientId, SelfServiceRequestType.SINPE_ENROLLMENT, otp)
            .orElseThrow(() -> invalidOtp());

    boolean expired = request.isExpired(transactionDateUtil.getCurrentTenantLocalDateTime());
    if (request.isConsumed() || expired) {
      throw invalidOtp();
    }
    if (!request.getMobileNumber().equals(mobileNumber)) {
      throw invalidParameter(
          "phoneNumber", "does.not.match.otp", "Phone number mismatch for the provided OTP.");
    }

    // Invalida el OTP tras usarse en el borrado
    request.markConsumed();
    registrationRepository.saveAndFlush(request);
  }

  private static PlatformApiDataValidationException invalidOtp() {
    return invalidParameter("otp", "invalid.or.expired", "Invalid or expired OTP.");
  }

  /**
   * Builds a 400 validation error on the given request parameter. Used for mistakes the user can
   * make (wrong or expired OTP, bad phone number), which used to surface as a 500.
   */
  private static PlatformApiDataValidationException invalidParameter(
      String parameter, String code, String message) {
    return new PlatformApiDataValidationException(
        List.of(
            ApiParameterError.parameterError(
                "validation.msg.sinpe.enrollment." + parameter + "." + code, message, parameter)));
  }
}
