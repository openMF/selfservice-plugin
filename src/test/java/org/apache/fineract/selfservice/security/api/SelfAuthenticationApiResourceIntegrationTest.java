/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.security.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.restassured.response.Response;
import java.util.UUID;
import org.apache.fineract.selfservice.registration.SelfServiceApiConstants;
import org.apache.fineract.selfservice.testing.support.SelfServiceIntegrationTestBase;
import org.apache.fineract.selfservice.testing.support.SelfServiceTestUtils;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration Test ensuring the Spring Context starts, Testcontainers database connects, and
 * RestAssured correctly maps HTTP traffic to the embedded Fineract endpoints.
 *
 * <p>Named *IntegrationTest.java so it is executed during the Failsafe 'verify' phase.
 */
class SelfAuthenticationApiResourceIntegrationTest extends SelfServiceIntegrationTestBase {

  private static final String REFRESH_PATH = SelfServiceTestUtils.SELF_AUTH_PATH + "/token";
  private static final String LOGOUT_PATH = SelfServiceTestUtils.SELF_AUTH_PATH + "/logout";

  @Test
  @DisplayName("POST /v1/self/authentication with missing credentials returns 400")
  void authenticate_missingCredentials_returns400() {
    // Proves the web server is up and the endpoint rejects empty credentials with a validation
    // error
    String emptyBody = "{}";

    given(SelfServiceTestUtils.requestSpec(getFineractPort()))
        .body(emptyBody)
        .when()
        .post(SelfServiceTestUtils.SELF_AUTH_PATH)
        .then()
        .statusCode(400);
  }

  @Test
  @DisplayName("POST /v1/self/authentication with invalid credentials returns 401 Unauthorized")
  void authenticate_invalidCredentials_returns401() {
    // Proves that the Spring Security filter chain and the custom Self Service
    // Authentication provider are actively rejecting bad credentials
    String invalidBody = "{\"username\":\"fakeUser\",\"password\":\"fakePass\"}";

    given(SelfServiceTestUtils.requestSpec(getFineractPort()))
        .body(invalidBody)
        .when()
        .post(SelfServiceTestUtils.SELF_AUTH_PATH)
        .then()
        .statusCode(401);
  }

  @Test
  @DisplayName("POST /v1/self/authentication/token works without login, with the token from login")
  void refresh_withTheTokenFromLogin_worksWithoutLogin() {
    String username = insertSelfServiceUser();
    Response login = SelfServiceTestUtils.authenticate(getFineractPort(), username, "password");
    assertEquals(200, login.statusCode(), login.asString());
    String refreshToken = login.path("refreshToken");

    Response refresh = refresh("{\"refreshToken\":\"" + refreshToken + "\"}");
    assertEquals(200, refresh.statusCode(), refresh.asString());

    // The new access key works, and the old refresh token can not be used again.
    given(SelfServiceTestUtils.requestSpec(getFineractPort()))
        .header("Authorization", "Basic " + refresh.<String>path("base64EncodedAuthenticationKey"))
        .when()
        .get(SelfServiceTestUtils.SELF_CLIENTS_PATH)
        .then()
        .statusCode(200);
    assertEquals(401, refresh("{\"refreshToken\":\"" + refreshToken + "\"}").statusCode());
  }

  @Test
  @DisplayName("POST /v1/self/authentication/token without a token returns 400")
  void refresh_withoutToken_returns400() {
    assertEquals(400, refresh("{}").statusCode());
    assertEquals(400, refresh("{\"refreshToken\":\" \"}").statusCode());
  }

  @Test
  @DisplayName("POST /v1/self/authentication/token with an unknown token returns 401")
  void refresh_withUnknownToken_returns401() {
    assertEquals(401, refresh("{\"refreshToken\":\"bm90LWEtcmVhbC10b2tlbg==\"}").statusCode());
  }

