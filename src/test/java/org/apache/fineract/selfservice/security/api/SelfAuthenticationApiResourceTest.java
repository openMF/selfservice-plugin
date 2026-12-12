/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.security.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.fineract.infrastructure.core.exception.InvalidJsonException;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.serialization.ToApiJsonSerializer;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.onboarding.domain.OnboardingProgressData;
import org.apache.fineract.onboarding.service.SelfServiceOnboardingStepService;
import org.apache.fineract.organisation.office.domain.Office;
import org.apache.fineract.selfservice.client.service.SelfServiceClientReadPlatformService;
import org.apache.fineract.selfservice.kyc.service.KycFeatureStatusReadService;
import org.apache.fineract.selfservice.notification.SelfServiceNotificationEvent;
import org.apache.fineract.selfservice.notification.util.NotificationDeliveryModeUtil;
import org.apache.fineract.selfservice.security.data.SelfServiceAuthenticatedUserData;
import org.apache.fineract.selfservice.security.exception.SelfServiceDisabledException;
import org.apache.fineract.selfservice.security.exception.SelfServicePasswordResetRequiredException;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.security.service.SelfServiceAuthenticationTokenService;
import org.apache.fineract.selfservice.security.service.SelfServiceAuthenticationTokenService.TokenPair;
import org.apache.fineract.selfservice.security.service.SelfServiceDeviceFingerprintService;
import org.apache.fineract.selfservice.security.service.SelfServiceOfficeAddressReadService;
import org.apache.fineract.selfservice.useradministration.data.AppSelfServiceUserData;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserRepository;
import org.apache.fineract.useradministration.domain.Role;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.env.Environment;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unchecked")
class SelfAuthenticationApiResourceTest {

  @Mock private DaoAuthenticationProvider daoAuthenticationProvider;
  @Mock private ToApiJsonSerializer<AppSelfServiceUserData> toApiJsonSerializer;
  @Mock private PlatformSelfServiceSecurityContext securityContext;
  @Mock private SelfServiceClientReadPlatformService clientReadPlatformService;
  @Mock private ApplicationEventPublisher applicationEventPublisher;
  @Mock private Environment environment;
  @Mock private HttpServletRequest httpServletRequest;
  @Mock private AppSelfServiceUserRepository appUserRepository;
  @Mock private KycFeatureStatusReadService kycFeatureStatusReadService;
  @Mock private SelfServiceOfficeAddressReadService officeAddressReadPlatformService;
  @Mock private SelfServiceAuthenticationTokenService selfServiceAuthenticationTokenService;
  @Mock private NotificationDeliveryModeUtil notificationDeliveryModeUtil;
  @Mock private TransactionDateUtil transactionDateUtil;
  @Mock private SelfServiceDeviceFingerprintService deviceFingerprintService;
  @Mock private SelfServiceOnboardingStepService onboardingStepService;

  private SelfAuthenticationApiResource resource;

  @BeforeEach
  void setUp() {
    TokenPair mockTokens = new TokenPair("mock-access-token-123", "mock-refresh-token-456");
    lenient()
        .when(selfServiceAuthenticationTokenService.generateTokensForAuthenticatedUser(any()))
        .thenReturn(mockTokens);

    lenient()
        .when(transactionDateUtil.getCurrentTenantLocalDateTime())
        .thenReturn(LocalDateTime.of(2026, 1, 2, 10, 0, 0));
    lenient().when(deviceFingerprintService.isKnownDevice(any(), any())).thenReturn(true);
    lenient()
        .when(deviceFingerprintService.registerOrTouch(any(), any(), any(Boolean.class)))
        .thenReturn(null);

    resource =
        new SelfAuthenticationApiResource(
            daoAuthenticationProvider,
            toApiJsonSerializer,
            securityContext,
            clientReadPlatformService,
            applicationEventPublisher,
            environment,
            appUserRepository,
            kycFeatureStatusReadService,
            officeAddressReadPlatformService,
            selfServiceAuthenticationTokenService,
            notificationDeliveryModeUtil,
            transactionDateUtil,
            deviceFingerprintService,
            onboardingStepService);
  }

  @AfterEach
  void clearSecurityContext() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void authenticate_missingBody_throwsInvalidJsonException() {
    assertThrows(
        InvalidJsonException.class, () -> resource.authenticate(null, true, httpServletRequest));
    assertThrows(
        InvalidJsonException.class, () -> resource.authenticate("", true, httpServletRequest));
    assertThrows(
        InvalidJsonException.class, () -> resource.authenticate("null", true, httpServletRequest));
  }

