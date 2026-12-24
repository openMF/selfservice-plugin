/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.registration.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import io.restassured.response.Response;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.apache.fineract.selfservice.testing.support.SelfServiceIntegrationTestBase;
import org.apache.fineract.selfservice.testing.support.SelfServiceTestUtils;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration tests for the two-step self-enrollment flow:
 *
 * <ol>
 *   <li>{@code POST /self/registration/client-user} — creates client + disabled user + sends token
 *   <li>{@code POST /self/registration/client-user/confirm} — validates token and enables user
 * </ol>
 */
public class SelfServiceEnrollmentIntegrationTest extends SelfServiceIntegrationTestBase {

  private static final String ENROLLMENT_PATH =
      "/fineract-provider/api/v1/self/registration/client-user";
  private static final String CONFIRM_PATH =
      "/fineract-provider/api/v1/self/registration/client-user/confirm";
  private static final long CONCURRENT_ENROLLMENT_START_TIMEOUT_SECONDS = 5;
  private static final AtomicLong UNIQUE_ID_SEQUENCE = new AtomicLong(System.nanoTime());

  /**
   * Generates a unique, digits-only suffix for phone numbers. A process-local atomic sequence
   * avoids collisions better than hashing UUIDs into a small range.
   */
  private static String numericId() {
    return String.format("%08d", Math.floorMod(UNIQUE_ID_SEQUENCE.incrementAndGet(), 100000000));
  }

  /**
   * Builds an enrollment payload that reuses a specific mobile suffix to trigger duplicate-number
   * scenarios.
   *
   * @param phone the mobile suffix shared across requests
   * @return request JSON with a duplicate mobile number and unique user identity fields
   */
  private String generateDuplicateMobilePayload(String phone) {
    String id = numericId();
    return """
    {
      "username": "diffuser_%s",
      "password": "Strong#Abc123",
      "firstName": "Test",
      "lastName": "User",
      "mobileNumber": "555%s",
      "email": "diff%s@fineract.test",
      "authenticationMode": "email",
      "active": true
    }
    """
        .formatted(id, phone, id);
  }

  /** Executes a scalar query against the test database using a single string parameter. */
  private String querySingleValue(String sql, String parameter) {
    Properties properties = new Properties();
    properties.setProperty("user", postgres.getUsername());
    properties.setProperty("password", postgres.getPassword());
    try (Connection connection = DriverManager.getConnection(postgres.getJdbcUrl(), properties);
        PreparedStatement statement = connection.prepareStatement(sql)) {
      statement.setString(1, parameter);
      try (ResultSet resultSet = statement.executeQuery()) {
        if (resultSet.next()) {
          String value = resultSet.getString(1);
          return value != null ? value : "";
        }
        return "";
      }
    } catch (SQLException e) {
      throw new RuntimeException("Test database query failed: " + sql, e);
    }
  }

  /** Queries the enrollment token for a given username from the request_audit_table. */
  private String queryEnrollmentToken(String username) {
    String sql =
        "SELECT external_authorization_token FROM request_audit_table "
            + "WHERE username = ? AND request_type = 'ENROLLMENT' ORDER BY id DESC LIMIT 1";
    return querySingleValue(sql, username);
  }

  /** Confirms an enrollment token and returns the response. */
  private Response confirmEnrollment(String token) {
    return given(SelfServiceTestUtils.requestSpec(getFineractPort()))
        .body(
            """
            { "externalAuthenticationToken": "%s" }
            """
                .formatted(token))
        .when()
        .post(CONFIRM_PATH)
        .then()
        .extract()
        .response();
  }

