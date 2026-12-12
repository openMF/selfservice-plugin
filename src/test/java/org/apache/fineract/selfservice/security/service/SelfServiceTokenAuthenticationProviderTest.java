/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.security.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Collections;
import org.apache.fineract.selfservice.security.filter.SelfServiceTokenAuthenticationToken;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;

@ExtendWith(MockitoExtension.class)
class SelfServiceTokenAuthenticationProviderTest {

  @Mock private SelfServiceAuthenticationTokenService tokenService;
  @Mock private UserDetailsService userDetailsService;

  private SelfServiceTokenAuthenticationProvider provider;

  @BeforeEach
  void setUp() {
    provider = new SelfServiceTokenAuthenticationProvider(tokenService, userDetailsService);
  }

  @Test
  void authenticate_withInvalidToken_throwsBadCredentialsException() {
    String token = "invalid-token";
    SelfServiceTokenAuthenticationToken authRequest =
        new SelfServiceTokenAuthenticationToken(token);
    when(tokenService.getUsernameForAccessToken(token)).thenReturn(null);

    assertThrows(BadCredentialsException.class, () -> provider.authenticate(authRequest));
    verify(userDetailsService, never()).loadUserByUsername(anyString());
    verify(tokenService, never()).extendAccessTokenExpiry(anyString(), anyInt());
  }

  @Test
  void authenticate_withDisabledUser_throwsDisabledException_andDoesNotExtendExpiry() {
    String token = "valid-token";
    String username = "disabledUser";
    SelfServiceTokenAuthenticationToken authRequest =
        new SelfServiceTokenAuthenticationToken(token);
    UserDetails userDetails = mock(UserDetails.class);

    when(tokenService.getUsernameForAccessToken(token)).thenReturn(username);
    when(userDetailsService.loadUserByUsername(username)).thenReturn(userDetails);
    when(userDetails.isEnabled()).thenReturn(false);

    assertThrows(DisabledException.class, () -> provider.authenticate(authRequest));
    verify(tokenService, never()).extendAccessTokenExpiry(token, 7);
  }

  @Test
  void authenticate_withEnabledUser_extendsExpiry_andReturnsAuthenticatedToken() {
    String token = "valid-token";
    String username = "activeUser";
    SelfServiceTokenAuthenticationToken authRequest =
        new SelfServiceTokenAuthenticationToken(token);
    authRequest.setDetails("remoteAddress");

    UserDetails userDetails = mock(UserDetails.class);
    when(userDetails.getPassword()).thenReturn("encodedPass");
    when(userDetails.isEnabled()).thenReturn(true);
    doReturn(Collections.singletonList(new SimpleGrantedAuthority("ROLE_USER")))
        .when(userDetails)
        .getAuthorities();

    when(tokenService.getUsernameForAccessToken(token)).thenReturn(username);
    when(userDetailsService.loadUserByUsername(username)).thenReturn(userDetails);

    Authentication result = provider.authenticate(authRequest);

    assertNotNull(result);
    assertTrue(result instanceof UsernamePasswordAuthenticationToken);
    assertEquals(userDetails, result.getPrincipal());
    assertEquals("encodedPass", result.getCredentials());
    assertEquals("remoteAddress", result.getDetails());
    verify(tokenService).extendAccessTokenExpiry(token, 7);
  }

  @Test
  void supports_returnsTrueOnlyForSelfServiceTokenAuthenticationToken() {
    assertTrue(provider.supports(SelfServiceTokenAuthenticationToken.class));
    assertFalse(provider.supports(UsernamePasswordAuthenticationToken.class));
  }

  @Test
  void authenticate_allowingExpired_withAccessToken_authenticatesWithoutExtendingExpiry() {
    String token = "expired-access-token";
    String username = "activeUser";
    SelfServiceTokenAuthenticationToken authRequest =
        new SelfServiceTokenAuthenticationToken(token, true);
    authRequest.setDetails("remoteAddress");

    UserDetails userDetails = mock(UserDetails.class);
    when(userDetails.getPassword()).thenReturn("encodedPass");
    when(userDetails.isEnabled()).thenReturn(true);
    doReturn(Collections.singletonList(new SimpleGrantedAuthority("ROLE_USER")))
        .when(userDetails)
        .getAuthorities();

    when(tokenService.getUsernameForAccessTokenAllowingExpired(token)).thenReturn(username);
    when(userDetailsService.loadUserByUsername(username)).thenReturn(userDetails);

    Authentication result = provider.authenticate(authRequest);

    assertNotNull(result);
    assertTrue(result instanceof UsernamePasswordAuthenticationToken);
    assertEquals(userDetails, result.getPrincipal());
    verify(tokenService).getUsernameForAccessTokenAllowingExpired(token);
    verify(tokenService, never()).getUsernameForAccessToken(anyString());
    verify(tokenService, never()).extendAccessTokenExpiry(anyString(), anyInt());
  }

  @Test
  void authenticate_allowingExpired_withUnknownOrRefreshToken_throwsBadCredentialsException() {
    String token = "unknown-or-refresh-token";
    SelfServiceTokenAuthenticationToken authRequest =
        new SelfServiceTokenAuthenticationToken(token, true);
    when(tokenService.getUsernameForAccessTokenAllowingExpired(token)).thenReturn(null);

    assertThrows(BadCredentialsException.class, () -> provider.authenticate(authRequest));
    verify(userDetailsService, never()).loadUserByUsername(anyString());
    verify(tokenService, never()).extendAccessTokenExpiry(anyString(), anyInt());
  }

  @Test
  void authenticate_allowingExpired_withDisabledUser_throwsDisabledException() {
    String token = "expired-access-token";
    String username = "disabledUser";
    SelfServiceTokenAuthenticationToken authRequest =
        new SelfServiceTokenAuthenticationToken(token, true);
    UserDetails userDetails = mock(UserDetails.class);

    when(tokenService.getUsernameForAccessTokenAllowingExpired(token)).thenReturn(username);
    when(userDetailsService.loadUserByUsername(username)).thenReturn(userDetails);
    when(userDetails.isEnabled()).thenReturn(false);

    assertThrows(DisabledException.class, () -> provider.authenticate(authRequest));
    verify(tokenService, never()).extendAccessTokenExpiry(anyString(), anyInt());
  }

  private String anyString() {
    return org.mockito.ArgumentMatchers.anyString();
  }

  private int anyInt() {
    return org.mockito.ArgumentMatchers.anyInt();
  }
}