  @Test
  void refreshToken_decodesTheTokenAsLoginGivesIt() {
    String fromLogin =
        Base64.getEncoder().encodeToString("raw-refresh".getBytes(StandardCharsets.UTF_8));
    when(selfServiceAuthenticationTokenService.refreshTokens("raw-refresh"))
        .thenReturn(new TokenPair("new-access", "new-refresh"));

    resource.refreshToken("{\"refreshToken\":\"" + fromLogin + "\"}");

    verify(selfServiceAuthenticationTokenService).refreshTokens("raw-refresh");
  }

  @Test
  void refreshToken_keepsAPlainToken() {
    String plain = "2f1c8a4e-6b1d-4c2a-9f3e-7d5b0a1c9e88";
    when(selfServiceAuthenticationTokenService.refreshTokens(plain))
        .thenReturn(new TokenPair("new-access", "new-refresh"));

    resource.refreshToken("{\"refreshToken\":\"" + plain + "\"}");

    verify(selfServiceAuthenticationTokenService).refreshTokens(plain);
  }

  @Test
  void refreshToken_missingToken_throwsValidationError() {
    for (String body : new String[] {null, "", "{}", "{\"refreshToken\":\"  \"}"}) {
      PlatformApiDataValidationException error =
          assertThrows(PlatformApiDataValidationException.class, () -> resource.refreshToken(body));
      assertEquals("refreshToken", error.getErrors().get(0).getParameterName());
    }
    verify(selfServiceAuthenticationTokenService, never()).refreshTokens(any());
  }

  @Test
  void authenticate_blankUsername_throwsValidationErrorOnUsername() {
    PlatformApiDataValidationException error =
        assertThrows(
            PlatformApiDataValidationException.class,
            () ->
                resource.authenticate(
                    "{\"username\":\"\",\"password\":\"secret\"}", true, httpServletRequest));
    assertEquals(1, error.getErrors().size());
    assertEquals("username", error.getErrors().get(0).getParameterName());
  }

  @Test
  void authenticate_blankPassword_throwsValidationErrorOnPassword() {
    PlatformApiDataValidationException error =
        assertThrows(
            PlatformApiDataValidationException.class,
            () ->
                resource.authenticate(
                    "{\"username\":\"user\",\"password\":\"\"}", true, httpServletRequest));
    assertEquals(1, error.getErrors().size());
    assertEquals("password", error.getErrors().get(0).getParameterName());
  }

  @Test
  void authenticate_blankUsernameAndPassword_reportsBothFields() {
    PlatformApiDataValidationException error =
        assertThrows(
            PlatformApiDataValidationException.class,
            () ->
                resource.authenticate(
                    "{\"username\":\"\",\"password\":\"\"}", true, httpServletRequest));
    assertEquals(2, error.getErrors().size());
    assertEquals("username", error.getErrors().get(0).getParameterName());
    assertEquals("password", error.getErrors().get(1).getParameterName());
  }

  @Test
  void authenticate_withoutClientList_stillUsesTheClientForKycAndCountry() {
    String requestBody = "{\"username\":\"admin\", \"password\":\"pass\"}";

    Authentication auth = mock(Authentication.class);
    when(auth.isAuthenticated()).thenReturn(true);

    AppSelfServiceUser principal = mock(AppSelfServiceUser.class);
    Office office = mock(Office.class);
    when(principal.getOffice()).thenReturn(office);
    when(office.getId()).thenReturn(1L);
    when(office.getName()).thenReturn("Head Office");
    when(principal.getId()).thenReturn(100L);
    when(principal.getRoles()).thenReturn(Set.of(mock(Role.class)));
    when(auth.getPrincipal()).thenReturn(principal);
    when(auth.getAuthorities()).thenReturn(Collections.emptyList());

    when(daoAuthenticationProvider.authenticate(any(UsernamePasswordAuthenticationToken.class)))
        .thenReturn(auth);
    when(securityContext.doesPasswordHasToBeRenewed(principal)).thenReturn(false);
    when(toApiJsonSerializer.serialize(any())).thenReturn("{}");
    lenient()
        .when(clientReadPlatformService.retrieveSelfServiceUserClients(100L))
        .thenReturn(List.of(7L));
    lenient()
        .when(officeAddressReadPlatformService.retrieveOfficeCountryByClientId(7L))
        .thenReturn("US");

    resource.authenticate(requestBody, false, httpServletRequest);

    verify(kycFeatureStatusReadService)
        .getKycFeatureStatusOrOnboardingFallback(eq(7L), anyBoolean(), anyBoolean());
    ArgumentCaptor<SelfServiceAuthenticatedUserData> captor =
        ArgumentCaptor.forClass(SelfServiceAuthenticatedUserData.class);
    verify(toApiJsonSerializer).serialize(captor.capture());
    assertEquals("US", captor.getValue().getCountry());
    assertNull(captor.getValue().getClients());
  }

