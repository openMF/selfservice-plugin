/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.security.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.apache.fineract.selfservice.registration.SelfServiceApiConstants;
import org.apache.fineract.selfservice.testing.support.SelfServiceIntegrationTestBase;
import org.apache.fineract.selfservice.testing.support.SelfServiceTestUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;

/**
 * {@code PUT /v1/self/user} against a real Fineract + PostgreSQL started by Testcontainers.
 *
 * <p>Self-service users live in {@code m_appselfservice_user}; back-office users live in {@code
 * m_appuser}. The two tables have independent ids, so the password change must act on the
 * self-service row and never on a back-office row that happens to have the same id.
 */
class SelfUserPasswordChangeIntegrationTest extends SelfServiceIntegrationTestBase {

  private static final String DATE_FORMAT = "dd MMMM yyyy";
  private static final String CP = SelfServiceTestUtils.CONTEXT_PATH + "/api/v1";
  private static final String OLD_PASSWORD = "password";
  private static final String NEW_PASSWORD = "Blue-Horizon7!";
  private static final String STEP_UP_SERVICE = "SELF_SERVICE_STEP_UP";
  private static final String INVALIDATE_SESSIONS_ON_PASSWORD_CHANGE =
      "invalidateSessionsOnPasswordChange";

  private static Integer roleId;
  private static Integer officeId;

  @BeforeAll
  static void seed() {
    roleId =
        given(admin())
            .get(CP + "/roles")
            .then()
            .statusCode(200)
            .extract()
            .path(
                "find { it.name == '" + SelfServiceApiConstants.SELF_SERVICE_USER_ROLE + "' }.id");
    officeId = 1;
  }

  @Test
  @DisplayName("a self-service user that has no back-office twin can change their password")
  void selfServiceOnlyUser_canChangePassword_newWorks_oldStops() {
    String username = insertSelfServiceUser(false);
    String auth = loginHeader(username, OLD_PASSWORD);

    Response response = put(auth, passwordBody(NEW_PASSWORD, NEW_PASSWORD));

    assertEquals(200, response.statusCode(), response.asString());
    assertEquals(true, response.path("changes.password"));
    assertNotNull(response.path("resourceId"));
    String body = response.asString();
    assertFalse(body.contains(NEW_PASSWORD), "the password must never be echoed");
    assertFalse(body.contains(selfServicePasswordHash(username)), "nor its hash");

    assertEquals(
        401,
        SelfServiceTestUtils.authenticate(getFineractPort(), username, OLD_PASSWORD).statusCode());
    assertEquals(
        200,
        SelfServiceTestUtils.authenticate(getFineractPort(), username, NEW_PASSWORD).statusCode());
  }

  @Test
  @DisplayName("a back-office user with the same id is not touched")
  void backOfficeUserWithTheSameId_isNotChanged() {
    String username = insertSelfServiceUser(true);
    long sharedId = selfServiceId(username);
    String victimPasswordBefore =
        querySingleValueInPostgres("SELECT password FROM m_appuser WHERE id = " + sharedId);
    String victimUsername =
        querySingleValueInPostgres("SELECT username FROM m_appuser WHERE id = " + sharedId);
    assertNotEquals(username, victimUsername, "the fixture needs two different people");
    String auth = loginHeader(username, OLD_PASSWORD);

    Response response = put(auth, passwordBody(NEW_PASSWORD, NEW_PASSWORD));

    assertEquals(200, response.statusCode(), response.asString());
    assertEquals(
        victimPasswordBefore,
        querySingleValueInPostgres("SELECT password FROM m_appuser WHERE id = " + sharedId),
        "the back-office user's password must not change");
    assertEquals(
        200,
        SelfServiceTestUtils.authenticate(getFineractPort(), username, NEW_PASSWORD).statusCode());
    assertEquals(
        401,
        SelfServiceTestUtils.authenticate(getFineractPort(), username, OLD_PASSWORD).statusCode());
  }

