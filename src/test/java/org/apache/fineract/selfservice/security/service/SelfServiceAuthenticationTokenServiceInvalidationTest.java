/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.security.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.fineract.selfservice.security.domain.SelfServiceAuthenticationToken;
import org.apache.fineract.selfservice.security.domain.SelfServiceAuthenticationToken.TokenType;
import org.apache.fineract.selfservice.security.domain.SelfServiceAuthenticationTokenRepository;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

class SelfServiceAuthenticationTokenServiceInvalidationTest {

  private static final String REFRESH_TOKEN = "refresh-token";
  private static final Long USER_ID = 7L;
  private static final String USERNAME = "jdoe";

  private final SelfServiceAuthenticationTokenRepository repository =
      mock(SelfServiceAuthenticationTokenRepository.class);
  private final AppSelfServiceUserRepository userRepository =
      mock(AppSelfServiceUserRepository.class);
  private final SelfServiceAuthenticationTokenService service =
      new SelfServiceAuthenticationTokenService(repository, userRepository);

  @Test
  void invalidateAllForUser_locksTheUserThenRemovesAllTokensOfThatUser() {
    service.invalidateAllForUser(USER_ID);

    InOrder order = inOrder(userRepository, repository);
    order.verify(userRepository).findByIdForUpdate(USER_ID);
    order.verify(repository).deleteAllOfUser(USER_ID);
  }

  @Test
  void invalidateAllForUser_ignoresAMissingUserId() {
    service.invalidateAllForUser(null);

    verify(userRepository, never()).findByIdForUpdate(any());
    verify(repository, never()).deleteAllOfUser(any());
  }

  @Test
  void invalidateToken_locksUserAndRevokesAllTokensForActiveToken() {
    SelfServiceAuthenticationToken accessToken = new SelfServiceAuthenticationToken();
    accessToken.setUserId(USER_ID);
    accessToken.setUsername(USERNAME);
    accessToken.setToken("access-token");
    accessToken.setTokenType(TokenType.ACCESS);
    accessToken.setExpiresAt(LocalDateTime.now().plusDays(1));
    when(repository.findByTokenAndTokenType("access-token", TokenType.ACCESS))
        .thenReturn(Optional.of(accessToken));

    service.invalidateToken("access-token");

    InOrder order = inOrder(userRepository, repository);
    order.verify(repository).findByTokenAndTokenType("access-token", TokenType.ACCESS);
    order.verify(userRepository).findByIdForUpdate(USER_ID);
    order.verify(repository).deleteAllOfUser(USER_ID);
    verify(repository, never()).deleteByToken(any());
  }

  @Test
  void invalidateToken_withExpiredToken_stillLocksUserAndRevokesSession() {
    SelfServiceAuthenticationToken expiredAccessToken = new SelfServiceAuthenticationToken();
    expiredAccessToken.setUserId(USER_ID);
    expiredAccessToken.setUsername(USERNAME);
    expiredAccessToken.setToken("expired-access-token");
    expiredAccessToken.setTokenType(TokenType.ACCESS);
    expiredAccessToken.setExpiresAt(LocalDateTime.now().minusHours(1));
    when(repository.findByTokenAndTokenType("expired-access-token", TokenType.ACCESS))
        .thenReturn(Optional.of(expiredAccessToken));

    service.invalidateToken("expired-access-token");

    InOrder order = inOrder(userRepository, repository);
    order.verify(repository).findByTokenAndTokenType("expired-access-token", TokenType.ACCESS);
    order.verify(userRepository).findByIdForUpdate(USER_ID);
    order.verify(repository).deleteAllOfUser(USER_ID);
  }

  @Test
  void invalidateToken_withBlankUnknownOrNonAccessToken_isSafeNoOp() {
    service.invalidateToken(null);
    service.invalidateToken("");
    service.invalidateToken("   ");
    verify(repository, never()).findByTokenAndTokenType(any(), any());
    verifyNoInteractions(userRepository);

    when(repository.findByTokenAndTokenType("unknown-or-refresh-token", TokenType.ACCESS))
        .thenReturn(Optional.empty());
    service.invalidateToken("unknown-or-refresh-token");

    verify(repository).findByTokenAndTokenType("unknown-or-refresh-token", TokenType.ACCESS);
    verifyNoInteractions(userRepository);
    verify(repository, never()).deleteAllOfUser(any());
    verify(repository, never()).deleteByToken(any());
  }