  @Test
  void authenticate_returnsUserDataOnSuccess() {
    String requestBody = "{\"username\":\"admin\", \"password\":\"pass\"}";

    Authentication auth = mock(Authentication.class);
    when(auth.isAuthenticated()).thenReturn(true);

    AppSelfServiceUser principal = mock(AppSelfServiceUser.class);
    Office office = mock(Office.class);
    when(principal.getOffice()).thenReturn(office);
    when(office.getId()).thenReturn(1L);
    when(office.getName()).thenReturn("Head Office");
    when(principal.getId()).thenReturn(100L);
    when(principal.getRoles()).thenReturn(Set.of(mock(Role.class)));
    when(auth.getPrincipal()).thenReturn(principal);
    when(auth.getAuthorities()).thenReturn(Collections.emptyList());

    when(daoAuthenticationProvider.authenticate(any(UsernamePasswordAuthenticationToken.class)))
        .thenReturn(auth);
    when(securityContext.doesPasswordHasToBeRenewed(principal)).thenReturn(false);
    when(toApiJsonSerializer.serialize(any())).thenReturn("{}");
    when(clientReadPlatformService.retrieveSelfServiceUserClients(any()))
        .thenReturn(Collections.emptyList());
    when(officeAddressReadPlatformService.retrieveOfficeCountryByClientId(any())).thenReturn("US");

    String result = resource.authenticate(requestBody, true, httpServletRequest);
    assertNotNull(result);
    org.mockito.Mockito.verify(applicationEventPublisher)
        .publishEvent(any(SelfServiceNotificationEvent.class));
  }

  @Test
  void authenticate_throwsPasswordResetExceptionWhenResetRequired() {
    String requestBody = "{\"username\":\"admin\", \"password\":\"pass\"}";

    Authentication auth = mock(Authentication.class);
    when(auth.isAuthenticated()).thenReturn(true);

    AppSelfServiceUser principal = mock(AppSelfServiceUser.class);
    Office office = mock(Office.class);
    when(principal.getOffice()).thenReturn(office);
    when(principal.getId()).thenReturn(100L);
    when(principal.getRoles()).thenReturn(Set.of(mock(Role.class)));
    when(auth.getPrincipal()).thenReturn(principal);
    when(auth.getAuthorities()).thenReturn(Collections.emptyList());

    when(daoAuthenticationProvider.authenticate(any(UsernamePasswordAuthenticationToken.class)))
        .thenReturn(auth);
    when(securityContext.doesPasswordHasToBeRenewed(principal)).thenReturn(true);

    assertThrows(
        SelfServicePasswordResetRequiredException.class,
        () -> resource.authenticate(requestBody, true, httpServletRequest));
    verifyNoInteractions(applicationEventPublisher);
  }

  @Test
  void authenticate_disabledUserWithWrongPassword_throwsBadCredentials() {
    String requestBody = "{\"username\":\"disabledUser\", \"password\":\"wrongPass\"}";

    AppSelfServiceUser disabledUser = mock(AppSelfServiceUser.class);
    lenient().when(disabledUser.isEnabled()).thenReturn(false);
    when(appUserRepository.findAppSelfServiceUserByName("disabledUser")).thenReturn(disabledUser);

    when(daoAuthenticationProvider.authenticate(any(UsernamePasswordAuthenticationToken.class)))
        .thenThrow(new BadCredentialsException("Bad credentials"));

    assertThrows(
        BadCredentialsException.class,
        () -> resource.authenticate(requestBody, true, httpServletRequest));

    verify(applicationEventPublisher).publishEvent(any(SelfServiceNotificationEvent.class));
    verifyNoInteractions(toApiJsonSerializer);
    verify(onboardingStepService, never()).getOrInitProgress(any());
  }

