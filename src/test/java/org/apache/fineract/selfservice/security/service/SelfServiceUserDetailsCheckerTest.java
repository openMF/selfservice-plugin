/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.security.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.apache.fineract.selfservice.security.exception.SelfServiceDisabledException;
import org.apache.fineract.selfservice.security.exception.SelfServiceLockedException;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AccountExpiredException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsChecker;

class SelfServiceUserDetailsCheckerTest {

  @Test
  void preAuthenticationChecker_skipsLockedExpiredAndDisabledChecks() {
    UserDetailsChecker delegate = mock(UserDetailsChecker.class);
    AppSelfServiceUser user = mockUser(false, false, false);
    SelfServiceUserDetailsChecker checker =
        new SelfServiceUserDetailsChecker(delegate, false, false);

    assertDoesNotThrow(() -> checker.check(user));
  }

  @Test
  void preAuthenticationChecker_suppressesDelegateStatusExceptions() {
    UserDetailsChecker delegate = mock(UserDetailsChecker.class);
    AppSelfServiceUser user = mockUser(true, true, true);
    SelfServiceUserDetailsChecker checker =
        new SelfServiceUserDetailsChecker(delegate, false, false);

    doThrow(new LockedException("locked")).when(delegate).check(user);
    assertDoesNotThrow(() -> checker.check(user));

    doThrow(new AccountExpiredException("expired")).when(delegate).check(user);
    assertDoesNotThrow(() -> checker.check(user));

    doThrow(new DisabledException("disabled")).when(delegate).check(user);
    assertDoesNotThrow(() -> checker.check(user));
  }

  @Test
  void postAuthenticationChecker_throwsSelfServiceLockedException_whenAccountLocked() {
    AppSelfServiceUser user = mockUser(true, false, true);
    SelfServiceUserDetailsChecker checker = new SelfServiceUserDetailsChecker(null, true, true);

    assertThrows(SelfServiceLockedException.class, () -> checker.check(user));
  }

  @Test
  void postAuthenticationChecker_throwsAccountExpiredException_whenAccountExpired() {
    AppSelfServiceUser user = mockUser(true, true, false);
    SelfServiceUserDetailsChecker checker = new SelfServiceUserDetailsChecker(null, true, true);

    assertThrows(AccountExpiredException.class, () -> checker.check(user));
  }

  @Test
  void postAuthenticationChecker_throwsSelfServiceDisabledException_whenDisabledOnly() {
    AppSelfServiceUser user = mockUser(false, true, true);
    SelfServiceUserDetailsChecker checker = new SelfServiceUserDetailsChecker(null, true, true);

    assertThrows(SelfServiceDisabledException.class, () -> checker.check(user));
  }

  @Test
  void postAuthenticationChecker_translatesDelegateLockedAndDisabledExceptions() {
    UserDetailsChecker delegate = mock(UserDetailsChecker.class);
    AppSelfServiceUser user = mockUser(true, true, true);
    SelfServiceUserDetailsChecker checker = new SelfServiceUserDetailsChecker(delegate, true, true);

    doThrow(new LockedException("locked")).when(delegate).check(user);
    assertThrows(SelfServiceLockedException.class, () -> checker.check(user));

    doThrow(new AccountExpiredException("expired")).when(delegate).check(user);
    assertThrows(AccountExpiredException.class, () -> checker.check(user));

    doThrow(new DisabledException("disabled")).when(delegate).check(user);
    assertThrows(SelfServiceDisabledException.class, () -> checker.check(user));
  }

  @Test
  void postAuthenticationChecker_throwsStandardExceptions_forNonAppSelfServiceUser() {
    UserDetails user = mock(UserDetails.class);
    when(user.isAccountNonLocked()).thenReturn(false);
    SelfServiceUserDetailsChecker checker = new SelfServiceUserDetailsChecker(null, true, true);

    assertThrows(LockedException.class, () -> checker.check(user));
  }

  private AppSelfServiceUser mockUser(
      boolean enabled, boolean accountNonLocked, boolean accountNonExpired) {
    AppSelfServiceUser user = mock(AppSelfServiceUser.class);
    when(user.isEnabled()).thenReturn(enabled);
    when(user.isAccountNonLocked()).thenReturn(accountNonLocked);
    when(user.isAccountNonExpired()).thenReturn(accountNonExpired);
    return user;
  }
}