  @Test
  @DisplayName("the change is rejected before anything is saved when the request is wrong")
  void invalidRequests_changeNothing() {
    String username = insertSelfServiceUser(false);
    String auth = loginHeader(username, OLD_PASSWORD);
    String before = selfServicePasswordHash(username);

    assertEquals(400, put(auth, passwordBody(NEW_PASSWORD, "different")).statusCode());
    assertEquals(400, put(auth, Map.of("password", NEW_PASSWORD)).statusCode());
    assertEquals(400, put(auth, passwordBody(" ", " ")).statusCode());
    Map<String, Object> extra = passwordBody(NEW_PASSWORD, NEW_PASSWORD);
    extra.put("username", "someone-else");
    assertEquals(400, put(auth, extra).statusCode());

    assertEquals(before, selfServicePasswordHash(username));
    assertEquals(
        200,
        SelfServiceTestUtils.authenticate(getFineractPort(), username, OLD_PASSWORD).statusCode());
  }

  @Test
  @DisplayName("without a login the endpoint is closed")
  void unauthenticated_isRejected() {
    Response response =
        given(SelfServiceTestUtils.requestSpec(getFineractPort()))
            .body(passwordBody(NEW_PASSWORD, NEW_PASSWORD))
            .put(CP + "/self/user");
    assertTrue(response.statusCode() == 401 || response.statusCode() == 403, response.asString());
  }

  @Test
  @DisplayName("issuing tokens waits for the user row lock before replacing the token set")
  void tokenGeneration_waitsForTheUserRowLock() throws Exception {
    String username = insertSelfServiceUser(false);
    long userId = selfServiceId(username);

    // Hold the same pessimistic write lock that invalidateAllForUser() takes. A login that has
    // already authenticated must block before it deletes or creates any token.
    try (Connection lockConnection =
        DriverManager.getConnection(
            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())) {
      lockConnection.setAutoCommit(false);
      lockUserRow(lockConnection, userId);

      ExecutorService loginExecutor = Executors.newSingleThreadExecutor();
      try {
        Future<Response> login =
            loginExecutor.submit(
                () -> SelfServiceTestUtils.authenticate(getFineractPort(), username, OLD_PASSWORD));

        awaitWaitingForUserRowLock(lockConnection);
        assertFalse(
            login.isDone(),
            "login must not replace tokens while another transaction holds the user row lock");

        lockConnection.rollback();

        Response response = login.get(30, TimeUnit.SECONDS);
        assertEquals(200, response.statusCode(), response.asString());
      } finally {
        loginExecutor.shutdownNow();
      }
    }

    assertEquals(
        2,
        Integer.parseInt(
            querySingleValueInPostgres(
                "SELECT count(*) FROM self_service_auth_token WHERE user_id = " + userId)),
        "a successful login stores exactly one access and one refresh token");
  }

  @Test
  @DisplayName("a login verified against the old password is rejected when a reset commits first")
  void loginVerifiedBeforeReset_cannotIssueTokensAfterResetCommits() throws Exception {
    String username = insertSelfServiceUser(false);
    long userId = selfServiceId(username);

    try (Connection lockConnection =
        DriverManager.getConnection(
            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())) {
      lockConnection.setAutoCommit(false);
      lockUserRow(lockConnection, userId);

      ExecutorService loginExecutor = Executors.newSingleThreadExecutor();
      try {
        // The provider verifies OLD_PASSWORD, then blocks acquiring the user row lock in
        // generateTokensForAuthenticatedUser.
        Future<Response> login =
            loginExecutor.submit(
                () -> SelfServiceTestUtils.authenticate(getFineractPort(), username, OLD_PASSWORD));

        awaitWaitingForUserRowLock(lockConnection);

        // A password reset commits NEW_PASSWORD while the login waits for the lock.
        updatePasswordHash(lockConnection, userId, NEW_PASSWORD);
        lockConnection.commit();

        Response response = login.get(30, TimeUnit.SECONDS);
        assertEquals(
            401,
            response.statusCode(),
            "the stale login must be rejected after the password changed: " + response.asString());
      } finally {
        loginExecutor.shutdownNow();
      }
    }

    assertEquals(
        "0",
        querySingleValueInPostgres(
            "SELECT count(*) FROM self_service_auth_token WHERE user_id = " + userId),
        "a rejected stale login must not store any access or refresh token");
    assertEquals(
        401,
        SelfServiceTestUtils.authenticate(getFineractPort(), username, OLD_PASSWORD).statusCode());
    assertEquals(
        200,
        SelfServiceTestUtils.authenticate(getFineractPort(), username, NEW_PASSWORD).statusCode(),
        "the reset itself must have committed a usable password");
  }

