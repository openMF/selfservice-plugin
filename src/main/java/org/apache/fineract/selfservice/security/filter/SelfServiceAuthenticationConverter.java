package org.apache.fineract.selfservice.security.filter;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.AuthenticationConverter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

public class SelfServiceAuthenticationConverter implements AuthenticationConverter {

  private static final RequestMatcher LOGOUT_REQUEST_MATCHER =
      new OrRequestMatcher(
          PathPatternRequestMatcher.withDefaults()
              .matcher(HttpMethod.POST, "/api/v1/self/authentication/logout"),
          PathPatternRequestMatcher.withDefaults()
              .matcher(HttpMethod.POST, "/v1/self/authentication/logout"));

  @Override
  public Authentication convert(HttpServletRequest request) {
    String header = request.getHeader("Authorization");
    if (header == null || !header.regionMatches(true, 0, "Basic ", 0, 6)) {
      return null;
    }

    String base64Token = header.substring(6).trim();
    String decoded;
    try {
      decoded = new String(Base64.getDecoder().decode(base64Token), StandardCharsets.UTF_8);
    } catch (IllegalArgumentException e) {
      return null;
    }

    int delim = decoded.indexOf(":");
    if (delim == -1) {
      // No colon found; assume it's a self-service authentication token.
      // Expired access tokens are only accepted when calling the logout endpoint.
      return new SelfServiceTokenAuthenticationToken(decoded, isLogoutRequest(request));
    }

    // Standard username:password format
    return UsernamePasswordAuthenticationToken.unauthenticated(
        decoded.substring(0, delim), decoded.substring(delim + 1));
  }

  private static boolean isLogoutRequest(HttpServletRequest request) {
    return request != null
        && HttpMethod.POST.matches(request.getMethod())
        && request.getRequestURI() != null
        && LOGOUT_REQUEST_MATCHER.matches(request);
  }
}
