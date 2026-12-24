/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.service;

import java.time.LocalDateTime;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionPinPasswordAttempt;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionPinPasswordAttemptRepository;
import org.apache.fineract.selfservice.transactionpin.event.TransactionPinEvent;
import org.apache.fineract.selfservice.transactionpin.exception.TransactionPinException;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataAccessException;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Asks for the account password again before the transaction PIN is set up or changed, so a stolen
 * session (even with a verification code) cannot plant a PIN of its own.
 *
 * <p>The password is checked by the same provider as the login, so the hashing and the account
 * rules are the same. It is never kept, logged or put in an event. Wrong passwords are counted per
 * user in the database under a row lock and lock the check for a while, so this cannot be used to
 * guess the password. The check runs before the one-time verification grant is consumed, so a typo
 * never burns the user's SMS or e-mail code.
 */
@Slf4j
@Service
public class TransactionPinPasswordService {

  private final TransactionPinService pinService;
  private final AuthenticationProvider authenticationProvider;
  private final TransactionPinPasswordAttemptRepository attemptRepository;
  private final TransactionPinPasswordAttemptInitializer initializer;
  private final TransactionDateUtil transactionDateUtil;
  private final ApplicationEventPublisher eventPublisher;

  public TransactionPinPasswordService(
      final TransactionPinService pinService,
      @Qualifier("selfServiceAuthenticationProvider") final AuthenticationProvider authenticationProvider,
      final TransactionPinPasswordAttemptRepository attemptRepository,
      final TransactionPinPasswordAttemptInitializer initializer,
      final TransactionDateUtil transactionDateUtil,
      final ApplicationEventPublisher eventPublisher) {
    this.pinService = pinService;
    this.authenticationProvider = authenticationProvider;
    this.attemptRepository = attemptRepository;
    this.initializer = initializer;
    this.transactionDateUtil = transactionDateUtil;
    this.eventPublisher = eventPublisher;
  }

  /**
   * Requires the account password when the tenant asks for it (on unless switched off).
   *
   * @throws TransactionPinException {@code password.required} (400), {@code password.invalid} (403)
   *     or {@code password.locked} (429)
   */
  @Transactional(noRollbackFor = TransactionPinException.class)
  public void requireIfEnabled(
      final AppSelfServiceUser user, final String password, final String ipAddress) {
    // A PIN that cannot be managed is refused before any password is read or counted.
    final TransactionPinSettings settings = pinService.requireEnabledAndConfigured();
    if (!settings.requirePasswordReauthentication()) {
      return;
    }
    if (StringUtils.isEmpty(password)) {
      throw TransactionPinException.passwordRequired();
    }
    final Long userId = user.getId();
    final TransactionPinPasswordAttempt attempt = lockAttempt(userId);
    // Read after the row lock: a request that waited for it must not judge a lock by an older time.
    final LocalDateTime now = transactionDateUtil.getCurrentTenantLocalDateTime();
    attempt.releaseExpiredLock(now);
    if (attempt.isLocked(now)) {
      throw TransactionPinException.passwordLocked(secondsUntil(now, attempt.getLockedUntil()));
    }
    if (matches(user, password)) {
      attempt.registerSuccess();
      attemptRepository.saveAndFlush(attempt);
      publish(TransactionPinEvent.Type.PASSWORD_VERIFIED, userId, null, now, ipAddress);
      return;
    }
    final boolean locked =
        attempt.registerFailure(
            now, settings.passwordMaxAttempts(), settings.passwordLockoutSeconds());
    attemptRepository.saveAndFlush(attempt);
    publish(
        locked
            ? TransactionPinEvent.Type.PASSWORD_LOCKED
            : TransactionPinEvent.Type.PASSWORD_REJECTED,
        userId,
        "password.mismatch",
        now,
        ipAddress);
    if (locked) {
      throw TransactionPinException.passwordLocked(settings.passwordLockoutSeconds());
    }
    throw TransactionPinException.passwordInvalid();
  }

  /**
   * The user's attempt row, locked. A failed insert (a first request that lost the race, whose own
   * transaction was rolled back) is logged and recovered when the row exists; it is rethrown only
   * when there is no row to carry on with.
   */
  private TransactionPinPasswordAttempt lockAttempt(final Long userId) {
    RuntimeException insertFailure = null;
    try {
      initializer.ensureRow(userId);
    } catch (DataAccessException e) {
      insertFailure = e;
    }
    final Optional<TransactionPinPasswordAttempt> attempt =
        attemptRepository.findByAppUserIdForUpdate(userId);
    if (attempt.isEmpty() && insertFailure != null) {
      throw insertFailure;
    }
    final TransactionPinPasswordAttempt row = attempt.orElseThrow();
    if (insertFailure != null) {
      log.warn(
          "Carrying on with the existing password attempt row of user {} after a failed insert",
          userId,
          insertFailure);
    }
    return row;
  }

  /**
   * Only bad credentials are a wrong password. A failing user lookup or an unusable account is not
   * counted and propagates, as it does at login. The verified account must be this user's.
   */
  private boolean matches(final AppSelfServiceUser user, final String password) {
    try {
      final Authentication result =
          authenticationProvider.authenticate(
              new UsernamePasswordAuthenticationToken(user.getUsername(), password));
      return result.isAuthenticated()
          && result.getPrincipal() instanceof AppSelfServiceUser verified
          && user.getId().equals(verified.getId());
    } catch (BadCredentialsException e) {
      return false;
    }
  }

  private static long secondsUntil(final LocalDateTime now, final LocalDateTime until) {
    return Math.max(1L, java.time.Duration.between(now, until).getSeconds());
  }

  private void publish(
      final TransactionPinEvent.Type type,
      final Long userId,
      final String reason,
      final LocalDateTime now,
      final String ipAddress) {
    eventPublisher.publishEvent(
        new TransactionPinEvent(type, userId, null, reason, now, ipAddress));
  }
}
