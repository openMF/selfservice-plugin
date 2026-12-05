/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.security;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.apache.fineract.infrastructure.security.service.PlatformUserDetailsChecker;
import org.apache.fineract.infrastructure.security.service.TenantAwareJpaPlatformUserDetailsService;
import org.apache.fineract.selfservice.security.exception.SelfServiceDisabledException;
import org.apache.fineract.selfservice.security.exception.SelfServiceLockedException;
import org.apache.fineract.selfservice.security.service.SelfServiceAuthenticationTokenService;
import org.apache.fineract.selfservice.security.service.TenantAwareJpaPlatformSelfServiceUserDetailsService;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationContext;
import org.springframework.security.authentication.AccountExpiredException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.CredentialsExpiredException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = SelfServiceSecurityTestConfig.class)
@TestPropertySource("classpath:application-test.properties")
@WebAppConfiguration
class SelfServiceSecurityWiringTest {

  @MockitoBean private SelfServiceAuthenticationTokenService selfServiceAuthenticationTokenService;

  @Autowired private ApplicationContext ctx;

  @Qualifier("selfServiceAuthenticationProvider") @Autowired
  private DaoAuthenticationProvider selfServiceProvider;

  @Autowired
  private TenantAwareJpaPlatformSelfServiceUserDetailsService selfServiceUserDetailsService;

  @Autowired private PlatformUserDetailsChecker platformUserDetailsChecker;

  @Test
  void selfServiceAuthProvider_usesSelfServiceUserDetailsService() {
    UserDetailsService uds =
        (UserDetailsService)
            ReflectionTestUtils.getField(selfServiceProvider, "userDetailsService");
    assertInstanceOf(TenantAwareJpaPlatformSelfServiceUserDetailsService.class, uds);
  }

  @Test
  void selfServiceAuthProvider_isDistinctFromCoreProvider() {
    DaoAuthenticationProvider coreProvider =
        ctx.getBean("customAuthenticationProvider", DaoAuthenticationProvider.class);
    assertNotSame(coreProvider, selfServiceProvider);
  }

  @Test
  void coreAuthProvider_usesCoreUserDetailsService() {
    DaoAuthenticationProvider coreProvider =
        ctx.getBean("customAuthenticationProvider", DaoAuthenticationProvider.class);
    UserDetailsService uds =
        (UserDetailsService) ReflectionTestUtils.getField(coreProvider, "userDetailsService");
    assertInstanceOf(TenantAwareJpaPlatformUserDetailsService.class, uds);
  }

  @Test
  void selfServiceEntryPoint_exists() {
    assertNotNull(ctx.getBean("selfServiceBasicAuthenticationEntryPoint"));
  }

  @Test
  void selfServiceFilterChain_exists() {
    assertNotNull(ctx.getBean("selfServiceSecurityFilterChain"));
  }

  @Test
  void authResourceConstructor_hasQualifierAnnotation() throws NoSuchMethodException {
    java.lang.reflect.Constructor<?> ctor =
        org.apache.fineract.selfservice.security.api.SelfAuthenticationApiResource.class
            .getDeclaredConstructors()[0];
    java.lang.annotation.Annotation[][] paramAnnotations = ctor.getParameterAnnotations();
    boolean found = false;
    for (java.lang.annotation.Annotation ann : paramAnnotations[0]) {
      if (ann instanceof Qualifier q) {
        org.junit.jupiter.api.Assertions.assertEquals(
            "selfServiceAuthenticationProvider", q.value());
        found = true;
      }
    }
    org.junit.jupiter.api.Assertions.assertTrue(
        found,
        "@Qualifier annotation missing on constructor parameter. Check lombok.config has:"
            + " lombok.copyableAnnotations +="
            + " org.springframework.beans.factory.annotation.Qualifier");
  }

  @Test
  void
      selfServiceAuthProvider_disabledAccount_withIncorrectPassword_throwsBadCredentialsException() {
    stubUser("disabledUser", false, true, true);

    assertThrows(
        BadCredentialsException.class,
        () ->
            selfServiceProvider.authenticate(
                new UsernamePasswordAuthenticationToken("disabledUser", "wrongPass")));
  }