  @Test
  void allowExpiredAccessTokenLookups_resolveOwnerOnlyForExistingAccessTokens() {
    SelfServiceAuthenticationToken expiredAccessToken = new SelfServiceAuthenticationToken();
    expiredAccessToken.setUserId(USER_ID);
    expiredAccessToken.setUsername(USERNAME);
    expiredAccessToken.setToken("expired-access-token");
    expiredAccessToken.setTokenType(TokenType.ACCESS);
    expiredAccessToken.setExpiresAt(LocalDateTime.now().minusHours(1));
    when(repository.findByTokenAndTokenType("expired-access-token", TokenType.ACCESS))
        .thenReturn(Optional.of(expiredAccessToken));
    when(repository.findByTokenAndTokenType("missing-or-refresh", TokenType.ACCESS))
        .thenReturn(Optional.empty());

    assertEquals(
        USERNAME, service.getUsernameForAccessTokenAllowingExpired("expired-access-token"));
    assertEquals(USER_ID, service.getUserIdFromAccessTokenAllowingExpired("expired-access-token"));
    assertNull(service.getUsernameForAccessTokenAllowingExpired("missing-or-refresh"));
    assertNull(service.getUserIdFromAccessTokenAllowingExpired("missing-or-refresh"));
    assertNull(service.getUsernameForAccessTokenAllowingExpired(" "));
    assertNull(service.getUserIdFromAccessTokenAllowingExpired(null));
  }

  @Test
  void invalidateToken_isTransactionalWithRequiredPropagation() throws NoSuchMethodException {
    Transactional transactional =
        SelfServiceAuthenticationTokenService.class
            .getMethod("invalidateToken", String.class)
            .getAnnotation(Transactional.class);

    assertNotNull(transactional, "invalidateToken must run inside a transaction to hold the lock");
    assertEquals(Propagation.REQUIRED, transactional.propagation());
  }

  @Test
  void refreshTokens_locksTheUserBeforeUsingUpTheRefreshToken() {
    stubRefreshToken();
    lockUser();
    when(repository.deleteValidToken(eq(REFRESH_TOKEN), eq(TokenType.REFRESH), any()))
        .thenReturn(1);

    assertNotNull(service.refreshTokens(REFRESH_TOKEN));

    InOrder order = inOrder(userRepository, repository);
    order.verify(userRepository).findByIdForUpdate(USER_ID);
    order.verify(repository).deleteValidToken(eq(REFRESH_TOKEN), eq(TokenType.REFRESH), any());
    order.verify(repository, times(2)).save(any(SelfServiceAuthenticationToken.class));
  }

  @Test
  void refreshTokens_locksTheUserExactlyOnce() {
    stubRefreshToken();
    lockUser();
    when(repository.deleteValidToken(eq(REFRESH_TOKEN), eq(TokenType.REFRESH), any()))
        .thenReturn(1);

    service.refreshTokens(REFRESH_TOKEN);

    // The refresh path already holds the lock and must not re-enter the lock through
    // generateTokens.
    verify(userRepository, times(1)).findByIdForUpdate(USER_ID);
  }

  @Test
  void refreshTokens_refusesATokenRevokedWhileWaitingForTheLock() {
    // The token was still there before the lock, but a password reset deleted it and committed
    // while this refresh waited, so using it up deletes nothing.
    stubRefreshToken();
    lockUser();
    when(repository.deleteValidToken(eq(REFRESH_TOKEN), eq(TokenType.REFRESH), any()))
        .thenReturn(0);

    assertThrows(BadCredentialsException.class, () -> service.refreshTokens(REFRESH_TOKEN));

    verify(repository, never()).save(any());
  }

  @Test
  void refreshTokens_refusesAUserThatIsNotEnabled() {
    // An inactive or deleted user keeps the refresh token, but must not get new tokens with it.
    stubRefreshToken();
    when(userRepository.findByIdForUpdate(USER_ID))
        .thenReturn(Optional.of(mock(AppSelfServiceUser.class)));

    assertThrows(BadCredentialsException.class, () -> service.refreshTokens(REFRESH_TOKEN));

    verify(repository, never()).deleteValidToken(any(), any(), any());
    verify(repository, never()).save(any());
  }

