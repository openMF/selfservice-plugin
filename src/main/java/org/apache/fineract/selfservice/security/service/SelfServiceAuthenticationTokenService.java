/**
 * Licensed to the Apache Software Foundation (ASF) under one or more contributor license
 * agreements. See the NOTICE file distributed with this work for additional information regarding
 * copyright ownership. The ASF licenses this file to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance with the License. You may obtain a
 * copy of the License at
 *
 * <p>http://www.apache.org/licenses/LICENSE-2.0
 *
 * <p>Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either
 * express or implied. See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.fineract.selfservice.security.service;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.selfservice.security.domain.SelfServiceAuthenticationToken;
import org.apache.fineract.selfservice.security.domain.SelfServiceAuthenticationTokenRepository;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserRepository;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SelfServiceAuthenticationTokenService {

  private final SelfServiceAuthenticationTokenRepository repository;
  private final AppSelfServiceUserRepository userRepository;

  // Add Record for returning both tokens
  public record TokenPair(String accessToken, String refreshToken) {}

  public SelfServiceAuthenticationTokenService(
      SelfServiceAuthenticationTokenRepository repository,
      AppSelfServiceUserRepository userRepository) {
    this.repository = repository;
    this.userRepository = userRepository;
  }

  /**
   * Issues a token pair for a user whose credentials have just been verified.
   *
   * <p>The password check happens in the authentication provider, before this method runs. A
   * password reset or change can commit in that gap: the login would then acquire the user lock
   * after the change and would otherwise still mint tokens for credentials that no longer exist. To
   * close that stale-authentication window, the password hash captured during authentication is
   * compared with the hash of the row protected by the same pessimistic lock that password changes
   * and session revocation take. If the hash changed, authentication is rejected and no token is
   * written.
   *
   * @param authenticatedUser the principal returned by the authentication provider
   * @return a fresh access/refresh token pair
   * @throws BadCredentialsException if the user disappeared or the password changed after the
   *     credentials were verified
   */
  @Transactional
  public TokenPair generateTokensForAuthenticatedUser(final AppSelfServiceUser authenticatedUser) {
    if (authenticatedUser == null || authenticatedUser.getId() == null) {
      throw new BadCredentialsException("Invalid credentials");
    }

    final Long userId = authenticatedUser.getId();
    final String authenticatedPasswordHash = authenticatedUser.getPassword();

    final AppSelfServiceUser currentUser =
        userRepository
            .findByIdForUpdate(userId)
            .orElseThrow(() -> new BadCredentialsException("Invalid credentials"));

    if (!Objects.equals(authenticatedPasswordHash, currentUser.getPassword())) {
      throw new BadCredentialsException(
          "Credentials changed after authentication; no tokens were issued");
    }

    return generateTokensWithoutLock(userId, currentUser.getUsername());
  }

  /**
   * Issues a token pair by user id.
   *
   * <p>Kept for backwards compatibility. Callers that have just authenticated a principal should
   * prefer {@link #generateTokensForAuthenticatedUser(AppSelfServiceUser)}, which also rejects a
   * login whose password was changed while it was waiting for the user lock.
   */
  @Transactional
  public TokenPair generateTokens(Long userId, String username) {
    // Login must take the same user lock as refreshTokens() and invalidateAllForUser() before it
    // replaces any token. Otherwise a password change/reset that commits while a login is still
    // writing tokens could leave a freshly issued pair behind after the revocation.
    userRepository
        .findByIdForUpdate(userId)
        .orElseThrow(() -> new IllegalArgumentException("User not found: " + userId));
    return generateTokensWithoutLock(userId, username);
  }

  /**
   * Generates a new access/refresh token pair. The caller must already hold the user's pessimistic
   * write lock in the current transaction; this method is private so it cannot accidentally be
   * invoked outside that transaction.
   */
  private TokenPair generateTokensWithoutLock(Long userId, String username) {
    repository.deleteByUserId(userId); // Invalidate all existing tokens for this user

    String accessToken = UUID.randomUUID().toString();
    repository.save(
        createTokenEntity(
            userId,
            username,
            accessToken,
            SelfServiceAuthenticationToken.TokenType.ACCESS,
            7)); // 7 days

    String refreshToken = UUID.randomUUID().toString();
    repository.save(
        createTokenEntity(
            userId,
            username,
            refreshToken,
            SelfServiceAuthenticationToken.TokenType.REFRESH,
            30)); // 30 days

    return new TokenPair(accessToken, refreshToken);
  }

  private SelfServiceAuthenticationToken createTokenEntity(
      Long userId,
      String username,
      String token,
      SelfServiceAuthenticationToken.TokenType type,
      int validityDays) {
    SelfServiceAuthenticationToken entity = new SelfServiceAuthenticationToken();
    entity.setUserId(userId);
    entity.setUsername(username);
    entity.setToken(token);
    entity.setTokenType(type);
    entity.setCreatedAt(LocalDateTime.now());
    entity.setExpiresAt(LocalDateTime.now().plusDays(validityDays));
    return entity;
  }

  @Transactional
  public TokenPair refreshTokens(String rawRefreshToken) {
    SelfServiceAuthenticationToken refreshEntity =
        repository
            .findByTokenAndTokenTypeAndExpiresAtAfter(
                rawRefreshToken,
                SelfServiceAuthenticationToken.TokenType.REFRESH,
                LocalDateTime.now())
            .orElseThrow(() -> new BadCredentialsException("Invalid or expired refresh token"));

    // MX-528: take the same user lock as invalidateAllForUser(), then use the refresh token up with
    // a DELETE. If a password reset or change revoked it while this request waited for the lock,
    // nothing is deleted and no new pair is issued. If this refresh got the lock first, the
    // revocation waits for it and then removes the new pair as well.
    AppSelfServiceUser user =
        userRepository
            .findByIdForUpdate(refreshEntity.getUserId())
            .orElseThrow(() -> new BadCredentialsException("Invalid or expired refresh token"));
    // A user that the admin made inactive or deleted must not get new tokens.
    if (!user.isEnabled()) {
      throw new BadCredentialsException("Invalid or expired refresh token");
    }
    if (repository.deleteValidToken(
            rawRefreshToken, SelfServiceAuthenticationToken.TokenType.REFRESH, LocalDateTime.now())
        == 0) {
      throw new BadCredentialsException("Invalid or expired refresh token");
    }
    return generateTokensWithoutLock(refreshEntity.getUserId(), refreshEntity.getUsername());
  }

  @Transactional(readOnly = true)
  public String getUsernameForAccessToken(String token) {
    return repository
        .findByTokenAndTokenTypeAndExpiresAtAfter(
            token, SelfServiceAuthenticationToken.TokenType.ACCESS, LocalDateTime.now())
        .map(SelfServiceAuthenticationToken::getUsername)
        .orElse(null);
  }

  /**
   * Resolves the username of a previously issued {@code ACCESS} token even if it has expired. Used
   * solely so logout can revoke the session and its companion refresh token.
   */
  @Transactional(readOnly = true)
  public String getUsernameForAccessTokenAllowingExpired(String token) {
    if (StringUtils.isBlank(token)) {
      return null;
    }
    return repository
        .findByTokenAndTokenType(token, SelfServiceAuthenticationToken.TokenType.ACCESS)
        .map(SelfServiceAuthenticationToken::getUsername)
        .orElse(null);
  }

  /**
   * Retrieves the user ID associated with the given access token, if the token is valid and not
   * expired.
   *
   * @param token the access token to look up
   * @return the user ID, or {@code null} if the token is invalid or expired
   */
  @Transactional(readOnly = true)
  public Long getUserIdFromToken(String token) {
    if (StringUtils.isBlank(token)) {
      return null;
    }
    return repository
        .findByTokenAndTokenTypeAndExpiresAtAfter(
            token, SelfServiceAuthenticationToken.TokenType.ACCESS, LocalDateTime.now())
        .map(SelfServiceAuthenticationToken::getUserId)
        .orElse(null);
  }

  /**
   * Resolves the user ID of a previously issued {@code ACCESS} token even if it has expired, so
   * logout can identify the owner and revoke the entire session.
   */
  @Transactional(readOnly = true)
  public Long getUserIdFromAccessTokenAllowingExpired(String token) {
    if (StringUtils.isBlank(token)) {
      return null;
    }
    return repository
        .findByTokenAndTokenType(token, SelfServiceAuthenticationToken.TokenType.ACCESS)
        .map(SelfServiceAuthenticationToken::getUserId)
        .orElse(null);
  }

  // Sliding expiration for backward compatibility with current frontend
  @Transactional
  public void extendAccessTokenExpiry(String token, int days) {
    repository
        .findByTokenAndTokenTypeAndExpiresAtAfter(
            token, SelfServiceAuthenticationToken.TokenType.ACCESS, LocalDateTime.now())
        .ifPresent(
            entity -> {
              entity.setExpiresAt(LocalDateTime.now().plusDays(days));
              repository.save(entity);
            });
  }

  @Transactional
  public String generateToken(Long userId, String username) {
    // Legacy single-token API: take the same user lock as the other token writers so it cannot
    // race with a password-change revocation. It has no production callers today.
    if (userId != null) {
      userRepository.findByIdForUpdate(userId);
    }
    // Invalidate existing tokens for this user (single active session)
    repository.deleteByUserId(userId);

    String token = UUID.randomUUID().toString();
    SelfServiceAuthenticationToken entity = new SelfServiceAuthenticationToken();
    entity.setUserId(userId);
    entity.setUsername(username);
    entity.setToken(token);
    // FIX: The token_type column is NOT NULL. We must set it to avoid PersistenceException.
    entity.setTokenType(SelfServiceAuthenticationToken.TokenType.ACCESS);
    entity.setCreatedAt(LocalDateTime.now());
    entity.setExpiresAt(LocalDateTime.now().plusDays(7)); // 7 days validity
    repository.save(entity);
    return token;
  }

  @Transactional(readOnly = true)
  public String getUsernameForToken(String token) {
    return repository
        .findByTokenAndExpiresAtAfter(token, LocalDateTime.now())
        .map(SelfServiceAuthenticationToken::getUsername)
        .orElse(null);
  }

  /**
   * Revokes every access and refresh token of the user, forcing a new login (used after a password
   * change).
   */
  @Transactional
  public void invalidateAllForUser(Long userId) {
    if (userId != null) {
      // Same user lock as refreshTokens(), so a refresh running at the same time can't leave a
      // new token pair behind.
      userRepository.findByIdForUpdate(userId);
      repository.deleteAllOfUser(userId);
    }
  }

  /**
   * Revokes the entire session (all access and refresh tokens) for the user owning {@code token},
   * using the same user-level pessimistic lock as {@link #refreshTokens} and {@link
   * #invalidateAllForUser}. Blank, unknown, and already-expired tokens are handled safely.
   */
  @Transactional
  public void invalidateToken(String token) {
    if (StringUtils.isBlank(token)) {
      return;
    }
    repository
        .findByTokenAndTokenType(token, SelfServiceAuthenticationToken.TokenType.ACCESS)
        .map(SelfServiceAuthenticationToken::getUserId)
        .ifPresent(this::invalidateAllForUser);
  }
}