  @Test
  void authenticate_disabledUserWithCorrectPassword_returnsOnboardingState() {
    String requestBody = "{\"username\":\"disabledUser\", \"password\":\"correctPass\"}";

    AppSelfServiceUser disabledUser = mock(AppSelfServiceUser.class);
    when(disabledUser.getId()).thenReturn(200L);

    OnboardingProgressData mockProgress = mock(OnboardingProgressData.class);
    when(onboardingStepService.getOrInitProgress(200L)).thenReturn(mockProgress);

    when(daoAuthenticationProvider.authenticate(any(UsernamePasswordAuthenticationToken.class)))
        .thenThrow(new SelfServiceDisabledException("User account is disabled", disabledUser));
    when(toApiJsonSerializer.serialize(any())).thenReturn("{\"authenticated\":false}");

    String result = resource.authenticate(requestBody, true, httpServletRequest);
    assertNotNull(result);
    assertEquals("{\"authenticated\":false}", result);
    verify(applicationEventPublisher).publishEvent(any(SelfServiceNotificationEvent.class));

    ArgumentCaptor<SelfServiceAuthenticatedUserData> captor =
        ArgumentCaptor.forClass(SelfServiceAuthenticatedUserData.class);
    verify(toApiJsonSerializer).serialize(captor.capture());
    SelfServiceAuthenticatedUserData captured = captor.getValue();
    assertEquals("disabledUser", captured.getUsername());
    assertEquals(200L, captured.getUserId());
    assertFalse(captured.isAuthenticated());
    assertEquals(mockProgress, captured.getOnboarding());
  }

  @Test
  void authenticate_propagatesAStaleAuthenticationRejectionAndIssuesNoSession() {
    String requestBody = "{\"username\":\"admin\", \"password\":\"pass\"}";

    Authentication auth = mock(Authentication.class);
    when(auth.isAuthenticated()).thenReturn(true);

    AppSelfServiceUser principal = mock(AppSelfServiceUser.class);
    when(auth.getPrincipal()).thenReturn(principal);
    when(auth.getAuthorities()).thenReturn(Collections.emptyList());

    when(daoAuthenticationProvider.authenticate(any(UsernamePasswordAuthenticationToken.class)))
        .thenReturn(auth);
    when(selfServiceAuthenticationTokenService.generateTokensForAuthenticatedUser(principal))
        .thenThrow(new BadCredentialsException("Password changed after authentication"));

    assertThrows(
        BadCredentialsException.class,
        () -> resource.authenticate(requestBody, true, httpServletRequest));

    verifyNoInteractions(applicationEventPublisher);
  }

  @Test
  void logout_authenticatedPrincipal_revokesAllTokensByPrincipalUserIdAndPublishesEvent() {
    authenticatedPrincipal(100L);
    when(toApiJsonSerializer.serialize(any()))
        .thenReturn("{\"status\":\"success\",\"message\":\"Logged out successfully\"}");

    String response = resource.logout(httpServletRequest);

    assertEquals("{\"status\":\"success\",\"message\":\"Logged out successfully\"}", response);
    verify(selfServiceAuthenticationTokenService).invalidateAllForUser(100L);
    verify(selfServiceAuthenticationTokenService, never()).invalidateToken(any());
    verify(selfServiceAuthenticationTokenService, never()).getUserIdFromToken(any());
    verify(selfServiceAuthenticationTokenService, never())
        .getUserIdFromAccessTokenAllowingExpired(any());
    // The owner comes from the authenticated principal, never from the access-token row.
    verifyNoInteractions(appUserRepository);
    ArgumentCaptor<SelfServiceNotificationEvent> eventCaptor =
        ArgumentCaptor.forClass(SelfServiceNotificationEvent.class);
    verify(applicationEventPublisher).publishEvent(eventCaptor.capture());
    assertEquals(SelfServiceNotificationEvent.Type.LOGOUT, eventCaptor.getValue().getType());
    assertEquals(100L, eventCaptor.getValue().getUserId());
    assertEquals("jdoe", eventCaptor.getValue().getUsername());

    ArgumentCaptor<Map<String, String>> payloadCaptor = ArgumentCaptor.forClass(Map.class);
    verify(toApiJsonSerializer).serialize(payloadCaptor.capture());
    assertEquals("success", payloadCaptor.getValue().get("status"));
    assertEquals("Logged out successfully", payloadCaptor.getValue().get("message"));
  }

  @Test
  void logout_accessTokenRowAlreadyDeleted_stillRevokesAllTokensForPrincipal() {
    // A concurrent refresh committed a replacement pair and deleted the presented access-token row
    // before logout ran. The principal established at authentication still owns userId 100.
    authenticatedPrincipal(100L);
    when(toApiJsonSerializer.serialize(any()))
        .thenReturn("{\"status\":\"success\",\"message\":\"Logged out successfully\"}");

    String response = resource.logout(httpServletRequest);

    assertEquals("{\"status\":\"success\",\"message\":\"Logged out successfully\"}", response);
    verify(selfServiceAuthenticationTokenService).invalidateAllForUser(100L);
    verify(selfServiceAuthenticationTokenService, never()).invalidateToken(any());
    verify(selfServiceAuthenticationTokenService, never()).getUserIdFromToken(any());
    verify(selfServiceAuthenticationTokenService, never())
        .getUserIdFromAccessTokenAllowingExpired(any());
    verifyNoInteractions(appUserRepository);
    verify(applicationEventPublisher).publishEvent(any(SelfServiceNotificationEvent.class));
  }

