package org.apache.fineract.selfservice.security.service;

import org.apache.fineract.selfservice.security.filter.SelfServiceTokenAuthenticationToken;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;

public class SelfServiceTokenAuthenticationProvider implements AuthenticationProvider {

  private final SelfServiceAuthenticationTokenService tokenService;
  private final UserDetailsService userDetailsService;

  public SelfServiceTokenAuthenticationProvider(
      SelfServiceAuthenticationTokenService tokenService, UserDetailsService userDetailsService) {
    this.tokenService = tokenService;
    this.userDetailsService = userDetailsService;
  }

  @Override
  public Authentication authenticate(Authentication authentication) throws AuthenticationException {

    SelfServiceTokenAuthenticationToken authToken =
        (SelfServiceTokenAuthenticationToken) authentication;
    String token = (String) authToken.getCredentials();

    // 1. Validate it's an ACCESS token (expired access tokens are accepted only for logout)
    String username =
        authToken.isAllowExpired()
            ? tokenService.getUsernameForAccessTokenAllowingExpired(token)
            : tokenService.getUsernameForAccessToken(token);
    if (username == null) {
      throw new BadCredentialsException("Invalid or expired access token");
    }

    UserDetails userDetails = userDetailsService.loadUserByUsername(username);
    if (!userDetails.isEnabled()) {
      throw new DisabledException("User is disabled");
    }

    // 2. Sliding Expiration: Extend the token life on every successful non-logout request.
    // Never extend expiry when authenticating solely for logout.
    if (!authToken.isAllowExpired()) {
      tokenService.extendAccessTokenExpiry(token, 7);
    }

    UsernamePasswordAuthenticationToken result =
        new UsernamePasswordAuthenticationToken(
            userDetails, userDetails.getPassword(), userDetails.getAuthorities());
    result.setDetails(authToken.getDetails());
    return result;
  }

  @Override
  public boolean supports(Class<?> authentication) {
    return SelfServiceTokenAuthenticationToken.class.isAssignableFrom(authentication);
  }
}