  @Test
  @DisplayName("a password change revokes the access token of the login that preceded it")
  void passwordChange_revokesAccessTokensIssuedBeforeTheChange() {
    // This test is about revocation, so it must not depend on the tenant's current step-up
    // setting. Force the flag on and restore whatever was configured before, even on failure.
    final String previousInvalidateSessions =
        stepUpProperty(INVALIDATE_SESSIONS_ON_PASSWORD_CHANGE);
    setStepUpProperty(INVALIDATE_SESSIONS_ON_PASSWORD_CHANGE, "true");
    try {
      String username = insertSelfServiceUser(false);
      Response login = SelfServiceTestUtils.authenticate(getFineractPort(), username, OLD_PASSWORD);
      assertEquals(200, login.statusCode(), login.asString());
      String accessToken = login.<String>path("base64EncodedAuthenticationKey");

      assertEquals(
          200, selfClients(accessToken).statusCode(), "the token is valid before the change");
      assertEquals(
          200,
          put("Basic " + accessToken, passwordBody(NEW_PASSWORD, NEW_PASSWORD)).statusCode(),
          "the pre-change token authorizes the change");

      Response afterChange = selfClients(accessToken);
      assertTrue(
          afterChange.statusCode() == 401 || afterChange.statusCode() == 403,
          "the pre-change access token must be revoked: " + afterChange.asString());
    } finally {
      restoreStepUpProperty(INVALIDATE_SESSIONS_ON_PASSWORD_CHANGE, previousInvalidateSessions);
    }
  }

  // ---------------------------------------------------------------------------------------------

  private static void updatePasswordHash(Connection connection, long userId, String rawPassword)
      throws Exception {
    try (PreparedStatement statement =
        connection.prepareStatement("UPDATE m_appselfservice_user SET password = ? WHERE id = ?")) {
      // A real password change stores a delegating-encoder hash such as "{bcrypt}$2a$..."; a bare
      // BCrypt hash has no "{id}" prefix, so the application's DelegatingPasswordEncoder cannot
      // match it (and would answer 500 instead of rejecting the stale credentials with 401).
      statement.setString(
          1, PasswordEncoderFactories.createDelegatingPasswordEncoder().encode(rawPassword));
      statement.setLong(2, userId);
      assertEquals(1, statement.executeUpdate(), "the fixture user row must be updated");
    }
  }

  /**
   * Reads a step-up setting from {@code c_external_service_properties}. Optional settings such as
   * the password-change revocation flag are not seeded, so an absent row reads as an empty string.
   */
  private static String stepUpProperty(String name) {
    return querySingleValueInPostgres(
        "SELECT p.value FROM c_external_service_properties p JOIN c_external_service s ON"
            + " p.external_service_id = s.id WHERE s.name = '"
            + STEP_UP_SERVICE
            + "' AND p.name = '"
            + name
            + "'");
  }

  /**
   * Upserts a step-up setting. The password-change revocation flag is not seeded by Liquibase, so a
   * plain UPDATE would silently do nothing and this test would fall back to the tenant default.
   * There is no unique constraint on {@code (external_service_id, name)}, so the insert is guarded
   * with {@code NOT EXISTS} instead of {@code ON CONFLICT}.
   */
  private static void setStepUpProperty(String name, String value) {
    executeSqlInPostgres(
        "UPDATE c_external_service_properties SET value = %s WHERE name = %s AND"
            + " external_service_id = (SELECT id FROM c_external_service WHERE name = %s);"
            + " INSERT INTO c_external_service_properties (external_service_id, name, value)"
            + " SELECT s.id, %s, %s FROM c_external_service s WHERE s.name = %s AND NOT EXISTS"
            + " (SELECT 1 FROM c_external_service_properties p WHERE p.external_service_id = s.id"
            + " AND p.name = %s);",
        value, name, STEP_UP_SERVICE, name, value, STEP_UP_SERVICE, name);
  }

