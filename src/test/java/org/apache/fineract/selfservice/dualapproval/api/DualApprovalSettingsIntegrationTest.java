/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.dualapproval.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.apache.fineract.selfservice.testing.support.SelfServiceIntegrationTestBase;
import org.apache.fineract.selfservice.testing.support.SelfServiceTestUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * MX-504: signatory and threshold API of dual approval (MX-489). Each test uses its own ENTITY
 * client, so tests do not depend on each other's rows.
 */
class DualApprovalSettingsIntegrationTest extends SelfServiceIntegrationTestBase {

  private static final String CP = SelfServiceTestUtils.CONTEXT_PATH + "/api/v1";
  private static final String DATE_FORMAT = "dd MMMM yyyy";
  private static final String STAFF_PASSWORD = "Dual-Apr0val-Kx9";

  private static String today;

  @BeforeAll
  static void setUp() {
    today =
        LocalDate.now(ZoneId.of("UTC"))
            .format(DateTimeFormatter.ofPattern(DATE_FORMAT, Locale.ENGLISH));
  }

  @Test
  @DisplayName("signatories: add, list, refuse a duplicate, revoke and restore")
  void signatoryLifecycle() {
    int clientId = newClient(2);
    long appUserId = newSelfServiceUser();

    long id =
        post(admin(), signatories(clientId), Map.of("appUserId", appUserId))
            .then()
            .statusCode(200)
            .extract()
            .jsonPath()
            .getLong("resourceId");
    assertEquals(List.of(true), get(admin(), signatories(clientId)).jsonPath().getList("active"));
    assertEquals(
        "validation.msg.signatory.appUserId.already.signatory",
        errorCode(post(admin(), signatories(clientId), Map.of("appUserId", appUserId)), 400));

    Response revoked = put(admin(), signatories(clientId) + "/" + id, Map.of("active", false));
    revoked.then().statusCode(200);
    assertEquals(0, revoked.jsonPath().getInt("changes.pendingApprovalsWithoutApprover"));
    assertEquals(List.of(false), get(admin(), signatories(clientId)).jsonPath().getList("active"));

    put(admin(), signatories(clientId) + "/" + id, Map.of("active", true)).then().statusCode(200);
    assertEquals(List.of(true), get(admin(), signatories(clientId)).jsonPath().getList("active"));
  }

  @Test
  @DisplayName("an add that loses to an identical one in progress is refused as a duplicate")
  void concurrentDuplicates() throws Exception {
    int clientId = newClient(2);
    long appUserId = newSelfServiceUser();

    Response signatory =
        postWhileHeld(
            signatories(clientId),
            Map.of("appUserId", appUserId),
            "INSERT INTO m_selfservice_entity_signatory"
                + " (client_id, appuser_id, is_active, created_at)"
                + " VALUES (%s, %s, true, CURRENT_TIMESTAMP);",
            clientId,
            appUserId);
    assertEquals("validation.msg.signatory.appUserId.already.signatory", errorCode(signatory, 400));

    Response threshold =
        postWhileHeld(
            thresholds(clientId),
            Map.of("currencyCode", "USD", "amount", 2),
            "INSERT INTO m_selfservice_client_approval_threshold"
                + " (client_id, currency_code, threshold_amount) VALUES (%s, 'USD', 1);",
            clientId);
    assertEquals("validation.msg.threshold.currencyCode.already.exists", errorCode(threshold, 400));
  }

  /** Posts while {@code sql} is uncommitted, and checks that the post's insert waited for it. */
  private Response postWhileHeld(String path, Map<String, Object> body, String sql, Object... args)
      throws Exception {
    CompletableFuture<Void> transaction =
        CompletableFuture.runAsync(() -> executeSqlInPostgres(sql + " SELECT pg_sleep(8);", args));
    awaitBackend("wait_event = 'PgSleep'");
    CompletableFuture<Response> response =
        CompletableFuture.supplyAsync(() -> post(admin(), path, body));
    awaitBackend("wait_event_type = 'Lock' AND query LIKE 'INSERT INTO m_selfservice_%'");
    transaction.get(30, TimeUnit.SECONDS);
    return response.get(30, TimeUnit.SECONDS);
  }

