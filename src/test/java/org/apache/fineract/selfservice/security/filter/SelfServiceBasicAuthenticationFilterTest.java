/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.security.filter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.AuthenticationEntryPoint;

class SelfServiceBasicAuthenticationFilterTest {

  @Test
  void onSuccessfulAuthentication_doesNotThrow_withAppSelfServiceUserPrincipal() {
    HttpServletRequest request = mock(HttpServletRequest.class);
    HttpServletResponse response = mock(HttpServletResponse.class);
    Authentication auth = mock(Authentication.class);
    AppSelfServiceUser selfServiceUser = mock(AppSelfServiceUser.class);
    when(auth.getPrincipal()).thenReturn(selfServiceUser);

    SelfServiceBasicAuthenticationFilter filter =
        new SelfServiceBasicAuthenticationFilter(
            mock(AuthenticationManager.class),
            mock(AuthenticationEntryPoint.class),
            null,
            null,
            null,
            null,
            null,
            null);

    assertThatCode(() -> filter.onSuccessfulAuthentication(request, response, auth))
        .doesNotThrowAnyException();
  }

  @Test
  void authenticationConverter_allowsExpiredTokenOnlyForPostLogout() {
    SelfServiceAuthenticationConverter converter = new SelfServiceAuthenticationConverter();
    String header =
        "Basic "
            + Base64.getEncoder().encodeToString("access-token".getBytes(StandardCharsets.UTF_8));

    MockHttpServletRequest postApiLogout =
        new MockHttpServletRequest("POST", "/api/v1/self/authentication/logout");
    postApiLogout.addHeader("Authorization", header);
    assertThat(
            ((SelfServiceTokenAuthenticationToken) converter.convert(postApiLogout))
                .isAllowExpired())
        .isTrue();

    MockHttpServletRequest postLogout =
        new MockHttpServletRequest("POST", "/v1/self/authentication/logout");
    postLogout.addHeader("Authorization", header);
    assertThat(
            ((SelfServiceTokenAuthenticationToken) converter.convert(postLogout)).isAllowExpired())
        .isTrue();

    MockHttpServletRequest postContextLogout =
        new MockHttpServletRequest("POST", "/fineract-provider/api/v1/self/authentication/logout");
    postContextLogout.setContextPath("/fineract-provider");
    postContextLogout.addHeader("Authorization", header);
    assertThat(
            ((SelfServiceTokenAuthenticationToken) converter.convert(postContextLogout))
                .isAllowExpired())
        .isTrue();

    for (MockHttpServletRequest nonLogout :
        new MockHttpServletRequest[] {
          new MockHttpServletRequest("GET", "/api/v1/self/authentication/logout"),
          new MockHttpServletRequest("GET", "/api/v1/self/clients"),
          new MockHttpServletRequest("POST", "/api/v1/self/accounttransfers/confirm"),
          new MockHttpServletRequest("POST", "/api/v1/self/authentication/token")
        }) {
      nonLogout.addHeader("Authorization", header);
      assertThat(
              ((SelfServiceTokenAuthenticationToken) converter.convert(nonLogout)).isAllowExpired())
          .isFalse();
    }
  }
}
