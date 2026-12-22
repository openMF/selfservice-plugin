/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.Map;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionPinPasswordAttempt;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionPinPasswordAttemptRepository;
import org.apache.fineract.selfservice.transactionpin.event.TransactionPinEvent;
import org.apache.fineract.selfservice.transactionpin.exception.TransactionPinException;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

/** MX-807: the account password is asked again before the PIN is set up or changed. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TransactionPinPasswordServiceTest {

  private static final Long USER = 7L;
  private static final String IP = "10.0.0.1";
  private static final LocalDateTime T0 = LocalDateTime.of(2026, 12, 21, 10, 0);

  @Mock private TransactionPinService pinService;
  @Mock private AuthenticationProvider provider;
  @Mock private TransactionPinPasswordAttemptRepository repository;
  @Mock private TransactionPinPasswordAttemptInitializer initializer;
  @Mock private TransactionDateUtil transactionDateUtil;
  @Mock private ApplicationEventPublisher eventPublisher;
  @Mock private AppSelfServiceUser user;

  private TransactionPinPasswordService service;
  private TransactionPinPasswordAttempt attempt;

  @BeforeEach
  void setUp() {
    when(user.getId()).thenReturn(USER);
    when(user.getUsername()).thenReturn("ana");
    when(transactionDateUtil.getCurrentTenantLocalDateTime()).thenReturn(T0);
    when(pinService.requireEnabledAndConfigured()).thenReturn(TransactionPinSettings.defaults());
    attempt = TransactionPinPasswordAttempt.forUser(USER);
    when(repository.findByAppUserIdForUpdate(USER)).thenReturn(java.util.Optional.of(attempt));
    service =
        new TransactionPinPasswordService(
            pinService, provider, repository, initializer, transactionDateUtil, eventPublisher);
  }

  private void passwordIsCorrect() {
    final Authentication ok = org.mockito.Mockito.mock(Authentication.class);
    when(ok.isAuthenticated()).thenReturn(true);
    when(ok.getPrincipal()).thenReturn(user);
    when(provider.authenticate(any())).thenReturn(ok);
  }

  private void passwordIsWrong() {
    when(provider.authenticate(any())).thenThrow(new BadCredentialsException("bad"));
  }

  private static String code(final TransactionPinException e) {
    return e.getErrorCode().substring(TransactionPinException.PIN_PREFIX.length());
  }

  @Test
  void switchedOff_asksForNothing() {
    when(pinService.requireEnabledAndConfigured())
        .thenReturn(
            TransactionPinSettings.fromProperties(Map.of("requirePasswordReauthentication", "false")));

    service.requireIfEnabled(user, null, IP);

    verifyNoInteractions(provider, repository, initializer);
  }

  @Test
  void aMissingPassword_isRefusedBeforeAnythingIsChecked() {
    final TransactionPinException ex =
        assertThrows(TransactionPinException.class, () -> service.requireIfEnabled(user, "", IP));

    assertEquals("password.required", code(ex));
    assertEquals(400, ex.getHttpStatus());
    verifyNoInteractions(provider);
  }

  @Test
  void aCorrectPassword_isCheckedAgainstTheLoginProvider_andClearsTheCount() {
    attempt.registerFailure(T0, 5, 900);
    passwordIsCorrect();

    service.requireIfEnabled(user, "s3cret", IP);

    final ArgumentCaptor<Authentication> auth = ArgumentCaptor.forClass(Authentication.class);
    verify(provider).authenticate(auth.capture());
    assertTrue(auth.getValue() instanceof UsernamePasswordAuthenticationToken);
    assertEquals("ana", auth.getValue().getPrincipal());
    assertEquals("s3cret", auth.getValue().getCredentials());
    assertEquals(0, attempt.getFailedAttempts());
    verify(repository).saveAndFlush(attempt);
    assertEvent(TransactionPinEvent.Type.PASSWORD_VERIFIED, null);
  }

  @Test
  void aWrongPassword_isRefusedAndCounted_withoutEverBeingInAnEvent() {
    passwordIsWrong();

    final TransactionPinException ex =
        assertThrows(
            TransactionPinException.class, () -> service.requireIfEnabled(user, "oops", IP));

    assertEquals("password.invalid", code(ex));
    assertEquals(403, ex.getHttpStatus());
    assertEquals(1, attempt.getFailedAttempts());
    verify(repository).saveAndFlush(attempt);
    assertEvent(TransactionPinEvent.Type.PASSWORD_REJECTED, "password.mismatch");
  }

  @Test
  void theLastAllowedWrongPassword_locksTheCheck() {
    passwordIsWrong();
    for (int i = 0; i < 4; i++) {
      assertThrows(
          TransactionPinException.class, () -> service.requireIfEnabled(user, "oops", IP));
    }

    final TransactionPinException ex =
        assertThrows(
            TransactionPinException.class, () -> service.requireIfEnabled(user, "oops", IP));

    assertEquals("password.locked", code(ex));
    assertEquals(429, ex.getHttpStatus());
    assertNotNull(attempt.getLockedUntil());
    assertEvent(TransactionPinEvent.Type.PASSWORD_LOCKED, "password.mismatch");
  }

  @Test
  void whileLocked_evenTheRightPasswordIsNotTried() {
    attempt.registerFailure(T0, 1, 900);
    passwordIsCorrect();

    final TransactionPinException ex =
        assertThrows(
            TransactionPinException.class, () -> service.requireIfEnabled(user, "s3cret", IP));

    assertEquals("password.locked", code(ex));
    verify(provider, never()).authenticate(any());
  }

  @Test
  void aLockThatHasRunOut_startsTheCountAgain() {
    attempt.registerFailure(T0.minusSeconds(1000), 1, 900);
    passwordIsCorrect();

    service.requireIfEnabled(user, "s3cret", IP);

    assertEquals(0, attempt.getFailedAttempts());
    assertEquals(null, attempt.getLockedUntil());
  }

  @Test
  void aPinThatCannotBeManaged_isRefusedBeforeThePasswordIsTouched() {
    when(pinService.requireEnabledAndConfigured())
        .thenThrow(TransactionPinException.featureDisabled());

    assertThrows(
        TransactionPinException.class, () -> service.requireIfEnabled(user, "s3cret", IP));

    verifyNoInteractions(provider, repository, initializer);
  }

  @Test
  void aFailingUserLookup_isNotCountedAsAWrongPassword() {
    when(provider.authenticate(any()))
        .thenThrow(new InternalAuthenticationServiceException("lookup failed"));

    assertThrows(
        InternalAuthenticationServiceException.class,
        () -> service.requireIfEnabled(user, "s3cret", IP));

    assertEquals(0, attempt.getFailedAttempts());
    verify(repository, never()).saveAndFlush(any());
  }

  @Test
  void aPasswordThatVerifiesAnotherAccount_isRefused() {
    final AppSelfServiceUser other = org.mockito.Mockito.mock(AppSelfServiceUser.class);
    when(other.getId()).thenReturn(8L);
    final Authentication ok = org.mockito.Mockito.mock(Authentication.class);
    when(ok.isAuthenticated()).thenReturn(true);
    when(ok.getPrincipal()).thenReturn(other);
    when(provider.authenticate(any())).thenReturn(ok);

    final TransactionPinException ex =
        assertThrows(
            TransactionPinException.class, () -> service.requireIfEnabled(user, "s3cret", IP));

    assertEquals("password.invalid", code(ex));
  }

  @Test
  void aLockThatRanOutWhileWaitingForTheRow_isReleased() {
    attempt.registerFailure(T0.minusSeconds(899), 1, 900);
    when(repository.findByAppUserIdForUpdate(USER))
        .thenAnswer(
            call -> {
              when(transactionDateUtil.getCurrentTenantLocalDateTime())
                  .thenReturn(T0.plusSeconds(2));
              return java.util.Optional.of(attempt);
            });
    passwordIsCorrect();

    service.requireIfEnabled(user, "s3cret", IP);

    assertEquals(0, attempt.getFailedAttempts());
  }

  @Test
  void losingTheRaceToCreateTheRow_carriesOnWithTheWinners() {
    doThrow(new DataIntegrityViolationException("duplicate")).when(initializer).ensureRow(USER);
    passwordIsCorrect();

    service.requireIfEnabled(user, "s3cret", IP);

    verify(repository).saveAndFlush(attempt);
  }

  @Test
  void anInsertFailureThatLeftNoRow_isRethrown() {
    final DataIntegrityViolationException failure = new DataIntegrityViolationException("no user");
    doThrow(failure).when(initializer).ensureRow(USER);
    when(repository.findByAppUserIdForUpdate(USER)).thenReturn(java.util.Optional.empty());

    assertEquals(
        failure,
        assertThrows(
            DataIntegrityViolationException.class,
            () -> service.requireIfEnabled(user, "s3cret", IP)));
    verifyNoInteractions(provider);
  }

  private void assertEvent(final TransactionPinEvent.Type type, final String reason) {
    final ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
    verify(eventPublisher, atLeastOnce()).publishEvent(event.capture());
    final TransactionPinEvent published =
        (TransactionPinEvent) event.getAllValues().get(event.getAllValues().size() - 1);
    assertEquals(type, published.type());
    assertEquals(reason, published.reason());
    assertEquals(USER, published.userId());
  }
}