  /** Puts the setting back exactly as it was, deleting it again when it did not exist before. */
  private static void restoreStepUpProperty(String name, String previousValue) {
    if (previousValue == null || previousValue.isEmpty()) {
      executeSqlInPostgres(
          "DELETE FROM c_external_service_properties WHERE name = %s AND external_service_id ="
              + " (SELECT id FROM c_external_service WHERE name = %s);",
          name, STEP_UP_SERVICE);
    } else {
      setStepUpProperty(name, previousValue);
    }
  }

  private static Response selfClients(String accessToken) {
    return given(SelfServiceTestUtils.requestSpec(getFineractPort()))
        .header("Authorization", "Basic " + accessToken)
        .get(CP + "/self/clients");
  }

  private static void lockUserRow(Connection connection, long userId) throws Exception {
    try (PreparedStatement statement =
        connection.prepareStatement(
            "SELECT id FROM m_appselfservice_user WHERE id = ? FOR UPDATE")) {
      statement.setLong(1, userId);
      try (ResultSet row = statement.executeQuery()) {
        assertTrue(row.next(), "the fixture user row must exist before it can be locked");
      }
    }
  }

  /**
   * Waits until a backend is actually blocked by the row lock held by {@code lockConnection}.
   *
   * <p>PostgreSQL stores row-level locks on disk and does not normally expose them through a {@code
   * pg_locks} relation join: a waiter usually appears as waiting for the holder's permanent
   * transaction id ({@code relation} is {@code NULL}). The reliable check is to ask {@code
   * pg_blocking_pids()} whether the holder's backend is blocking another session, so this also
   * proves the waiter is blocked by the same connection that locked the user row.
   */
  private static void awaitWaitingForUserRowLock(Connection lockConnection) throws Exception {
    final long lockHolderPid;
    try (PreparedStatement statement = lockConnection.prepareStatement("SELECT pg_backend_pid()");
        ResultSet row = statement.executeQuery()) {
      assertTrue(row.next(), "the lock connection must report its backend pid");
      lockHolderPid = row.getLong(1);
    }

    long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
    while (System.nanoTime() < deadline) {
      String waiting =
          querySingleValueInPostgres(
              """
              SELECT count(*)
              FROM pg_stat_activity activity
              WHERE activity.datname = current_database()
                AND activity.pid <> pg_backend_pid()
                AND activity.wait_event_type = 'Lock'
                AND %d = ANY (pg_blocking_pids(activity.pid))
              """
                  .formatted(lockHolderPid));
      if (!"0".equals(waiting)) {
        return;
      }
      Thread.sleep(100);
    }
    fail("login never waited for the user row lock");
  }

  /** One client per user: a client can be linked to a single self-service user. */
  private static Integer createClient() {
    String today =
        LocalDate.now(ZoneId.of("UTC"))
            .format(DateTimeFormatter.ofPattern(DATE_FORMAT, Locale.ENGLISH));
    Map<String, Object> client = new HashMap<>();
    client.put("officeId", 1);
    client.put("legalFormId", 1);
    client.put("firstname", "Pwd");
    client.put("lastname", UUID.randomUUID().toString().substring(0, 8));
    client.put("dateFormat", DATE_FORMAT);
    client.put("locale", "en_GB");
    client.put("active", true);
    client.put("activationDate", today);
    return given(admin())
        .body(client)
        .post(CP + "/clients")
        .then()
        .statusCode(200)
        .extract()
        .path("clientId");
  }