  @Test
  void
      selfServiceAuthProvider_disabledAccount_withCorrectPassword_throwsSelfServiceDisabledException() {
    stubUser("disabledUser", false, true, true);

    assertThrows(
        SelfServiceDisabledException.class,
        () ->
            selfServiceProvider.authenticate(
                new UsernamePasswordAuthenticationToken("disabledUser", "correctPass")));
  }

  @Test
  void selfServiceAuthProvider_lockedAccount_withIncorrectPassword_throwsBadCredentialsException() {
    stubUser("lockedUser", true, false, true);

    assertThrows(
        BadCredentialsException.class,
        () ->
            selfServiceProvider.authenticate(
                new UsernamePasswordAuthenticationToken("lockedUser", "wrongPass")));
  }

  @Test
  void
      selfServiceAuthProvider_lockedAccount_withCorrectPassword_throwsSelfServiceLockedException() {
    stubUser("lockedUser", true, false, true);

    assertThrows(
        SelfServiceLockedException.class,
        () ->
            selfServiceProvider.authenticate(
                new UsernamePasswordAuthenticationToken("lockedUser", "correctPass")));
  }

  @Test
  void
      selfServiceAuthProvider_expiredAccount_withIncorrectPassword_throwsBadCredentialsException() {
    stubUser("expiredUser", true, true, false);

    assertThrows(
        BadCredentialsException.class,
        () ->
            selfServiceProvider.authenticate(
                new UsernamePasswordAuthenticationToken("expiredUser", "wrongPass")));
  }

  @Test
  void selfServiceAuthProvider_expiredAccount_withCorrectPassword_throwsAccountExpiredException() {
    stubUser("expiredUser", true, true, false);

    assertThrows(
        AccountExpiredException.class,
        () ->
            selfServiceProvider.authenticate(
                new UsernamePasswordAuthenticationToken("expiredUser", "correctPass")));
  }

  @Test
  void
      selfServiceAuthProvider_expiredCredentials_withIncorrectPassword_throwsBadCredentialsException() {
    AppSelfServiceUser user = stubUser("expiredCredUser", false, true, true, false);
    doCallRealMethod().when(platformUserDetailsChecker).check(user);

    assertThrows(
        BadCredentialsException.class,
        () ->
            selfServiceProvider.authenticate(
                new UsernamePasswordAuthenticationToken("expiredCredUser", "wrongPass")));
    verify(platformUserDetailsChecker, never()).check(user);
  }

  @Test
  void
      selfServiceAuthProvider_expiredCredentials_withCorrectPassword_throwsCredentialsExpiredException() {
    AppSelfServiceUser user = stubUser("expiredCredUser", false, true, true, false);
    doCallRealMethod().when(platformUserDetailsChecker).check(user);

    assertThrows(
        CredentialsExpiredException.class,
        () ->
            selfServiceProvider.authenticate(
                new UsernamePasswordAuthenticationToken("expiredCredUser", "correctPass")));
    verify(platformUserDetailsChecker).check(user);
  }

  private AppSelfServiceUser stubUser(
      String username, boolean enabled, boolean accountNonLocked, boolean accountNonExpired) {
    return stubUser(username, enabled, accountNonLocked, accountNonExpired, true);
  }

  private AppSelfServiceUser stubUser(
      String username,
      boolean enabled,
      boolean accountNonLocked,
      boolean accountNonExpired,
      boolean credentialsNonExpired) {
    AppSelfServiceUser user = mock(AppSelfServiceUser.class);
    when(user.getUsername()).thenReturn(username);
    when(user.getPassword()).thenReturn("{noop}correctPass");
    when(user.isEnabled()).thenReturn(enabled);
    when(user.isAccountNonLocked()).thenReturn(accountNonLocked);
    when(user.isAccountNonExpired()).thenReturn(accountNonExpired);
    when(user.isCredentialsNonExpired()).thenReturn(credentialsNonExpired);
    when(selfServiceUserDetailsService.loadUserByUsername(username)).thenReturn(user);
    return user;
  }
}