  @Test
  void logout_replacementPairIssuedBeforeLogout_isRevokedByPrincipalUserId() {
    // Refresh finished first and issued new tokens for user 100 while the old access-token row is
    // already gone. Logout must revoke by the principal's user id, which covers the replacement
    // access and refresh pair.
    authenticatedPrincipal(100L);
    when(toApiJsonSerializer.serialize(any()))
        .thenReturn("{\"status\":\"success\",\"message\":\"Logged out successfully\"}");

    resource.logout(httpServletRequest);

    verify(selfServiceAuthenticationTokenService).invalidateAllForUser(100L);
    verify(selfServiceAuthenticationTokenService, never()).invalidateToken(any());
    verify(selfServiceAuthenticationTokenService, never()).getUserIdFromToken(any());
    verify(selfServiceAuthenticationTokenService, never())
        .getUserIdFromAccessTokenAllowingExpired(any());
  }

  @Test
  void logout_expiredAccessTokenPrincipal_stillRevokesAndPublishes() {
    // The logout-only provider accepts an expired access token and still sets the user principal.
    // Revocation must not depend on the token row being valid.
    authenticatedPrincipal(100L);
    when(toApiJsonSerializer.serialize(any()))
        .thenReturn("{\"status\":\"success\",\"message\":\"Logged out successfully\"}");

    String response = resource.logout(httpServletRequest);

    assertEquals("{\"status\":\"success\",\"message\":\"Logged out successfully\"}", response);
    verify(selfServiceAuthenticationTokenService).invalidateAllForUser(100L);
    verify(selfServiceAuthenticationTokenService, never()).invalidateToken(any());
    verify(selfServiceAuthenticationTokenService, never()).getUserIdFromToken(any());
    verify(selfServiceAuthenticationTokenService, never())
        .getUserIdFromAccessTokenAllowingExpired(any());
    verify(applicationEventPublisher).publishEvent(any(SelfServiceNotificationEvent.class));
  }

  @Test
  void logout_withoutAuthenticatedPrincipal_skipsRevocationAndNotification() {
    when(toApiJsonSerializer.serialize(any()))
        .thenReturn("{\"status\":\"success\",\"message\":\"Logged out successfully\"}");

    String response = resource.logout(httpServletRequest);

    assertEquals("{\"status\":\"success\",\"message\":\"Logged out successfully\"}", response);
    verifyNoInteractions(selfServiceAuthenticationTokenService, applicationEventPublisher);
  }

  @Test
  void logout_nonSelfServiceOrUnauthenticatedPrincipal_skipsRevocationAndNotification() {
    when(toApiJsonSerializer.serialize(any()))
        .thenReturn("{\"status\":\"success\",\"message\":\"Logged out successfully\"}");

    SecurityContextHolder.getContext()
        .setAuthentication(new UsernamePasswordAuthenticationToken(new Object(), "n/a"));
    assertEquals(
        "{\"status\":\"success\",\"message\":\"Logged out successfully\"}",
        resource.logout(httpServletRequest));

    UsernamePasswordAuthenticationToken unauthenticated =
        new UsernamePasswordAuthenticationToken(
            mock(AppSelfServiceUser.class), "n/a", Collections.emptyList());
    unauthenticated.setAuthenticated(false);
    SecurityContextHolder.getContext().setAuthentication(unauthenticated);
    assertEquals(
        "{\"status\":\"success\",\"message\":\"Logged out successfully\"}",
        resource.logout(httpServletRequest));

    verifyNoInteractions(selfServiceAuthenticationTokenService, applicationEventPublisher);
  }

  private AppSelfServiceUser authenticatedPrincipal(Long userId) {
    AppSelfServiceUser user = mock(AppSelfServiceUser.class);
    when(user.getId()).thenReturn(userId);
    when(user.getUsername()).thenReturn("jdoe");
    when(user.getFirstname()).thenReturn("Jane");
    when(user.getLastname()).thenReturn("Doe");
    when(user.getEmail()).thenReturn("jdoe@example.com");
    SecurityContextHolder.getContext()
        .setAuthentication(
            new UsernamePasswordAuthenticationToken(user, "n/a", Collections.emptyList()));
    return user;
  }
}