  @Test
  void refreshTokens_refusesAnUnknownToken() {
    when(repository.findByTokenAndTokenTypeAndExpiresAtAfter(
            eq(REFRESH_TOKEN), eq(TokenType.REFRESH), any()))
        .thenReturn(Optional.empty());

    assertThrows(BadCredentialsException.class, () -> service.refreshTokens(REFRESH_TOKEN));

    verify(userRepository, never()).findByIdForUpdate(any());
    verify(repository, never()).save(any());
  }

  @Test
  void generateTokens_locksTheUserBeforeCreatingTokens() {
    lockUser();

    SelfServiceAuthenticationTokenService.TokenPair tokens =
        service.generateTokens(USER_ID, USERNAME);

    assertNotNull(tokens.accessToken());
    assertNotNull(tokens.refreshToken());

    InOrder order = inOrder(userRepository, repository);
    order.verify(userRepository).findByIdForUpdate(USER_ID);
    order.verify(repository).deleteByUserId(USER_ID);
    ArgumentCaptor<SelfServiceAuthenticationToken> savedTokens =
        ArgumentCaptor.forClass(SelfServiceAuthenticationToken.class);
    order.verify(repository, times(2)).save(savedTokens.capture());

    List<SelfServiceAuthenticationToken> entities = savedTokens.getAllValues();
    assertStoredToken(entities.get(0), tokens.accessToken(), TokenType.ACCESS, 7);
    assertStoredToken(entities.get(1), tokens.refreshToken(), TokenType.REFRESH, 30);
  }

  @Test
  void generateTokens_throwsWhenUserNotFound() {
    when(userRepository.findByIdForUpdate(USER_ID)).thenReturn(Optional.empty());

    assertThrows(IllegalArgumentException.class, () -> service.generateTokens(USER_ID, USERNAME));

    verify(repository, never()).deleteByUserId(any());
    verify(repository, never()).save(any());
  }

  @Test
  void generateTokens_withNullUserId_doesNotTouchTokens() {
    when(userRepository.findByIdForUpdate(null)).thenReturn(Optional.empty());

    assertThrows(IllegalArgumentException.class, () -> service.generateTokens(null, USERNAME));

    verify(repository, never()).deleteByUserId(any());
    verify(repository, never()).save(any());
  }

  @Test
  void generateTokens_thenInvalidateAllForUser_useTheSameUserLock() {
    lockUser();

    service.generateTokens(USER_ID, USERNAME);
    service.invalidateAllForUser(USER_ID);

    InOrder order = inOrder(userRepository, repository);
    order.verify(userRepository).findByIdForUpdate(USER_ID);
    order.verify(repository).deleteByUserId(USER_ID);
    order.verify(repository, times(2)).save(any(SelfServiceAuthenticationToken.class));
    order.verify(userRepository).findByIdForUpdate(USER_ID);
    order.verify(repository).deleteAllOfUser(USER_ID);
  }

  @Test
  void refreshThenLogout_revokesTheReplacementPairByUserId() {
    // Race ordering 1: refresh commits a replacement pair before logout acquires the user lock.
    stubRefreshToken();
    lockUser();
    when(repository.deleteValidToken(eq(REFRESH_TOKEN), eq(TokenType.REFRESH), any()))
        .thenReturn(1);
    ArgumentCaptor<SelfServiceAuthenticationToken> savedTokens =
        ArgumentCaptor.forClass(SelfServiceAuthenticationToken.class);

    service.refreshTokens(REFRESH_TOKEN);
    verify(repository, times(2)).save(savedTokens.capture());
    assertTrue(
        savedTokens.getAllValues().stream().allMatch(token -> USER_ID.equals(token.getUserId())));

    // Logout knows the same user id from the authenticated principal and deletes that user's
    // current tokens, including the pair the refresh just committed.
    when(repository.deleteAllOfUser(USER_ID)).thenReturn(savedTokens.getAllValues().size());
    service.invalidateAllForUser(USER_ID);

    InOrder order = inOrder(userRepository, repository);
    order.verify(userRepository).findByIdForUpdate(USER_ID);
    order.verify(repository).deleteValidToken(eq(REFRESH_TOKEN), eq(TokenType.REFRESH), any());
    order.verify(repository, times(2)).save(any(SelfServiceAuthenticationToken.class));
    order.verify(userRepository).findByIdForUpdate(USER_ID);
    order.verify(repository).deleteAllOfUser(USER_ID);
  }

