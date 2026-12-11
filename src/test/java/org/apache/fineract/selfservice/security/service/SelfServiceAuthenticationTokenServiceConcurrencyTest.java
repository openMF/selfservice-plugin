/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.security.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.fineract.selfservice.security.domain.SelfServiceAuthenticationToken;
import org.apache.fineract.selfservice.security.domain.SelfServiceAuthenticationToken.TokenType;
import org.apache.fineract.selfservice.security.domain.SelfServiceAuthenticationTokenRepository;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.authentication.BadCredentialsException;

/**
 * Deterministic interleavings of login token generation with password changes and session
 * revocation.
 *
 * <p>Each test asserts the security outcome (was a usable token written or not), not just that one
 * thread happened to block. The token repository is backed by an in-memory store so the final
 * session state is observable.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SelfServiceAuthenticationTokenServiceConcurrencyTest {

  private static final Long USER_ID = 7L;
  private static final String USERNAME = "jdoe";
  private static final String OLD_HASH = "$2a$10$old-password-hash";
  private static final String NEW_HASH = "$2a$10$new-password-hash";

  @Mock private SelfServiceAuthenticationTokenRepository tokenRepository;
  @Mock private AppSelfServiceUserRepository userRepository;

  private SelfServiceAuthenticationTokenService service;
  private final Map<String, SelfServiceAuthenticationToken> tokenStore = new ConcurrentHashMap<>();

  @BeforeEach
  void setUp() {
    service = new SelfServiceAuthenticationTokenService(tokenRepository, userRepository);

    lenient()
        .when(tokenRepository.save(any(SelfServiceAuthenticationToken.class)))
        .thenAnswer(
            invocation -> {
              SelfServiceAuthenticationToken token = invocation.getArgument(0);
              tokenStore.put(token.getToken(), token);
              return token;
            });
    lenient().doAnswer(clearStore()).when(tokenRepository).deleteByUserId(any());
    lenient().doAnswer(clearStore()).when(tokenRepository).deleteAllOfUser(any());
    lenient()
        .doAnswer(
            invocation -> {
              tokenStore.remove(invocation.getArgument(0, String.class));
              return 1;
            })
        .when(tokenRepository)
        .deleteValidToken(any(), any(), any());
  }

  @Test
  void passwordResetThatCommitsBeforeLoginGetsTheLock_rejectsStaleLoginAndWritesNoToken()
      throws Exception {
    // The login has already verified OLD_HASH. A reset commits NEW_HASH while the login waits for
    // the user row lock. When the login finally reads the locked row it must see the new hash,
    // reject the credentials and write nothing.
    AtomicReference<String> currentHash = new AtomicReference<>(OLD_HASH);
    AppSelfServiceUser lockedUser = lockedUserReading(currentHash);
    AppSelfServiceUser principal = principalWithHash(OLD_HASH);

    CountDownLatch loginReachedLock = new CountDownLatch(1);
    CountDownLatch resetCommitted = new CountDownLatch(1);

    when(userRepository.findByIdForUpdate(USER_ID))
        .thenAnswer(
            invocation -> {
              loginReachedLock.countDown();
              if (!resetCommitted.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("reset thread never committed");
              }
              return Optional.of(lockedUser);
            });

    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      Future<SelfServiceAuthenticationTokenService.TokenPair> login =
          executor.submit(() -> service.generateTokensForAuthenticatedUser(principal));

      assertTrue(loginReachedLock.await(10, TimeUnit.SECONDS), "login never reached the lock");
      // The reset commits while the login is blocked on the lock.
      currentHash.set(NEW_HASH);
      resetCommitted.countDown();

      ExecutionException failure = assertThrowsExecutionException(login);
      assertInstanceOf(BadCredentialsException.class, failure.getCause());
    } finally {
      executor.shutdownNow();
    }

    assertTrue(tokenStore.isEmpty(), "a stale login must not leave any usable token behind");
  }

  @Test
  void loginThatGetsTheLockFirst_issuesTokens_thenPasswordChangeRevokesThem() {
    AtomicReference<String> currentHash = new AtomicReference<>(OLD_HASH);
    AppSelfServiceUser lockedUser = lockedUserReading(currentHash);
    when(userRepository.findByIdForUpdate(USER_ID)).thenReturn(Optional.of(lockedUser));

    SelfServiceAuthenticationTokenService.TokenPair issued =
        service.generateTokensForAuthenticatedUser(principalWithHash(OLD_HASH));

    assertNotNull(issued.accessToken());
    assertNotNull(issued.refreshToken());
    assertEquals(
        2, tokenStore.size(), "a successful login stores one access and one refresh token");

    // The password change commits after the login returned, then the revocation runs.
    currentHash.set(NEW_HASH);
    service.invalidateAllForUser(USER_ID);

    assertTrue(
        tokenStore.isEmpty(),
        "every token issued by the pre-change login must be revoked when the change commits");
  }

  @Test
  void refreshTokenRevokedWhileWaitingForTheLock_cannotMintASecondSession() {
    SelfServiceAuthenticationToken refresh = new SelfServiceAuthenticationToken();
    refresh.setUserId(USER_ID);
    refresh.setUsername(USERNAME);
    refresh.setToken("refresh-token");
    refresh.setTokenType(TokenType.REFRESH);

    when(tokenRepository.findByTokenAndTokenTypeAndExpiresAtAfter(any(), any(), any()))
        .thenReturn(Optional.of(refresh));
    AppSelfServiceUser lockedUser = lockedUserReading(new AtomicReference<>(OLD_HASH));
    when(lockedUser.isEnabled()).thenReturn(true);
    when(userRepository.findByIdForUpdate(USER_ID)).thenReturn(Optional.of(lockedUser));
    // The revocation deleted the refresh token while this refresh waited for the lock.
    org.mockito.Mockito.doReturn(0).when(tokenRepository).deleteValidToken(any(), any(), any());

    org.junit.jupiter.api.Assertions.assertThrows(
        BadCredentialsException.class, () -> service.refreshTokens("refresh-token"));

    assertTrue(tokenStore.isEmpty(), "a refresh racing with revocation must not mint new tokens");
  }

  private static ExecutionException assertThrowsExecutionException(Future<?> future)
      throws Exception {
    return org.junit.jupiter.api.Assertions.assertThrows(
        ExecutionException.class, () -> future.get(10, TimeUnit.SECONDS));
  }

  private org.mockito.stubbing.Answer<Object> clearStore() {
    return invocation -> {
      tokenStore.clear();
      return 1;
    };
  }

  private static AppSelfServiceUser principalWithHash(String passwordHash) {
    AppSelfServiceUser principal = mock(AppSelfServiceUser.class);
    when(principal.getId()).thenReturn(USER_ID);
    when(principal.getPassword()).thenReturn(passwordHash);
    return principal;
  }

  private static AppSelfServiceUser lockedUserReading(AtomicReference<String> passwordHash) {
    AppSelfServiceUser user = mock(AppSelfServiceUser.class);
    when(user.getId()).thenReturn(USER_ID);
    when(user.getUsername()).thenReturn(USERNAME);
    when(user.getPassword()).thenAnswer(invocation -> passwordHash.get());
    return user;
  }
}