  @Test
  @DisplayName("thresholds: add, refuse a duplicate currency, change and remove")
  void thresholdLifecycle() {
    int clientId = newClient(2);

    long id =
        post(admin(), thresholds(clientId), Map.of("currencyCode", "USD", "amount", 100))
            .then()
            .statusCode(200)
            .extract()
            .jsonPath()
            .getLong("resourceId");
    assertEquals(
        "validation.msg.threshold.currencyCode.already.exists",
        errorCode(
            post(admin(), thresholds(clientId), Map.of("currencyCode", "USD", "amount", 5)), 400));

    put(admin(), thresholds(clientId) + "/" + id, Map.of("amount", 250)).then().statusCode(200);
    assertEquals(
        "250.000000",
        querySingleValueInPostgres(
            "SELECT threshold_amount FROM m_selfservice_client_approval_threshold WHERE id = "
                + id));

    given(admin()).delete(thresholds(clientId) + "/" + id).then().statusCode(200);
    assertEquals(List.of(), get(admin(), thresholds(clientId)).jsonPath().getList("id"));
  }

  @Test
  @DisplayName("refused: PERSON client, unknown user, bad amount or currency, foreign row")
  void refusals() {
    int person = newClient(1);
    int company = newClient(2);
    int otherCompany = newClient(2);

    assertEquals(
        "validation.msg.dualapproval.clientId.not.entity",
        errorCode(
            post(admin(), thresholds(person), Map.of("currencyCode", "USD", "amount", 1)), 400));
    assertEquals(
        "validation.msg.signatory.appUserId.not.found",
        errorCode(post(admin(), signatories(company), Map.of("appUserId", 99999999)), 400));
    assertEquals(
        "validation.msg.threshold.amount.not.greater.than.zero",
        errorCode(
            post(admin(), thresholds(company), Map.of("currencyCode", "USD", "amount", 0)), 400));
    assertEquals(
        "validation.msg.threshold.currencyCode.not.organisation.currency",
        errorCode(
            post(admin(), thresholds(company), Map.of("currencyCode", "usd", "amount", 1)), 400));

    long foreign =
        post(admin(), thresholds(otherCompany), Map.of("currencyCode", "USD", "amount", 1))
            .then()
            .statusCode(200)
            .extract()
            .jsonPath()
            .getLong("resourceId");
    put(admin(), thresholds(company) + "/" + foreign, Map.of("amount", 1)).then().statusCode(404);
    given(admin()).delete(thresholds(company) + "/" + foreign).then().statusCode(404);
  }

  @Test
  @DisplayName("staff need the SSSIGNATORY / SSAPPROVALTHRESHOLD permissions")
  void permissions() {
    int clientId = newClient(2);
    RequestSpecification nobody = staff(Map.of());
    RequestSpecification reader = staff(Map.of("READ_SSAPPROVALTHRESHOLD", true));

    given(nobody).get(thresholds(clientId)).then().statusCode(403);
    given(nobody).get(signatories(clientId)).then().statusCode(403);
    given(reader).get(thresholds(clientId)).then().statusCode(200);
    post(reader, thresholds(clientId), Map.of("currencyCode", "USD", "amount", 1))
        .then()
        .statusCode(403);
    assertEquals("0", thresholdCount(clientId));
  }

  @Test
  @DisplayName("maker-checker on: a threshold is only written once a checker approves it")
  void makerChecker() {
    int clientId = newClient(2);
    RequestSpecification maker = staff(Map.of("CREATE_SSAPPROVALTHRESHOLD", true));
    setMakerChecker(true);
    try {
      long commandId =
          post(maker, thresholds(clientId), Map.of("currencyCode", "USD", "amount", 100))
              .then()
              .statusCode(200)
              .extract()
              .jsonPath()
              .getLong("commandId");
      assertEquals("0", thresholdCount(clientId));

      given(staff(Map.of("CREATE_SSAPPROVALTHRESHOLD_CHECKER", true)))
          .post(CP + "/makercheckers/" + commandId + "?command=approve")
          .then()
          .statusCode(200);
      assertEquals("1", thresholdCount(clientId));
    } finally {
      setMakerChecker(false);
    }
  }

