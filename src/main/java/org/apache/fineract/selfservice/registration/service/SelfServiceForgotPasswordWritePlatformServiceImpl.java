/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.registration.service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResultBuilder;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.infrastructure.security.service.PlatformPasswordEncoder;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.selfservice.notification.NotificationCooldownCache;
import org.apache.fineract.selfservice.notification.SelfServiceNotificationEvent;
import org.apache.fineract.selfservice.notification.service.SelfServiceNotificationService;
import org.apache.fineract.selfservice.notification.util.NotificationDeliveryModeUtil;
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
import org.apache.fineract.selfservice.stepup.service.StepUpSettingsProvider;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserClientMapping;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserRepository;
import org.apache.fineract.useradministration.domain.PasswordValidationPolicy;
import org.apache.fineract.useradministration.domain.PasswordValidationPolicyRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Self-service forgot-password / renew-password flows.
 *
 * <p><b>Date/time policy (multi-tenant):</b> token creation and expiry always use {@link
 * TransactionDateUtil#getCurrentTenantLocalDateTime()} so that each tenant's configured timezone is
 * respected.
 *
 * <p>All input validation is performed by {@link SelfServiceForgotPasswordDataValidator} and
 * surfaced via {@code PlatformApiDataValidationException}. Business-rule failures use {@code
 * AbstractPlatformDomainRuleException} subclasses.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SelfServiceForgotPasswordWritePlatformServiceImpl
    implements SelfServiceForgotPasswordWritePlatformService {

  /** Wrong codes after which the user has to request a new one. */
  static final int MAX_CODE_ATTEMPTS = 5;

  /** How long a request waits to know whether the mobile number can be reached. */
  static final int MOBILE_CHECK_SECONDS = 5;

  private final SelfServiceForgotPasswordDataValidator dataValidator;
  private final AppSelfServiceUserRepository appSelfServiceUserRepository;
  private final SelfServiceRegistrationRepository selfServiceRegistrationRepository;
  private final PasswordValidationPolicyRepository passwordValidationPolicyRepository;
  private final PlatformPasswordEncoder platformPasswordEncoder;
  private final SelfServiceAuthorizationTokenService selfServiceAuthorizationTokenService;
  private final ApplicationEventPublisher applicationEventPublisher;
  private final Environment env;

  /** Centralized multi-tenant date/time utility for token expiry and validation. */
  private final TransactionDateUtil transactionDateUtil;

  private final NotificationDeliveryModeUtil notificationDeliveryModeUtil;

  /** Cache manager to bypass notification rate-limits for critical security alerts. */
  private final NotificationCooldownCache notificationCooldownCache;

  private final StepUpSettingsProvider stepUpSettingsProvider;
  private final SelfServiceAuthenticationTokenService authenticationTokenService;
  private final SelfServiceNotificationService notificationService;
  private final PlatformTransactionManager transactionManager;

  // -------------------------------------------------------------------------
  // Request password reset
  // -------------------------------------------------------------------------

  /**
   * Asking for the mobile channel can take seconds, so it happens between two transactions and holds
   * no database connection.
   */
  @Override
  public SelfServiceRegistration createForgotPasswordRequest(final String apiRequestBodyAsJson) {

    // Fineract-style validation → PlatformApiDataValidationException on failure
    final String username = dataValidator.validateAndExtractUsername(apiRequestBodyAsJson);
    // Optional channel chosen by the caller (e.g. the app resending an enrollment activation code
    // to e-mail or to the mobile number); without it the configured delivery preference applies.
    final String deliveryPreference = dataValidator.extractDeliveryPreference(apiRequestBodyAsJson);

    final TransactionTemplate transaction = new TransactionTemplate(transactionManager);
    final Route route = transaction.execute(status -> findRoute(username, deliveryPreference));
    if (!route.emailMode() && !canReachMobile(deliveryPreference != null, route.email())) {
      log.warn("Password reset request rejected: no channel to reach the mobile number");
      throw new SelfServicePasswordResetSmsUnavailableException();
    }
    return transaction.execute(status -> createRequest(username, route.emailMode()));
  }

  /** Where the code of a user goes. */
  private record Route(String email, boolean emailMode) {}

  private Route findRoute(final String username, final String deliveryPreference) {
    final AppSelfServiceUser user = findUser(username);
    final String email = user.getEmail();
    final String mobileNumber = extractMobileNumber(user);

    if (StringUtils.isBlank(email) && StringUtils.isBlank(mobileNumber)) {
      log.warn(
          "Password reset request for user '{}' cannot be processed: no email or mobile number"
              + " available",
          username);
      throw new SelfServicePasswordResetNoContactException(username);
    }
    return new Route(
        email,
        deliveryPreference == null
            ? notificationDeliveryModeUtil.determineMode(email, mobileNumber)
            : notificationDeliveryModeUtil.determineMode(email, mobileNumber, deliveryPreference));
  }

  private AppSelfServiceUser findUser(final String username) {
    // Multi-tenant: repository query runs against the current tenant's datasource
    final AppSelfServiceUser user =
        appSelfServiceUserRepository.findAppSelfServiceUserByName(username);
    if (user == null) {
      log.warn("Password reset request rejected: user '{}' not found", username);
      throw new SelfServiceUserNotFoundException(username);
    }
    return user;
  }

  private SelfServiceRegistration createRequest(final String username, final boolean emailMode) {
    final AppSelfServiceUser user = findUser(username);
    final String email = user.getEmail();
    final String mobileNumber = extractMobileNumber(user);

    final String token = selfServiceAuthorizationTokenService.generateToken();
    // Tenant-aware clock — never LocalDateTime.now() or system DateUtils
    final LocalDateTime createdAt = transactionDateUtil.getCurrentTenantLocalDateTime();
    final LocalDateTime expiry = selfServiceAuthorizationTokenService.calculateExpiry(createdAt);

    final Client client =
        user.getAppUserClientMappings() != null && !user.getAppUserClientMappings().isEmpty()
            ? user.getAppUserClientMappings().iterator().next().getClient()
            : null;

    final SelfServiceRegistration request =
        SelfServiceRegistration.instance(
            client,
            client != null ? client.getAccountNumber() : null,
            user.getFirstname(),
            null, // middlename not available on AppSelfServiceUser
            user.getLastname(),
            mobileNumber,
            email,
            token,
            token,
            username,
            "PASSWORD_RESET",
            SelfServiceRequestType.PASSWORD_RESET,
            expiry,
            createdAt);

    selfServiceRegistrationRepository.saveAndFlush(request);

    final Map<String, Object> contextData = new HashMap<>();
    contextData.put("authCode", token);
    // MX-529: tell the user the real lifetime of the code (mifos.self.service.token.expiry.time,
    // in seconds), rounded up to whole minutes like the step-up messages do.
    final long expirySeconds = Duration.between(createdAt, expiry).getSeconds();
    contextData.put("expirationMinutes", (int) Math.max(1, (expirySeconds + 59) / 60));
    contextData.put("username", username);

    // Release cooldown so the critical reset token is delivered immediately
    releasePasswordResetRequestedCooldown(user);

    applicationEventPublisher.publishEvent(
        SelfServiceNotificationEvent.withTenantContext(
            this,
            SelfServiceNotificationEvent.Type.PASSWORD_RESET_REQUESTED,
            user.getId(),
            user.getFirstname(),
            user.getLastname(),
            user.getUsername(),
            email,
            mobileNumber,
            emailMode,
            null,
            LocaleContextHolder.getLocale(),
            contextData));

    log.info(
        "Password reset token generated for user '{}'. Token will be delivered through enabled"
            + " channels. createdAt={}, expiresAt={}",
        username,
        createdAt,
        expiry);

    return request;
  }

  // -------------------------------------------------------------------------
  // Renew password
  // -------------------------------------------------------------------------

  /** A refused code still commits, so that the wrong attempt is counted. */
  @Override
  @Transactional(noRollbackFor = SelfServicePasswordResetTokenException.class)
  public CommandProcessingResult renewPassword(final String apiRequestBodyAsJson) {

    // Fineract-style validation → PlatformApiDataValidationException on failure
    final RenewPasswordData data = dataValidator.validateForRenew(apiRequestBodyAsJson);

    final PasswordValidationPolicy policy =
        passwordValidationPolicyRepository.findActivePasswordValidationPolicy();
    dataValidator.validatePasswordAgainstPolicy(data.password(), policy);

    // Older clients do not send the username: the code alone identifies the request.
    final SelfServiceRegistration request =
        StringUtils.isBlank(data.username())
            ? selfServiceRegistrationRepository.getRequestByExternalAuthorizationToken(
                data.externalAuthenticationToken(), SelfServiceRequestType.PASSWORD_RESET)
            : findRequestOfUser(data.username(), data.externalAuthenticationToken());

    if (request == null) {
      throw SelfServicePasswordResetTokenException.invalid();
    }
    if (request.isConsumed()) {
      throw SelfServicePasswordResetTokenException.consumed();
    }
    if (request.isExpired(transactionDateUtil.getCurrentTenantLocalDateTime())
        || request.getFailedAttempts() >= MAX_CODE_ATTEMPTS) {
      throw SelfServicePasswordResetTokenException.expired();
    }

    final AppSelfServiceUser userByUsername =
        appSelfServiceUserRepository.findAppSelfServiceUserByName(request.getUsername());
    if (userByUsername == null) {
      // Extremely rare – token exists but user was deleted
      throw new SelfServiceUserNotFoundException(request.getUsername());
    }

    // Take the same pessimistic user lock as login, refresh and session revocation before the
    // password hash changes. A login that already verified the old password will then acquire the
    // lock after this reset and reject the stale credentials instead of issuing new tokens.
    final AppSelfServiceUser user =
        appSelfServiceUserRepository
            .findByIdForUpdate(userByUsername.getId())
            .orElseThrow(() -> new SelfServiceUserNotFoundException(request.getUsername()));

    user.updatePassword(data.password());
    final String encodedPassword = platformPasswordEncoder.encode(user);
    user.updatePassword(encodedPassword);
    user.updatePasswordResetRequired(false);
    // The code proves access to the registered contact, so a locked user can sign in again with the
    // new password. A disabled user stays disabled.
    user.unlock();
    appSelfServiceUserRepository.saveAndFlush(user);

    request.markConsumed();
    selfServiceRegistrationRepository.saveAndFlush(request);

    // MX-528: same as PUT /v1/self/user, a reset revokes every session of the user so a stolen
    // access or refresh token stops working once the password is reset. The strict read fails the
    // reset when the settings can't be read, instead of silently skipping the revocation.
    if (stepUpSettingsProvider.currentStrict().invalidateSessionsOnPasswordChange()) {
      authenticationTokenService.invalidateAllForUser(user.getId());
    }

    final Map<String, Object> contextData = new HashMap<>();
    contextData.put("username", user.getUsername());

    final boolean emailMode =
        notificationDeliveryModeUtil.determineMode(user.getEmail(), extractMobileNumber(user));

    releasePasswordRenewedCooldown(user);

    applicationEventPublisher.publishEvent(
        SelfServiceNotificationEvent.withTenantContext(
            this,
            SelfServiceNotificationEvent.Type.PASSWORD_RENEWED,
            user.getId(),
            user.getFirstname(),
            user.getLastname(),
            user.getUsername(),
            user.getEmail(),
            extractMobileNumber(user),
            emailMode,
            null,
            LocaleContextHolder.getLocale(),
            contextData));

    log.info("Password successfully renewed for user '{}'", user.getUsername());

    return new CommandProcessingResultBuilder().withEntityId(user.getId()).build();
  }

  // -------------------------------------------------------------------------
  // helpers
  // -------------------------------------------------------------------------

  /**
   * The request of {@code username} with this code. A wrong code is counted on every code the user
   * can still use; once none is left the answer is "expired", which tells the user to request a new
   * one.
   */
  private SelfServiceRegistration findRequestOfUser(final String username, final String code) {
    final List<SelfServiceRegistration> requests =
        selfServiceRegistrationRepository.findByUsernameForUpdate(
            username, SelfServiceRequestType.PASSWORD_RESET);
    for (final SelfServiceRegistration request : requests) {
      if (code.equals(request.getExternalAuthorizationToken())) {
        return request;
      }
    }

    final LocalDateTime now = transactionDateUtil.getCurrentTenantLocalDateTime();
    final List<SelfServiceRegistration> open =
        requests.stream()
            .filter(request -> !request.isConsumed() && !request.isExpired(now))
            .toList();
    open.forEach(SelfServiceRegistration::registerFailedAttempt);
    selfServiceRegistrationRepository.saveAllAndFlush(open);
    if (!open.isEmpty()
        && open.stream().allMatch(request -> request.getFailedAttempts() >= MAX_CODE_ATTEMPTS)) {
      throw SelfServicePasswordResetTokenException.expired();
    }
    return null;
  }

  /** Without an answer in time the message would not go out either, so it counts as unavailable. */
  private boolean canReachMobile(final boolean smsOrWhatsappOnly, final String email) {
    try {
      return notificationService
          .canReachMobile(smsOrWhatsappOnly, email)
          .get(MOBILE_CHECK_SECONDS, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    } catch (ExecutionException | TimeoutException e) {
      log.warn("The mobile channel could not be checked: {}", e.toString());
      return false;
    }
  }

  private void releasePasswordResetRequestedCooldown(final AppSelfServiceUser user) {
    try {
      final String cacheKey =
          NotificationCooldownCache.keyFor(
              SelfServiceNotificationEvent.Type.PASSWORD_RESET_REQUESTED, user.getId());
      notificationCooldownCache.release(cacheKey);
      log.info(
          "FORGOT PASSWORD: Released PASSWORD_RESET_REQUESTED cooldown for user {}", user.getId());
    } catch (Exception e) {
      log.warn("Failed to release PASSWORD_RESET_REQUESTED cooldown (non-fatal)", e);
    }
  }

  private void releasePasswordRenewedCooldown(final AppSelfServiceUser user) {
    try {
      final String cacheKey =
          NotificationCooldownCache.keyFor(
              SelfServiceNotificationEvent.Type.PASSWORD_RENEWED, user.getId());
      notificationCooldownCache.release(cacheKey);
      log.info("FORGOT PASSWORD: Released PASSWORD_RENEWED cooldown for user {}", user.getId());
    } catch (Exception e) {
      log.warn("Failed to release PASSWORD_RENEWED cooldown (non-fatal)", e);
    }
  }

  private String extractMobileNumber(final AppSelfServiceUser user) {
    if (user == null || user.getAppUserClientMappings() == null) {
      return null;
    }
    return user.getAppUserClientMappings().stream()
        .map(AppSelfServiceUserClientMapping::getClient)
        .filter(Objects::nonNull)
        .map(Client::getMobileNo)
        .filter(StringUtils::isNotBlank)
        .findFirst()
        .orElse(null);
  }
}
