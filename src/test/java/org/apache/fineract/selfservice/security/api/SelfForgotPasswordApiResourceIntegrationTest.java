package org.apache.fineract.selfservice.security.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import io.restassured.response.Response;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.fineract.selfservice.testing.support.SelfServiceIntegrationTestBase;
import org.apache.fineract.selfservice.testing.support.SelfServiceTestUtils;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SelfForgotPasswordApiResourceIntegrationTest extends SelfServiceIntegrationTestBase {

  private static final String NEW_PASSWORD = "Stronger#Def456";
  private static final AtomicLong UNIQUE_ID_SEQUENCE = new AtomicLong(System.nanoTime());

  private static String numericId() {
    return String.format("%08d", Math.floorMod(UNIQUE_ID_SEQUENCE.incrementAndGet(), 100000000));
  }

  private void enrollUser(String username, String password, String email, String mobileNumber) {
    String payload =
        """
        {
          "username": "%s",
          "password": "%s",
          "firstName": "Reset",
          "lastName": "Target",
          "mobileNumber": "%s",
          "email": "%s",
          "authenticationMode": "email",
          "active": true
        }
        """
            .formatted(username, password, mobileNumber, email);

    // Step 1: Create client + disabled user
    Response enrollResponse =
        given(SelfServiceTestUtils.requestSpec(getFineractPort()))
            .body(payload)
            .when()
            .post("/fineract-provider/api/v1/self/registration/client-user")
            .then()
            .extract()
            .response();

    assertEquals(
        200,
        enrollResponse.getStatusCode(),
        "Enrollment must succeed before password reset testing. Body: "
            + enrollResponse.body().asString());

    // Step 2: Query enrollment token and confirm
    String enrollmentToken =
        querySingleValue(
            "select external_authorization_token from request_audit_table "
                + "where username = ? and request_type = 'ENROLLMENT' order by id desc limit 1",
            username);
    assertNotNull(enrollmentToken, "Enrollment token must exist");
    assertFalse(enrollmentToken.isBlank(), "Enrollment token must not be blank");

    Response confirmResponse =
        given(SelfServiceTestUtils.requestSpec(getFineractPort()))
            .body(
                """
                { "externalAuthenticationToken": "%s" }
                """
                    .formatted(enrollmentToken))
            .when()
            .post("/fineract-provider/api/v1/self/registration/client-user/confirm")
            .then()
            .extract()
            .response();

    assertEquals(
        200,
        confirmResponse.getStatusCode(),
        "Enrollment confirmation must succeed. Body: " + confirmResponse.body().asString());
  }

  private String querySingleValue(String sql, String parameter) {
    Properties properties = new Properties();
    properties.setProperty("user", postgres.getUsername());
    properties.setProperty("password", postgres.getPassword());
    try (Connection connection = DriverManager.getConnection(postgres.getJdbcUrl(), properties);
        PreparedStatement statement = connection.prepareStatement(sql)) {
      statement.setString(1, parameter);
      try (ResultSet resultSet = statement.executeQuery()) {
        if (!resultSet.next()) {
          return "";
        }
        String value = resultSet.getString(1);
        return value != null ? value.trim() : "";
      }
    } catch (SQLException e) {
      throw new RuntimeException("Failed to query test database", e);
    }
  }

  private String fineractLogTail() {
    String logs = fineract.getLogs();
    if (logs == null || logs.isBlank()) {
      return "<no fineract logs available>";
    }
    String filtered =
        logs.lines()
            .filter(
                line ->
                    line.contains("ERROR")
                        || line.contains("Exception")
                        || line.contains("Caused by:")
                        || line.contains("SelfForgotPassword")
                        || line.contains("/self/password/request"))
            .reduce((left, right) -> left + System.lineSeparator() + right)
            .orElse("");
    if (!filtered.isBlank()) {
      return filtered;
    }
    int maxLength = 8000;
    if (logs.length() <= maxLength) {
      return logs;
    }
    return logs.substring(logs.length() - maxLength);
  }

  @Test
  @DisplayName("Forgot password request and renew resets the self-service password")
  void requestAndRenewPassword_endToEnd() {
    String suffix = numericId();
    String username = "reset_user_" + suffix;
    String oldPassword = "Strong#Abc123";
    String newPassword = "Stronger#Def456";
    String email = "reset" + suffix + "@fineract.test";
    String mobile = "555" + suffix;

    enrollUser(username, oldPassword, email, mobile);

    Response requestResponse =
        given(SelfServiceTestUtils.requestSpec(getFineractPort()))
            .body(
                """
                {
                  "username": "%s",
                  "authenticationMode": "email"
                }
                """
                    .formatted(username))
            .when()
            .post(SelfServiceTestUtils.SELF_PASSWORD_REQUEST_PATH)
            .then()
            .extract()
            .response();

    int requestStatus = requestResponse.getStatusCode();
    assertEquals(
        200,
        requestStatus,
        "Forgot-password request must succeed. Body: "
            + requestResponse.body().asString()
            + "\nFineract logs:\n"
            + fineractLogTail());

    String externalToken =
        querySingleValue(
            "select external_authorization_token from request_audit_table "
                + "where username = ? and request_type = 'PASSWORD_RESET' order by id desc limit 1",
            username);
    assertNotNull(externalToken);
    assertFalse(externalToken.isBlank());

    Response renewResponse =
        given(SelfServiceTestUtils.requestSpec(getFineractPort()))
            .body(
                """
                {
                  "externalAuthenticationToken": "%s",
                  "password": "%s",
                  "repeatPassword": "%s"
                }
                """
                    .formatted(externalToken, newPassword, newPassword))
            .when()
            .post(SelfServiceTestUtils.SELF_PASSWORD_RENEW_PATH)
            .then()
            .extract()
            .response();

    assertEquals(200, renewResponse.getStatusCode(), "Renew must succeed");

    Response oldAuth = SelfServiceTestUtils.authenticate(getFineractPort(), username, oldPassword);
    assertEquals(401, oldAuth.getStatusCode(), "Old password must no longer authenticate");

    Response newAuth = SelfServiceTestUtils.authenticate(getFineractPort(), username, newPassword);
    assertEquals(200, newAuth.getStatusCode(), "New password must authenticate");

    Response reuseResponse =
        given(SelfServiceTestUtils.requestSpec(getFineractPort()))
            .body(
                """
                {
                  "externalAuthenticationToken": "%s",
                  "password": "%s",
                  "repeatPassword": "%s"
                }
                """
                    .formatted(externalToken, newPassword, newPassword))
            .when()
            .post(SelfServiceTestUtils.SELF_PASSWORD_RENEW_PATH)
            .then()
            .extract()
            .response();

    assertEquals(
        403,
        reuseResponse.getStatusCode(),
        "Consumed password-reset token must be rejected. Body: " + reuseResponse.body().asString());
  }

  @Test
  @DisplayName("With the username only that user's code works, and five wrong codes end it")
  void renewWithTheUsername_checksTheCodeOfThatUser() throws Exception {
    String ana = enrolledUser();
    String luis = enrolledUser();
    String codeOfAna = requestCode(ana);
    String codeOfLuis = requestCode(luis);

    // a code of another user counts as a wrong one; simultaneous ones are all counted
    List<Callable<Response>> wrong = Collections.nCopies(4, () -> renew(ana, codeOfLuis));
    ExecutorService pool = Executors.newFixedThreadPool(4);
    try {
      for (Future<Response> response : pool.invokeAll(wrong)) {
        assertRefused(response.get(), "invalid");
      }
    } finally {
      pool.shutdownNow();
    }
    assertEquals("4", failedAttempts(ana));
    assertEquals("0", failedAttempts(luis));

    assertRefused(renew(ana, "wrong-code"), "expired");
    assertRefused(renew(ana, codeOfAna), "expired");
    assertRefused(renew(null, codeOfAna), "expired");

    // a new code works, and so does the one of the other user without the username
    String newCode = requestCode(ana);
    assertEquals(200, renew(ana, newCode).getStatusCode());
    assertRefused(renew(ana, newCode), "consumed");
    assertEquals(200, renew(null, codeOfLuis).getStatusCode());
    for (String username : List.of(ana, luis)) {
      assertEquals(
          200,
          SelfServiceTestUtils.authenticate(getFineractPort(), username, NEW_PASSWORD)
              .getStatusCode());
    }
  }

  @Test
  @DisplayName("Without an SMS channel a code for the mobile is refused and the last one works")
  void requestToTheMobileWithoutAChannel_isRefused() {
    String username = enrolledUser();
    String code = requestCode(username);

    Response refused =
        given(SelfServiceTestUtils.requestSpec(getFineractPort()))
            .body(Map.of("username", username, "authenticationMode", "mobile"))
            .post(SelfServiceTestUtils.SELF_PASSWORD_REQUEST_PATH);

    assertEquals(403, refused.getStatusCode(), refused.asString());
    assertEquals(
        "error.msg.self.service.password.reset.sms.unavailable",
        refused.path("errors[0].userMessageGlobalisationCode"),
        refused.asString());
    assertEquals(code, resetColumn("external_authorization_token", username));
    assertEquals(200, renew(username, code).getStatusCode());
  }

  private String enrolledUser() {
    String suffix = numericId();
    String username = "reset_user_" + suffix;
    enrollUser(username, "Strong#Abc123", "reset" + suffix + "@fineract.test", "555" + suffix);
    return username;
  }

  private String requestCode(String username) {
    Response response =
        given(SelfServiceTestUtils.requestSpec(getFineractPort()))
            .body(Map.of("username", username, "authenticationMode", "email"))
            .post(SelfServiceTestUtils.SELF_PASSWORD_REQUEST_PATH);
    assertEquals(200, response.getStatusCode(), response.asString());
    return resetColumn("external_authorization_token", username);
  }

  private String failedAttempts(String username) {
    return resetColumn("failed_attempts", username);
  }

  /** A column of the newest reset request of the user. */
  private String resetColumn(String column, String username) {
    return querySingleValue(
        "select "
            + column
            + " from request_audit_table where username = ? and request_type = 'PASSWORD_RESET'"
            + " order by id desc limit 1",
        username);
  }

  private Response renew(String username, String code) {
    Map<String, String> body = new HashMap<>();
    body.put("externalAuthenticationToken", code);
    body.put("password", NEW_PASSWORD);
    body.put("repeatPassword", NEW_PASSWORD);
    if (username != null) {
      body.put("username", username);
    }
    return given(SelfServiceTestUtils.requestSpec(getFineractPort()))
        .body(body)
        .post(SelfServiceTestUtils.SELF_PASSWORD_RENEW_PATH);
  }

  private static void assertRefused(Response response, String reason) {
    assertEquals(403, response.getStatusCode(), response.asString());
    assertEquals(
        "error.msg.self.service.password.renew.token." + reason,
        response.path("errors[0].userMessageGlobalisationCode"),
        response.asString());
  }
}