  @Test
  void logoutThenRefresh_rejectsTheOldRefreshTokenAndCreatesNoReplacementPair() {
    // Race ordering 2: logout revokes everything first. The refresh then finds nothing to use up
    // and must fail without writing a new pair.
    lockUser();
    service.invalidateAllForUser(USER_ID);

    stubRefreshToken();
    when(repository.deleteValidToken(eq(REFRESH_TOKEN), eq(TokenType.REFRESH), any()))
        .thenReturn(0);

    assertThrows(BadCredentialsException.class, () -> service.refreshTokens(REFRESH_TOKEN));

    InOrder order = inOrder(userRepository, repository);
    order.verify(userRepository).findByIdForUpdate(USER_ID);
    order.verify(repository).deleteAllOfUser(USER_ID);
    order.verify(userRepository).findByIdForUpdate(USER_ID);
    order.verify(repository).deleteValidToken(eq(REFRESH_TOKEN), eq(TokenType.REFRESH), any());
    verify(repository, never()).save(any());
  }

  @Test
  void generateTokens_isTransactionalWithRequiredPropagation() throws NoSuchMethodException {
    Transactional transactional =
        SelfServiceAuthenticationTokenService.class
            .getMethod("generateTokens", Long.class, String.class)
            .getAnnotation(Transactional.class);

    assertNotNull(transactional, "generateTokens must run inside a transaction to hold the lock");
    assertEquals(Propagation.REQUIRED, transactional.propagation());
  }

  @Test
  void generateTokensForAuthenticatedUser_locksThenIssuesTokensWhenTheHashIsUnchanged() {
    AppSelfServiceUser principal = authenticatedUser("stored-hash");
    AppSelfServiceUser lockedUser = lockedUser("stored-hash");
    when(userRepository.findByIdForUpdate(USER_ID)).thenReturn(Optional.of(lockedUser));

    SelfServiceAuthenticationTokenService.TokenPair tokens =
        service.generateTokensForAuthenticatedUser(principal);

    assertNotNull(tokens.accessToken());
    assertNotNull(tokens.refreshToken());

    InOrder order = inOrder(userRepository, repository);
    order.verify(userRepository).findByIdForUpdate(USER_ID);
    order.verify(repository).deleteByUserId(USER_ID);
    order.verify(repository, times(2)).save(any(SelfServiceAuthenticationToken.class));
  }

  @Test
  void generateTokensForAuthenticatedUser_rejectsAPasswordChangedAfterAuthentication() {
    // The provider verified "old-hash"; a reset/change committed "new-hash" before this login
    // acquired the user lock. No token may be written for the stale credentials.
    AppSelfServiceUser principal = authenticatedUser("old-hash");
    AppSelfServiceUser lockedUser = lockedUser("new-hash");
    when(userRepository.findByIdForUpdate(USER_ID)).thenReturn(Optional.of(lockedUser));

    assertThrows(
        BadCredentialsException.class, () -> service.generateTokensForAuthenticatedUser(principal));

    verify(repository, never()).deleteByUserId(any());
    verify(repository, never()).save(any());
  }

  @Test
  void generateTokensForAuthenticatedUser_rejectsAMissingUserWithoutWritingTokens() {
    when(userRepository.findByIdForUpdate(USER_ID)).thenReturn(Optional.empty());

    assertThrows(
        BadCredentialsException.class,
        () -> service.generateTokensForAuthenticatedUser(authenticatedUser("stored-hash")));

    verify(repository, never()).deleteByUserId(any());
    verify(repository, never()).save(any());
  }