  @Test
  @DisplayName("office scoping: a branch cannot reach head office clients or self-service users")
  void officeScoping() {
    int branch = newOffice();
    int headOfficeCompany = newClient(2);
    int branchCompany = newClient(2, branch);
    long headOfficeUser = newSelfServiceUser();
    RequestSpecification branchStaff =
        staff(
            Map.of(
                "READ_SSSIGNATORY", true,
                "CREATE_SSSIGNATORY", true,
                "UPDATE_SSSIGNATORY", true,
                "CREATE_SSAPPROVALTHRESHOLD", true),
            branch);

    given(branchStaff).get(signatories(headOfficeCompany)).then().statusCode(404);
    post(branchStaff, thresholds(headOfficeCompany), Map.of("currencyCode", "USD", "amount", 1))
        .then()
        .statusCode(404);
    assertEquals("0", thresholdCount(headOfficeCompany));
    assertEquals(
        "validation.msg.signatory.appUserId.not.found",
        errorCode(
            post(branchStaff, signatories(branchCompany), Map.of("appUserId", headOfficeUser)),
            400));

    long id =
        post(admin(), signatories(branchCompany), Map.of("appUserId", headOfficeUser))
            .then()
            .statusCode(200)
            .extract()
            .jsonPath()
            .getLong("resourceId");
    String signatory = signatories(branchCompany) + "/" + id;
    put(branchStaff, signatory, Map.of("active", false)).then().statusCode(200);
    assertEquals(
        "validation.msg.signatory.appUserId.not.found",
        errorCode(put(branchStaff, signatory, Map.of("active", true)), 400));
    assertEquals(
        List.of(false), get(admin(), signatories(branchCompany)).jsonPath().getList("active"));
  }

  @Test
  @DisplayName("bad bodies: non-boolean active, unknown parameter, amount out of range")
  void badBodies() {
    int clientId = newClient(2);
    long id =
        post(admin(), signatories(clientId), Map.of("appUserId", newSelfServiceUser()))
            .then()
            .statusCode(200)
            .extract()
            .jsonPath()
            .getLong("resourceId");

    post(admin(), signatories(clientId), Map.of("appUserId", "abc")).then().statusCode(400);
    put(admin(), signatories(clientId) + "/" + id, Map.of("active", "yes")).then().statusCode(400);
    assertEquals(List.of(true), get(admin(), signatories(clientId)).jsonPath().getList("active"));
    post(
            admin(),
            thresholds(clientId),
            Map.of("currencyCode", "USD", "amount", 1, "surprise", true))
        .then()
        .statusCode(400);
    assertEquals(
        "validation.msg.threshold.amount.out.of.range",
        errorCode(
            post(admin(), thresholds(clientId), Map.of("currencyCode", "USD", "amount", 0.0000001)),
            400));
    post(admin(), thresholds(clientId), Map.of("currencyCode", "USD", "amount", "abc"))
        .then()
        .statusCode(400);
    // Too large for a double, so it must be refused without converting it to one
    assertEquals(
        "validation.msg.threshold.amount.out.of.range",
        errorCode(
            post(
                admin(),
                thresholds(clientId),
                Map.of("currencyCode", "USD", "amount", new BigDecimal("1e400"))),
            400));
    assertEquals("0", thresholdCount(clientId));
  }

  // ---------------------------------------------------------------------------------------------

  private static int newOffice() {
    return given(admin())
        .body(
            Map.of(
                "name",
                "DA " + UUID.randomUUID().toString().substring(0, 8),
                "parentId",
                1,
                "openingDate",
                today,
                "locale",
                "en_GB",
                "dateFormat",
                DATE_FORMAT))
        .post(CP + "/offices")
        .then()
        .statusCode(200)
        .extract()
        .path("officeId");
  }

  private static String signatories(int clientId) {
    return CP + "/dualapproval/clients/" + clientId + "/signatories";
  }

  private static String thresholds(int clientId) {
    return CP + "/dualapproval/clients/" + clientId + "/thresholds";
  }

  private static Response get(RequestSpecification spec, String path) {
    Response response = given(spec).get(path);
    response.then().statusCode(200);
    return response;
  }

  private static Response post(RequestSpecification spec, String path, Map<String, ?> body) {
    return given(spec).body(body).post(path);
  }

  private static Response put(RequestSpecification spec, String path, Map<String, ?> body) {
    return given(spec).body(body).put(path);
  }

  private static String errorCode(Response response, int status) {
    response.then().statusCode(status);
    String code = response.jsonPath().getString("errors[0].userMessageGlobalisationCode");
    return code != null ? code : response.jsonPath().getString("userMessageGlobalisationCode");
  }

  private static String thresholdCount(int clientId) {
    return querySingleValueInPostgres(
        "SELECT COUNT(*) FROM m_selfservice_client_approval_threshold WHERE client_id = "
            + clientId);
  }

  private static RequestSpecification admin() {
    return SelfServiceTestUtils.requestSpecWithAuth(getFineractPort(), "mifos", "password");
  }