  private static Response put(String authHeader, Map<String, Object> body) {
    return given(SelfServiceTestUtils.requestSpec(getFineractPort()))
        .header("Authorization", authHeader)
        .body(body)
        .put(CP + "/self/user");
  }

  private static Map<String, Object> passwordBody(String password, String repeat) {
    Map<String, Object> body = new HashMap<>();
    body.put("password", password);
    body.put("repeatPassword", repeat);
    return body;
  }

  private static RequestSpecification admin() {
    return SelfServiceTestUtils.requestSpecWithAuth(getFineractPort(), "mifos", "password");
  }

  private static String loginHeader(String username, String password) {
    Response response = SelfServiceTestUtils.authenticate(getFineractPort(), username, password);
    assertEquals(200, response.statusCode(), response.asString());
    return "Basic " + response.<String>path("base64EncodedAuthenticationKey");
  }

  private static long selfServiceId(String username) {
    return Long.parseLong(
        querySingleValueInPostgres(
            "SELECT id FROM m_appselfservice_user WHERE username = " + sqlLiteral(username)));
  }

  private static String selfServicePasswordHash(String username) {
    return querySingleValueInPostgres(
        "SELECT password FROM m_appselfservice_user WHERE username = " + sqlLiteral(username));
  }

  /**
   * Inserts a self-service user whose password is "password". With {@code withBackOfficeTwin} a
   * different back-office user (another username) gets the very same id, which is what two
   * independent id sequences produce in practice.
   */
  private static String insertSelfServiceUser(boolean withBackOfficeTwin) {
    Integer clientId = createClient();
    String username = "sspw_" + UUID.randomUUID().toString().substring(0, 8);
    String twinSql =
        withBackOfficeTwin
            ? """
            INSERT INTO m_appuser(
                id, office_id, username, password, email, firstname, lastname, is_deleted,
                nonexpired, nonlocked, nonexpired_credentials, enabled, firsttime_login_remaining
            )
            SELECT id, %1$s, %2$s, 'victim-hash-that-must-not-change', %3$s,
                'Back', 'Office', false, true, true, true, true, false
            FROM new_id;
            """
                .formatted(
                    sqlLiteral(officeId),
                    sqlLiteral("bo_" + username),
                    sqlLiteral("bo_" + username + "@fineract.org"))
            : "";
    executeSqlInPostgres(
        """
        CREATE TEMP TABLE new_id ON COMMIT DROP AS
        SELECT GREATEST(
            COALESCE((SELECT MAX(id) FROM m_appuser), 0),
            COALESCE((SELECT MAX(id) FROM m_appselfservice_user), 0)
        ) + 1 AS id;

        %1$s

        INSERT INTO m_appselfservice_user(
            id, office_id, username, password, email, firstname, lastname, is_deleted,
            nonexpired, nonlocked, nonexpired_credentials, enabled, firsttime_login_remaining,
            password_never_expires, is_self_service_user, password_reset_required
        )
        SELECT id, %2$s, %3$s, (SELECT password FROM m_appuser WHERE username = 'mifos' LIMIT 1),
            %4$s, 'SS', 'PASSWORD', false, true, true, true, true, false, true, true, false
        FROM new_id;

        INSERT INTO m_appselfservice_user_role(appuser_id, role_id)
        SELECT id, %5$s FROM new_id;

        INSERT INTO m_selfservice_user_client_mapping(appuser_id, client_id)
        SELECT id, %6$s FROM new_id;

        SELECT setval(
            pg_get_serial_sequence('m_appselfservice_user', 'id'),
            (SELECT MAX(id) FROM m_appselfservice_user)
        );
        SELECT setval(
            pg_get_serial_sequence('m_appuser', 'id'),
            GREATEST(
                (SELECT MAX(id) FROM m_appuser),
                (SELECT MAX(id) FROM m_appselfservice_user)
            )
        );
        """
            .formatted(
                twinSql,
                sqlLiteral(officeId),
                sqlLiteral(username),
                sqlLiteral(username + "@fineract.org"),
                sqlLiteral(roleId),
                sqlLiteral(clientId)));
    return username;
  }
}