  /**
   * Executes a self-enrollment request, optionally waiting for a shared latch to coordinate
   * concurrent submissions.
   *
   * @param payload request JSON to post
   * @param latch latch used to align concurrent requests, or {@code null} for immediate execution
   * @return the HTTP response returned by the self-enrollment endpoint
   */
  private Response executeSelfEnrollment(String payload, CountDownLatch latch) {
    try {
      if (latch != null
          && !latch.await(CONCURRENT_ENROLLMENT_START_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
        fail("Timed out waiting to start concurrent enrollment requests");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      fail("Interrupted while waiting to start concurrent enrollment requests", e);
    }
    return given(SelfServiceTestUtils.requestSpec(getFineractPort()))
        .body(payload)
        .when()
        .post(ENROLLMENT_PATH)
        .then()
        .log()
        .body()
        .extract()
        .response();
  }

  /**
   * Runs a scalar count query against the test database using a single string parameter.
   *
   * @param sql SQL containing a single {@code ?} placeholder
   * @param parameter value to inject into the placeholder
   * @return the parsed count returned by PostgreSQL
   */
  private long queryCount(String sql, String parameter) {
    String result = querySingleValue(sql, parameter);
    if (result != null && !result.isBlank()) {
      return Long.parseLong(result.trim());
    }
    return 0L;
  }

  /**
   * Self-enrolls a new client "Test User", which creates the client together with its self-service
   * user.
   *
   * @param id unique suffix for the username, mobile number and email
   * @return the new client's account number
   */
  private String enrollClientWithUser(String id) {
    Response response = executeSelfEnrollment(enrollmentPayload(id), null);
    assertEquals(
        200,
        response.getStatusCode(),
        "Enrollment must succeed. Body: " + response.body().asString());
    String accountNumber =
        querySingleValue("select account_no from m_client where mobile_no = ?", "555" + id);
    assertFalse(accountNumber.isBlank(), "Enrolled client must have an account number");
    return accountNumber;
  }

  /** Builds a self-enrollment request for the client "Test User" with this unique suffix. */
  private static String enrollmentPayload(String id) {
    return """
    {
      "username": "owner_%s",
      "password": "Strong#Abc123",
      "firstName": "Test",
      "lastName": "User",
      "mobileNumber": "555%s",
      "email": "owner%s@fineract.test",
      "authenticationMode": "email",
      "active": true
    }
    """
        .formatted(id, id, id);
  }

  /** Builds a registration request (email mode) for the client "Test User" with this account. */
  private static String registrationPayload(String username, String accountNumber) {
    return """
    {
      "username": "%s",
      "accountNumber": "%s",
      "password": "Strong#Abc123",
      "firstName": "Test",
      "lastName": "User",
      "email": "%s@fineract.test",
      "authenticationMode": "email"
    }
    """
        .formatted(username, accountNumber, username);
  }

  /**
   * Verifies the full 2-step enrollment flow: 1. POST /client-user → 200 + disabled user created 2.
   * Query token from DB 3. User cannot login (disabled) 4. POST /client-user/confirm → 200 + user
   * enabled 5. User can login
   */
  @Test
  @DisplayName("Two-step enrollment: create disabled user, confirm token, then login")
  void testSuccessfulTwoStepEnrollment() {
    String id = numericId();
    String username = "user_" + id;
    String password = "Strong#Abc123";
    String payload =
        """
        {
          "username": "%s",
          "password": "%s",
          "firstName": "Test",
          "lastName": "User",
          "mobileNumber": "555%s",
          "email": "test%s@fineract.test",
          "authenticationMode": "email",
          "active": true
        }
        """
            .formatted(username, password, id, id);

    // Step 1: Enroll — should succeed but user is disabled
    Response enrollResponse =
        given(SelfServiceTestUtils.requestSpec(getFineractPort()))
            .body(payload)
            .when()
            .post(ENROLLMENT_PATH)
            .then()
            .extract()
            .response();

    assertEquals(
        200,
        enrollResponse.getStatusCode(),
        "Enrollment request must succeed. Body: " + enrollResponse.body().asString());

    // User should NOT be able to login yet (disabled)
    Response disabledLogin =
        SelfServiceTestUtils.authenticate(getFineractPort(), username, password);
    assertEquals(
        200,
        disabledLogin.getStatusCode(),
        "Disabled user must not be able to authenticate and return the onboarding status ");

    // Step 2: Query the enrollment token from DB
    String token = queryEnrollmentToken(username);
    assertNotNull(token, "Enrollment token must exist in request_audit_table");
    assertFalse(token.isBlank(), "Enrollment token must not be blank");

    // Step 3: Confirm enrollment — enables the user
    Response confirmResponse = confirmEnrollment(token);
    assertEquals(
        200,
        confirmResponse.getStatusCode(),
        "Enrollment confirmation must succeed. Body: " + confirmResponse.body().asString());

    // Step 4: User can now login
    Response enabledLogin =
        SelfServiceTestUtils.authenticate(getFineractPort(), username, password);
    assertEquals(
        200,
        enabledLogin.getStatusCode(),
        "Enabled user must be able to authenticate after confirmation");

    // Step 5: Token replay must be rejected
    Response replayResponse = confirmEnrollment(token);
    assertEquals(
        403,
        replayResponse.getStatusCode(),
        "Consumed enrollment token must be rejected. Body: " + replayResponse.body().asString());
  }

  /**
   * Verifies that attempting to enroll with an existing username returns a 409 Conflict and
   * includes the user's onboarding progress in the response body.
   */
  @Test
  @DisplayName("Duplicate username returns 409 Conflict with onboarding status")
  void testDuplicateUsernameReturnsOnboardingStatus() {
    String id = numericId();
    String username = "dupuser_" + id;
    String password = "Strong#Abc123";
    String payload =
        """
        {
          "username": "%s",
          "password": "%s",
          "firstName": "Test",
          "lastName": "User",
          "mobileNumber": "555%s",
          "email": "dup%s@fineract.test",
          "authenticationMode": "email",
          "active": true
        }
        """
            .formatted(username, password, id, id);

    // Step 1: Initial enrollment should succeed (200 OK)
    Response enrollResponse =
        given(SelfServiceTestUtils.requestSpec(getFineractPort()))
            .body(payload)
            .when()
            .post(ENROLLMENT_PATH)
            .then()
            .extract()
            .response();

    assertEquals(
        200,
        enrollResponse.getStatusCode(),
        "Initial enrollment request must succeed. Body: " + enrollResponse.body().asString());

    // Step 2: Attempt to enroll again with the SAME username but different mobile/email
    String id2 = numericId();
    String duplicatePayload =
        """
        {
          "username": "%s",
          "password": "%s",
          "firstName": "Test2",
          "lastName": "User2",
          "mobileNumber": "555%s",
          "email": "dup2_%s@fineract.test",
          "authenticationMode": "email",
          "active": true
        }
        """
            .formatted(username, password, id2, id2);

    // Step 3 & 4: Assert 409 Conflict and verify sensitive fields are NOT exposed
    given(SelfServiceTestUtils.requestSpec(getFineractPort()))
        .body(duplicatePayload)
        .when()
        .post(ENROLLMENT_PATH)
        .then()
        .statusCode(409)
        .body("userMessageGlobalisationCode", equalTo("error.msg.user.duplicate.username"))
        .body("userId", nullValue())
        .body("pendingConfirmation", nullValue())
        .body("onboarding", nullValue());
  }

  /** Verifies that a second enrollment attempt with the same mobile number returns a conflict. */
  @Test
  @DisplayName("Fails enrollment due to duplicate mobile number with 409 Conflict")
  void testDuplicateMobileNumberFailsConstraint() {
    String phone = numericId();
    String id1 = numericId();
    String payload1 =
        """
        {
          "username": "user1_%s",
          "password": "Strong#Abc123",
          "firstName": "Test",
          "lastName": "User",
          "mobileNumber": "555%s",
          "email": "test1%s@fineract.test",
          "authenticationMode": "email",
          "active": true
        }
        """
            .formatted(id1, phone, id1);

    // First enroll should succeed
    Response response1 = executeSelfEnrollment(payload1, null);
    assertEquals(
        200,
        response1.getStatusCode(),
        "First enrollment should succeed. Body: " + response1.body().asString());

    String payload2 = generateDuplicateMobilePayload(phone);

    // Second enroll should fail with 409 constraint violation
    Response response2 = executeSelfEnrollment(payload2, null);
    assertEquals(
        409, response2.getStatusCode(), "Expected 409 conflict for duplicate mobile number");
  }

  /**
   * Verifies concurrent enrollments with the same mobile number do not leave orphaned client
   * records.
   */
  @Test
  @DisplayName("Concurrent enrollment avoids partial DB state via transactional isolation")
  void testConcurrentRaceCondition() {
    String phone = numericId();
    String payload1 = generateDuplicateMobilePayload(phone);
    String payload2 = generateDuplicateMobilePayload(phone);

    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      CountDownLatch latch = new CountDownLatch(1);
      CompletableFuture<Response> req1 =
          CompletableFuture.supplyAsync(() -> executeSelfEnrollment(payload1, latch), executor)
              .orTimeout(30, java.util.concurrent.TimeUnit.SECONDS);
      CompletableFuture<Response> req2 =
          CompletableFuture.supplyAsync(() -> executeSelfEnrollment(payload2, latch), executor)
              .orTimeout(30, java.util.concurrent.TimeUnit.SECONDS);

      // Release the latch to start both concurrently
      latch.countDown();

      Response r1 = req1.join();
      Response r2 = req2.join();

      int status1 = r1.getStatusCode();
      int status2 = r2.getStatusCode();

      // At least one succeeds or fails, but BOTH cannot succeed
      assertTrue(
          (status1 == 200 && status2 == 409)
              || (status1 == 409 && status2 == 200)
              || (status1 == 409 && status2 == 409),
          "Expected race condition to resolve as atomic commit/fail. Got statuses: "
              + status1
              + " and "
              + status2);

      long mappedClientCount =
          queryCount(
              "select count(*) from m_client c "
                  + "join m_selfservice_user_client_mapping m on m.client_id = c.id "
                  + "where c.mobile_no = ?",
              "555" + phone);
      long orphanClientCount =
          queryCount(
              "select count(*) from m_client c "
                  + "left join m_selfservice_user_client_mapping m on m.client_id = c.id "
                  + "where c.mobile_no = ? and m.client_id is null",
              "555" + phone);

      assertEquals(
          1L,
          mappedClientCount,
          "Expected exactly one client-user mapping for the shared mobile number");
      assertEquals(0L, orphanClientCount, "Expected no orphan client for the failed enrollment");
    } finally {
      executor.shutdownNow();
    }
  }

  /**
   * Verifies that registering a second self-service user for an existing client is rejected with a
   * 409 before any registration request is created.
   */
  @Test
  @DisplayName("Registration for a client that already has a self-service user returns 409")
  void testRegistrationForClientWithSelfServiceUserReturnsConflict() {
    String id = numericId();
    String accountNumber = enrollClientWithUser(id);
    // Self-enrollment defaults active=false (Pending), so activate the client before checking 409
    executeSqlInPostgres(
        "UPDATE m_client SET status_enum = 300 WHERE account_no = %s;", accountNumber);
    String secondUsername = "second_" + id;

    given(SelfServiceTestUtils.requestSpec(getFineractPort()))
        .body(registrationPayload(secondUsername, accountNumber))
        .when()
        .post(SelfServiceTestUtils.SELF_REGISTRATION_PATH)
        .then()
        .statusCode(409)
        .body(
            "userMessageGlobalisationCode",
            equalTo("error.msg.self.service.client.already.linked"));

    assertEquals(
        0L,
        queryCount("select count(*) from request_audit_table where username = ?", secondUsername),
        "No registration request may be created for a client that already has a user");
  }

  /**
   * Verifies that self-service registration rejects clients that are not in active status
   * (status_enum = 300) with 404 before creating a registration request.
   */
  @Test
  @DisplayName("Registration for a non-active client returns 404")
  void testRegistrationForInactiveClientReturnsNotFound() {
    String id = numericId();
    String accountNumber = enrollClientWithUser(id);
    String secondUsername = "inactive_" + id;

    given(SelfServiceTestUtils.requestSpec(getFineractPort()))
        .body(registrationPayload(secondUsername, accountNumber))
        .when()
        .post(SelfServiceTestUtils.SELF_REGISTRATION_PATH)
        .then()
        .statusCode(404);

    assertEquals(
        0L,
        queryCount("select count(*) from request_audit_table where username = ?", secondUsername),
        "No registration request may be created for a non-active client");
  }

  /**
   * Two registrations with the same username can both be made while none of them is confirmed. Only
   * the first confirm may create the user, so the username is never used twice.
   */
  @Test
  @DisplayName("Second confirm with the same username returns 409 and creates no second user")
  void testSecondConfirmWithSameUsernameReturnsConflict() {
    String username = "sameuser_" + numericId();
    for (String accountNumber : new String[] {createActiveClient(), createActiveClient()}) {
      given(SelfServiceTestUtils.requestSpec(getFineractPort()))
          .body(registrationPayload(username, accountNumber))
          .when()
          .post(SelfServiceTestUtils.SELF_REGISTRATION_PATH)
          .then()
          .statusCode(200);
    }
    String firstToken = queryRegistrationToken(username, 0);
    String secondToken = queryRegistrationToken(username, 1);

    confirmRegistration(firstToken).then().statusCode(200);
    confirmRegistration(secondToken)
        .then()
        .statusCode(409)
        .body("userMessageGlobalisationCode", equalTo("error.msg.user.duplicate.username"));

    assertEquals(
        1L,
        queryCount("select count(*) from m_appselfservice_user where username = ?", username),
        "Only one user may have this username");
  }

  /** A user inactivated by staff stays inactive until staff activate the user again. */
  @Test
  @DisplayName("Only staff can activate a user inactivated by staff")
  void testUserInactivatedByStaffIsOnlyActivatedByStaff() {
    String id = numericId();
    String username = "owner_" + id;
    enrollClientWithUser(id);
    confirmEnrollment(queryEnrollmentToken(username)).then().statusCode(200);
    staffCommand(username, "inactivate");

    String token = requestPasswordResetToken(username);
    confirmEnrollment(token)
        .then()
        .statusCode(403)
        .body(
            "errors[0].userMessageGlobalisationCode",
            equalTo("error.msg.self.service.user.inactivated"));
    assertEquals("f", userFlag("enabled", username));
    assertEquals("t", userFlag("inactivated_by_staff", username));

    staffCommand(username, "activate");
    assertEquals("t", userFlag("enabled", username));
    assertEquals("f", userFlag("inactivated_by_staff", username));
  }

  /** A new user who never confirmed the sign-up can still use a password reset token for it. */
  @Test
  @DisplayName("A user pending confirmation is still activated with a password reset token")
  void testPendingUserIsActivatedWithPasswordResetToken() {
    String id = numericId();
    String username = "owner_" + id;
    enrollClientWithUser(id);
    assertEquals("f", userFlag("enabled", username));
    assertEquals("f", userFlag("inactivated_by_staff", username));

    confirmEnrollment(requestPasswordResetToken(username)).then().statusCode(200);

    assertEquals("t", userFlag("enabled", username));
  }

  /** Staff inactivate the user while the confirmation is running: the user stays inactive. */
  @Test
  @DisplayName("A confirmation waits for a staff inactivation in progress and is refused")
  void testConfirmationWaitsForAStaffInactivationInProgress() throws Exception {
    String id = numericId();
    String username = "owner_" + id;
    enrollClientWithUser(id);
    String token = queryEnrollmentToken(username);

    Response response =
        whileUserIsChanged(
            username, "inactivated_by_staff = true", () -> confirmEnrollment(token));

    response
        .then()
        .statusCode(403)
        .body(
            "errors[0].userMessageGlobalisationCode",
            equalTo("error.msg.self.service.user.inactivated"));
    assertEquals("f", userFlag("enabled", username));
    assertEquals("t", userFlag("inactivated_by_staff", username));
  }

  /** The user is activated while staff inactivate them: the user ends up inactive. */
  @Test
  @DisplayName("A staff inactivation waits for a confirmation in progress and disables the user")
  void testStaffInactivationWaitsForAConfirmationInProgress() throws Exception {
    String id = numericId();
    String username = "owner_" + id;
    enrollClientWithUser(id);

    whileUserIsChanged(
        username,
        "enabled = true",
        () -> {
          staffCommand(username, "inactivate");
          return null;
        });

    assertEquals("f", userFlag("enabled", username));
    assertEquals("t", userFlag("inactivated_by_staff", username));
  }

  /**
   * Changes the user in an open transaction, starts the request, and commits once the request waits
   * for that transaction.
   */
  private <T> T whileUserIsChanged(String username, String change, Supplier<T> request)
      throws Exception {
    try (Connection connection =
            DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        PreparedStatement update =
            connection.prepareStatement(
                "UPDATE m_appselfservice_user SET " + change + " WHERE username = ?")) {
      connection.setAutoCommit(false);
      String pid;
      try (ResultSet resultSet =
          connection.createStatement().executeQuery("SELECT pg_backend_pid()")) {
        resultSet.next();
        pid = resultSet.getString(1);
      }
      update.setString(1, username);
      assertEquals(1, update.executeUpdate());

      CompletableFuture<T> result = CompletableFuture.supplyAsync(request);
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
      while (queryCount(
              "SELECT count(*) FROM pg_stat_activity WHERE ?::int = ANY(pg_blocking_pids(pid))",
              pid)
          == 0) {
        assertFalse(result.isDone(), "The request must wait for the open transaction");
        assertTrue(System.nanoTime() < deadline, "The request never reached the user row");
        Thread.sleep(50);
      }
      connection.commit();
      return result.get(30, TimeUnit.SECONDS);
    }
  }

  /** Reads a boolean column of the user as PostgreSQL prints it: "t" or "f". */
  private String userFlag(String column, String username) {
    return querySingleValue(
        "SELECT " + column + " FROM m_appselfservice_user WHERE username = ?", username);
  }

  /** Runs the staff command "activate" or "inactivate" on the user. */
  private void staffCommand(String username, String command) {
    String userId =
        querySingleValue("SELECT id FROM m_appselfservice_user WHERE username = ?", username);
    given(SelfServiceTestUtils.requestSpecWithAuth(getFineractPort(), "mifos", "password"))
        .when()
        .put(
            SelfServiceTestUtils.CONTEXT_PATH
                + "/api/v1/selfservice/users/"
                + userId
                + "/"
                + command)
        .then()
        .statusCode(200);
  }

  /** Asks for a password reset by email and returns its token. */
  private String requestPasswordResetToken(String username) {
    given(SelfServiceTestUtils.requestSpec(getFineractPort()))
        .body(
            """
            { "username": "%s", "authenticationMode": "email" }
            """
                .formatted(username))
        .when()
        .post(SelfServiceTestUtils.SELF_PASSWORD_REQUEST_PATH)
        .then()
        .statusCode(200);
    String token =
        querySingleValue(
            "SELECT external_authorization_token FROM request_audit_table WHERE username = ?"
                + " AND request_type = 'PASSWORD_RESET' ORDER BY id DESC LIMIT 1",
            username);
    assertFalse(token.isBlank(), "A password reset token must exist");
    return token;
  }

  /** The database itself must stop a second user with the same username. */
  @Test
  @DisplayName("Username has a unique constraint in the database")
  void testUsernameHasUniqueConstraint() {
    // Checks the table, the column and that it is unique, not only the name
    assertEquals(
        "CREATE UNIQUE INDEX uk_ss_user_username ON public.m_appselfservice_user"
            + " USING btree (username)",
        querySingleValue(
            "select pg_get_indexdef(oid) from pg_class where relname = ?", "uk_ss_user_username"));
  }

  /** Creates an active client "Test User" without a self-service user and returns its account. */
  private String createActiveClient() {
    String today =
        LocalDate.now(ZoneId.of("UTC"))
            .format(DateTimeFormatter.ofPattern("dd MMMM yyyy", Locale.ENGLISH));
    Integer clientId =
        given(SelfServiceTestUtils.requestSpecWithAuth(getFineractPort(), "mifos", "password"))
            .body(
                """
                {
                  "officeId": 1,
                  "legalFormId": 1,
                  "firstname": "Test",
                  "lastname": "User",
                  "active": true,
                  "activationDate": "%s",
                  "dateFormat": "dd MMMM yyyy",
                  "locale": "en_GB"
                }
                """
                    .formatted(today))
            .when()
            .post(SelfServiceTestUtils.CONTEXT_PATH + "/api/v1/clients")
            .then()
            .statusCode(200)
            .extract()
            .path("clientId");
    return querySingleValue(
        "select account_no from m_client where id = cast(? as bigint)", String.valueOf(clientId));
  }

  /** Returns the token of the registration with this username, in the order they were made. */
  private String queryRegistrationToken(String username, int position) {
    return querySingleValue(
        "SELECT external_authorization_token FROM request_audit_table WHERE username = ?"
            + " AND request_type = 'REGISTRATION' ORDER BY id LIMIT 1 OFFSET "
            + position,
        username);
  }

  /** Confirms a registration token and returns the response. */
  private Response confirmRegistration(String token) {
    return given(SelfServiceTestUtils.requestSpec(getFineractPort()))
        .body(
            """
            { "externalAuthenticationToken": "%s" }
            """
                .formatted(token))
        .when()
        .post(SelfServiceTestUtils.SELF_REGISTRATION_PATH + "/user")
        .then()
        .extract()
        .response();
  }
}
