package org.apache.fineract.selfservice.security.filter;

import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;

public class SelfServiceTokenAuthenticationToken extends AbstractAuthenticationToken {

  private final String token;
  private final boolean allowExpired;

  public SelfServiceTokenAuthenticationToken(String token) {
    this(token, false);
  }

  public SelfServiceTokenAuthenticationToken(String token, boolean allowExpired) {
    // Cast so the Collection<? extends GrantedAuthority> ctor is chosen, not the Builder ctor
    super((java.util.Collection<? extends GrantedAuthority>) null);
    this.token = token;
    this.allowExpired = allowExpired;
    setAuthenticated(false);
  }

  public boolean isAllowExpired() {
    return allowExpired;
  }

  @Override
  public Object getCredentials() {
    return token;
  }

  @Override
  public Object getPrincipal() {
    return token;
  }
}
