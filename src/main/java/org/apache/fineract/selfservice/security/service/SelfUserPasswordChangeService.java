/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.security.service;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.reflect.TypeToken;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.data.DataValidatorBuilder;
import org.apache.fineract.infrastructure.core.exception.InvalidJsonException;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.infrastructure.security.service.PlatformPasswordEncoder;
import org.apache.fineract.selfservice.registration.SelfServiceApiConstants;
import org.apache.fineract.selfservice.registration.data.SelfServiceForgotPasswordDataValidator;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserRepository;
import org.apache.fineract.useradministration.domain.PasswordValidationPolicyRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lets an authenticated self-service user change their own password ({@code PUT /v1/self/user}).
 *
 * <p>The password is changed on the self-service user itself ({@code m_appselfservice_user}), the
 * same table the login reads and the forgot-password flow writes. It must never be routed through
 * the Fineract-core user API: that API looks the id up in the back-office user table ({@code
 * m_appuser}), which is a different table with its own ids.
 */
@Component
@RequiredArgsConstructor
public class SelfUserPasswordChangeService {

  static final String RESOURCE_NAME = "selfservice.user";

  private static final Set<String> SUPPORTED_PARAMETERS =
      Set.of(
          SelfServiceApiConstants.passwordParamName,
          SelfServiceApiConstants.repeatPasswordParamName);
  private static final Gson GSON = new Gson();

  private final FromJsonHelper fromApiJsonHelper;
  private final AppSelfServiceUserRepository appSelfServiceUserRepository;
  private final PlatformPasswordEncoder platformPasswordEncoder;
  private final PasswordValidationPolicyRepository passwordValidationPolicyRepository;
  private final SelfServiceForgotPasswordDataValidator passwordPolicyValidator;
  private final SelfServiceAuthenticationTokenService authenticationTokenService;

  /**
   * Changes the password and revokes every session in one transaction.
   *
   * <p>This is the secure default for callers that do not need to honour the tenant's
   * invalidate-sessions setting. The HTTP endpoint uses {@link #changePassword(AppSelfServiceUser,
   * String, boolean)} so it can pass that setting explicitly.
   */
  @Transactional
  public String changePassword(final AppSelfServiceUser authenticatedUser, final String json) {
    return changePassword(authenticatedUser, json, true);
  }

  /**
   * Validates the request and changes the password of {@code authenticatedUser}.
   *
   * @param invalidateSessions when {@code true}, every access and refresh token of the user is
   *     revoked in the same transaction as the password update
   * @return the response body: {@code {"officeId", "resourceId", "changes": {"password": true}}}
   *     (the password and its hash are never returned)
   */
  @Transactional
  public String changePassword(
      final AppSelfServiceUser authenticatedUser,
      final String json,
      final boolean invalidateSessions) {
    final String password = validateRequest(json);

    // The authenticated user may be detached: always change the persisted row. Take the same
    // pessimistic user lock as login/refresh/revocation before mutating the password. This both
    // serializes concurrent changes and makes a login that already verified the old password see
    // the new hash and refuse to issue tokens afterwards.
    final AppSelfServiceUser user =
        appSelfServiceUserRepository.findByIdForUpdate(authenticatedUser.getId()).orElseThrow();

    user.updatePassword(password);
    final String encodedPassword = platformPasswordEncoder.encode(user);
    user.updatePassword(encodedPassword);
    user.updatePasswordResetRequired(false);
    appSelfServiceUserRepository.saveAndFlush(user);

    if (invalidateSessions) {
      // Join the password update's transaction and re-use the user lock taken above. The new hash
      // and the token deletion therefore commit atomically. A refresh waiting for the lock either
      // runs before this change (and its fresh tokens are deleted here) or after it (and its
      // refresh token is already gone, so deleteValidToken finds nothing). There is no committed
      // password change while an old refresh token can still mint a working session.
      authenticationTokenService.invalidateAllForUser(user.getId());
    }

    final Map<String, Object> response = new LinkedHashMap<>();
    response.put("officeId", user.getOffice().getId());
    response.put("resourceId", user.getId());
    response.put("changes", Map.of(SelfServiceApiConstants.passwordParamName, true));
    return GSON.toJson(response);
  }

  /**
   * Checks that the body is well formed and that the new password satisfies the active password
   * policy, and returns the new password. Public so a caller can reject a bad request before it
   * spends a one-time step-up token.
   */
  public String validateRequest(final String json) {
    if (StringUtils.isBlank(json)) {
      throw new InvalidJsonException();
    }
    final Type typeOfMap = new TypeToken<Map<String, Object>>() {}.getType();
    fromApiJsonHelper.checkForUnsupportedParameters(typeOfMap, json, SUPPORTED_PARAMETERS);

    final JsonElement element = fromApiJsonHelper.parse(json);
    final String password =
        fromApiJsonHelper.extractStringNamed(SelfServiceApiConstants.passwordParamName, element);
    final String repeatPassword =
        fromApiJsonHelper.extractStringNamed(
            SelfServiceApiConstants.repeatPasswordParamName, element);

    final List<ApiParameterError> errors = new ArrayList<>();
    final DataValidatorBuilder validator = new DataValidatorBuilder(errors).resource(RESOURCE_NAME);
    validator
        .reset()
        .parameter(SelfServiceApiConstants.passwordParamName)
        .value(password)
        .notBlank();
    validator
        .reset()
        .parameter(SelfServiceApiConstants.repeatPasswordParamName)
        .value(repeatPassword)
        .notBlank();
    if (StringUtils.isNotBlank(password)
        && StringUtils.isNotBlank(repeatPassword)
        && !password.equals(repeatPassword)) {
      validator
          .reset()
          .parameter(SelfServiceApiConstants.repeatPasswordParamName)
          .failWithCode("do.not.match", "The two passwords do not match.");
    }
    if (!errors.isEmpty()) {
      throw new PlatformApiDataValidationException(errors);
    }
    passwordPolicyValidator.validatePasswordAgainstPolicy(
        password, passwordValidationPolicyRepository.findActivePasswordValidationPolicy());
    return password;
  }
}