  @Test
  @DisplayName(
      "POST /v1/self/authentication/logout revokes both the access token and the refresh token")
  void logout_revokesBothAccessAndRefreshTokens() {
    String username = insertSelfServiceUser();
    Response login = SelfServiceTestUtils.authenticate(getFineractPort(), username, "password");
    assertEquals(200, login.statusCode(), login.asString());
    String accessKey = login.path("base64EncodedAuthenticationKey");
    String refreshToken = login.path("refreshToken");

    Response logout =
        given(SelfServiceTestUtils.requestSpec(getFineractPort()))
            .header("Authorization", "Basic " + accessKey)
            .body("{}")
            .when()
            .post(LOGOUT_PATH);
    assertEquals(200, logout.statusCode(), logout.asString());
    assertEquals("success", logout.path("status"));
    assertEquals("Logged out successfully", logout.path("message"));

    // The old access token must be rejected.
    given(SelfServiceTestUtils.requestSpec(getFineractPort()))
        .header("Authorization", "Basic " + accessKey)
        .when()
        .get(SelfServiceTestUtils.SELF_CLIENTS_PATH)
        .then()
        .statusCode(401);

    // The old refresh token must not mint a new token pair after logout.
    assertEquals(401, refresh("{\"refreshToken\":\"" + refreshToken + "\"}").statusCode());
  }

  @Test
  @DisplayName(
      "POST /v1/self/authentication/logout accepts an expired access token and revokes its refresh"
          + " token")
  void logout_withExpiredAccessToken_revokesRefreshToken() {
    String username = insertSelfServiceUser();
    Response login = SelfServiceTestUtils.authenticate(getFineractPort(), username, "password");
    assertEquals(200, login.statusCode(), login.asString());
    String accessKey = login.path("base64EncodedAuthenticationKey");
    String refreshToken = login.path("refreshToken");

    executeSqlInPostgres(
        "UPDATE self_service_auth_token SET expires_at = NOW() - INTERVAL '1 hour' "
            + "WHERE username = %s AND token_type = 'ACCESS';",
        username);

    // Other self-service endpoints must still reject the expired access token.
    given(SelfServiceTestUtils.requestSpec(getFineractPort()))
        .header("Authorization", "Basic " + accessKey)
        .when()
        .get(SelfServiceTestUtils.SELF_CLIENTS_PATH)
        .then()
        .statusCode(401);

    // Logout must still accept the previously issued expired access token and revoke the session.
    Response logout =
        given(SelfServiceTestUtils.requestSpec(getFineractPort()))
            .header("Authorization", "Basic " + accessKey)
            .body("{}")
            .when()
            .post(LOGOUT_PATH);
    assertEquals(200, logout.statusCode(), logout.asString());
    assertEquals("success", logout.path("status"));
    assertEquals("Logged out successfully", logout.path("message"));

    // The old refresh token must be rejected after logout.
    assertEquals(401, refresh("{\"refreshToken\":\"" + refreshToken + "\"}").statusCode());

    // Once revoked, the expired access token no longer exists in the DB and cannot authenticate
    // logout again.
    given(SelfServiceTestUtils.requestSpec(getFineractPort()))
        .header("Authorization", "Basic " + accessKey)
        .body("{}")
        .when()
        .post(LOGOUT_PATH)
        .then()
        .statusCode(401);
  }

  private static Response refresh(String body) {
    return given(SelfServiceTestUtils.requestSpec(getFineractPort()))
        .body(body)
        .when()
        .post(REFRESH_PATH);
  }

  /** Adds an active self-service user whose password is "password" and returns the username. */
  private static String insertSelfServiceUser() {
    String username = "ssref_" + UUID.randomUUID().toString().substring(0, 8);
    executeSqlInPostgres(
        """
        INSERT INTO m_appselfservice_user(
            office_id, username, password, email, firstname, lastname, is_deleted,
            nonexpired, nonlocked, nonexpired_credentials, enabled, firsttime_login_remaining,
            password_never_expires, is_self_service_user, password_reset_required
        )
        VALUES (1, %1$s, (SELECT password FROM m_appuser WHERE username = 'mifos' LIMIT 1),
            %2$s, 'SS', 'REFRESH', false, true, true, true, true, false, true, true, false);

        INSERT INTO m_appselfservice_user_role(appuser_id, role_id)
        SELECT u.id, r.id FROM m_appselfservice_user u, m_role r
        WHERE u.username = %1$s AND r.name = %3$s;
        """
            .formatted(
                sqlLiteral(username),
                sqlLiteral(username + "@fineract.org"),
                sqlLiteral(SelfServiceApiConstants.SELF_SERVICE_USER_ROLE)));
    return username;
  }
}