  /** A back-office user (not a super user) whose only role grants {@code permissions}. */
  private static RequestSpecification staff(Map<String, Boolean> permissions) {
    return staff(permissions, 1);
  }

  private static RequestSpecification staff(Map<String, Boolean> permissions, int officeId) {
    String name = "da_" + UUID.randomUUID().toString().substring(0, 8);
    Integer roleId =
        given(admin())
            .body(Map.of("name", name, "description", "MX-504 test role"))
            .post(CP + "/roles")
            .then()
            .statusCode(200)
            .extract()
            .path("resourceId");
    if (!permissions.isEmpty()) {
      given(admin())
          .body(Map.of("permissions", permissions))
          .put(CP + "/roles/" + roleId + "/permissions")
          .then()
          .statusCode(200);
    }
    Map<String, Object> user = new HashMap<>();
    user.put("username", name);
    user.put("firstname", "Dual");
    user.put("lastname", "Approval");
    user.put("email", name + "@fineract.org");
    user.put("officeId", officeId);
    user.put("roles", List.of(roleId));
    user.put("sendPasswordToEmail", false);
    user.put("passwordNeverExpires", true);
    user.put("password", STAFF_PASSWORD);
    user.put("repeatPassword", STAFF_PASSWORD);
    given(admin()).body(user).post(CP + "/users").then().statusCode(200);
    return SelfServiceTestUtils.requestSpecWithAuth(getFineractPort(), name, STAFF_PASSWORD);
  }

  /** Global maker-checker plus the per-permission flag of CREATE_SSAPPROVALTHRESHOLD. */
  private static void setMakerChecker(boolean enabled) {
    Integer configId =
        given(admin())
            .get(CP + "/configurations/name/maker-checker")
            .then()
            .statusCode(200)
            .extract()
            .path("id");
    given(admin())
        .body(Map.of("enabled", enabled))
        .put(CP + "/configurations/" + configId)
        .then()
        .statusCode(200);
    given(admin())
        .body(Map.of("permissions", Map.of("CREATE_SSAPPROVALTHRESHOLD", enabled)))
        .put(CP + "/permissions?makerCheckerable=true")
        .then()
        .statusCode(200);
  }

  /** {@code legalFormId} 1 = PERSON, 2 = ENTITY. */
  private static int newClient(int legalFormId) {
    return newClient(legalFormId, 1);
  }

  private static int newClient(int legalFormId, int officeId) {
    String suffix = UUID.randomUUID().toString().substring(0, 8);
    Map<String, Object> client = new HashMap<>();
    client.put("officeId", officeId);
    client.put("legalFormId", legalFormId);
    if (legalFormId == 2) {
      client.put("fullname", "Company " + suffix + " SA");
    } else {
      client.put("firstname", "Person");
      client.put("lastname", suffix);
    }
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

  /** A bare self-service user: enough to be a signatory, it never logs in here. */
  private static long newSelfServiceUser() {
    String username = "ssda_" + UUID.randomUUID().toString().substring(0, 8);
    executeSqlInPostgres(
        """
        SELECT setval(
            pg_get_serial_sequence('m_appuser', 'id'),
            GREATEST(
                COALESCE((SELECT MAX(id) FROM m_appuser), 0),
                COALESCE((SELECT MAX(id) FROM m_appselfservice_user), 0)
            )
        );
        WITH new_appuser AS (
            INSERT INTO m_appuser(
                office_id, username, password, email, firstname, lastname, is_deleted,
                nonexpired, nonlocked, nonexpired_credentials, enabled, firsttime_login_remaining
            )
            VALUES (1, %s, 'x', %s, 'SS', 'SIGNATORY', false, true, true, true, true, false)
            RETURNING id
        )
        INSERT INTO m_appselfservice_user(
            id, office_id, username, password, email, firstname, lastname, is_deleted,
            nonexpired, nonlocked, nonexpired_credentials, enabled, firsttime_login_remaining,
            password_never_expires, is_self_service_user, password_reset_required
        )
        SELECT id, 1, %s, 'x', %s, 'SS', 'SIGNATORY', false, true, true, true, true, false,
            true, true, false
        FROM new_appuser;
        SELECT setval(
            pg_get_serial_sequence('m_appselfservice_user', 'id'),
            (SELECT MAX(id) FROM m_appselfservice_user)
        );
        """,
        username, username + "@fineract.org", username, username + "@fineract.org");
    return Long.parseLong(
        querySingleValueInPostgres(
            "SELECT id FROM m_appselfservice_user WHERE username = " + sqlLiteral(username)));
  }
}