  @Test
  void generateTokensForAuthenticatedUser_rejectsANullPrincipalOrMissingId() {
    assertThrows(
        BadCredentialsException.class, () -> service.generateTokensForAuthenticatedUser(null));

    AppSelfServiceUser withoutId = mock(AppSelfServiceUser.class);
    assertThrows(
        BadCredentialsException.class, () -> service.generateTokensForAuthenticatedUser(withoutId));

    verify(userRepository, never()).findByIdForUpdate(any());
    verify(repository, never()).save(any());
  }

  @Test
  void generateTokensForAuthenticatedUser_isTransactionalWithRequiredPropagation()
      throws NoSuchMethodException {
    Transactional transactional =
        SelfServiceAuthenticationTokenService.class
            .getMethod("generateTokensForAuthenticatedUser", AppSelfServiceUser.class)
            .getAnnotation(Transactional.class);

    assertNotNull(
        transactional,
        "the authenticated-user token generation must hold the user lock in a transaction");
    assertEquals(Propagation.REQUIRED, transactional.propagation());
  }

  @Test
  void legacyGenerateToken_locksTheUserBeforeReplacingTokens() {
    AppSelfServiceUser user = lockedUser("stored-hash");
    when(userRepository.findByIdForUpdate(USER_ID)).thenReturn(Optional.of(user));

    String token = service.generateToken(USER_ID, USERNAME);

    assertNotNull(token);
    InOrder order = inOrder(userRepository, repository);
    order.verify(userRepository).findByIdForUpdate(USER_ID);
    order.verify(repository).deleteByUserId(USER_ID);
    order.verify(repository).save(any(SelfServiceAuthenticationToken.class));
  }

  @Test
  void generateTokensWithoutLock_isPrivateSoOnlyLockHoldingCallersCanUseIt()
      throws NoSuchMethodException {
    Method helper =
        SelfServiceAuthenticationTokenService.class.getDeclaredMethod(
            "generateTokensWithoutLock", Long.class, String.class);

    assertTrue(
        Modifier.isPrivate(helper.getModifiers()),
        "the no-lock helper must not be callable outside a transaction that already holds the"
            + " lock");
  }

  private void lockUser() {
    AppSelfServiceUser user = mock(AppSelfServiceUser.class);
    when(user.isEnabled()).thenReturn(true);
    when(userRepository.findByIdForUpdate(USER_ID)).thenReturn(Optional.of(user));
  }

  private static AppSelfServiceUser authenticatedUser(String passwordHash) {
    AppSelfServiceUser user = mock(AppSelfServiceUser.class);
    when(user.getId()).thenReturn(USER_ID);
    when(user.getPassword()).thenReturn(passwordHash);
    return user;
  }

  private static AppSelfServiceUser lockedUser(String passwordHash) {
    AppSelfServiceUser user = mock(AppSelfServiceUser.class);
    when(user.getId()).thenReturn(USER_ID);
    when(user.getUsername()).thenReturn(USERNAME);
    when(user.getPassword()).thenReturn(passwordHash);
    return user;
  }

  private void stubRefreshToken() {
    SelfServiceAuthenticationToken token = new SelfServiceAuthenticationToken();
    token.setUserId(USER_ID);
    token.setUsername(USERNAME);
    token.setToken(REFRESH_TOKEN);
    token.setTokenType(TokenType.REFRESH);
    when(repository.findByTokenAndTokenTypeAndExpiresAtAfter(
            eq(REFRESH_TOKEN), eq(TokenType.REFRESH), any()))
        .thenReturn(Optional.of(token));
  }

  private static void assertStoredToken(
      SelfServiceAuthenticationToken entity, String token, TokenType type, int validityDays) {
    assertEquals(token, entity.getToken());
    assertEquals(type, entity.getTokenType());
    assertEquals(USER_ID, entity.getUserId());
    assertEquals(USERNAME, entity.getUsername());
    assertNotNull(entity.getCreatedAt());
    assertNotNull(entity.getExpiresAt());
    LocalDateTime expectedExpiry = LocalDateTime.now().plusDays(validityDays);
    assertTrue(entity.getExpiresAt().isAfter(expectedExpiry.minusMinutes(1)));
    assertTrue(entity.getExpiresAt().isBefore(expectedExpiry.plusMinutes(1)));
  }
}
