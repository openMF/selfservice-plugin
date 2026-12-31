/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.useradministration.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.apache.fineract.selfservice.testing.support.SelfServiceIntegrationTestBase;
import org.apache.fineract.selfservice.testing.support.SelfServiceTestUtils;
import org.junit.jupiter.api.Test;

class SelfServiceUserAdminApiResourceIntegrationTest extends SelfServiceIntegrationTestBase {

  private static final String ADMIN_USERS_PATH =
      SelfServiceTestUtils.CONTEXT_PATH + "/api/v1/selfservice/users";
  private static final String PUBLIC_SELF_USERS_PATH =
      SelfServiceTestUtils.CONTEXT_PATH + "/api/v1/self/users";

  @Test
  void retrieveAll_shouldRouteAuthenticatedBackofficeRequest() {
    given(SelfServiceTestUtils.requestSpecWithAuth(getFineractPort(), "mifos", "password"))
        .when()
        .get(ADMIN_USERS_PATH)
        .then()
        .statusCode(200);
  }

  @Test
  void retrieveAllReturnsEachUserOnceWithOnlyTheirAssignedRoles() {
    String first = insertUserLinkedTo(createClient());
    String second = insertUserLinkedTo(createClient());
    String withoutRoles = insertUserLinkedTo(createClient());
    String reader = "reader_" + first;
    String writer = "writer_" + first;
    executeSqlInPostgres(
        """
        INSERT INTO m_role(name, description, is_disabled)
        VALUES (%1$s, 'Read access', false), (%2$s, 'Write access', true);
        INSERT INTO m_appselfservice_user_role(appuser_id, role_id)
        SELECT %3$s::bigint, id FROM m_role WHERE name IN (%1$s, %2$s)
        UNION ALL
        SELECT %4$s::bigint, id FROM m_role WHERE name = %1$s;
        """,
        reader, writer, first, second);

    given(SelfServiceTestUtils.requestSpecWithAuth(getFineractPort(), "mifos", "password"))
        .when()
        .get(ADMIN_USERS_PATH)
        .then()
        .statusCode(200)
        .body("findAll { it.id == " + first + " }", hasSize(1))
        .body(
            "find { it.id == " + first + " }.selectedRoles.name",
            containsInAnyOrder(reader, writer))
        .body(
            "find { it.id == "
                + first
                + " }.selectedRoles.find { it.name == '"
                + writer
                + "' }.disabled",
            is(true))
        .body(
            "find { it.id == "
                + first
                + " }.selectedRoles.find { it.name == '"
                + reader
                + "' }.disabled",
            is(false))
        .body("find { it.id == " + second + " }.selectedRoles.name", containsInAnyOrder(reader))
        .body("find { it.id == " + withoutRoles + " }.selectedRoles", empty());
  }

  @Test
  void retrieveOne_shouldRouteAuthenticatedBackofficeRequest() {
    given(SelfServiceTestUtils.requestSpecWithAuth(getFineractPort(), "mifos", "password"))
        .when()
        .get(ADMIN_USERS_PATH + "/999999999")
        .then()
        .statusCode(404);
  }

  @Test
  void retrieveAll_shouldNotBeExposedUnderPublicSelfApi() {
    given(SelfServiceTestUtils.requestSpec(getFineractPort()))
        .when()
        .get(PUBLIC_SELF_USERS_PATH)
        .then()
        .statusCode(403);
  }

  @Test
  void delete_shouldRemoveOnlyTheClientLink() {
    Integer clientId = createClient();
    String userId = insertUserLinkedTo(clientId);

    given(SelfServiceTestUtils.requestSpecWithAuth(getFineractPort(), "mifos", "password"))
        .when()
        .delete(ADMIN_USERS_PATH + "/" + userId)
        .then()
        .statusCode(200);

    // The link is gone, but the user row (marked deleted) and the client are still there.
    assertEquals(
        "0",
        querySingleValueInPostgres(
            "SELECT COUNT(*) FROM m_selfservice_user_client_mapping WHERE appuser_id = " + userId));
    assertEquals(
        "t",
        querySingleValueInPostgres(
            "SELECT is_deleted FROM m_appselfservice_user WHERE id = " + userId));
    assertEquals(
        "1", querySingleValueInPostgres("SELECT COUNT(*) FROM m_client WHERE id = " + clientId));
  }

  @Test
  void unlinkClient_shouldRemoveOnlyThatLink() {
    Integer firstClientId = createClient();
    Integer secondClientId = createClient();
    String userId = insertUserLinkedTo(firstClientId);
    String secondClientPath = ADMIN_USERS_PATH + "/" + userId + "/clients/" + secondClientId;

    given(SelfServiceTestUtils.requestSpecWithAuth(getFineractPort(), "mifos", "password"))
        .when()
        .put(secondClientPath)
        .then()
        .statusCode(200);
    given(SelfServiceTestUtils.requestSpecWithAuth(getFineractPort(), "mifos", "password"))
        .when()
        .delete(secondClientPath)
        .then()
        .statusCode(200);

    // Only the second link is gone. The first link, the user and both clients are still there.
    assertEquals(
        String.valueOf(firstClientId),
        querySingleValueInPostgres(
            "SELECT string_agg(client_id::text, ',') FROM m_selfservice_user_client_mapping"
                + " WHERE appuser_id = "
                + userId));
    assertEquals(
        "f",
        querySingleValueInPostgres(
            "SELECT is_deleted FROM m_appselfservice_user WHERE id = " + userId));
    assertEquals(
        "2",
        querySingleValueInPostgres(
            "SELECT COUNT(*) FROM m_client WHERE id IN ("
                + firstClientId
                + ", "
                + secondClientId
                + ")"));
  }

  private static Integer createClient() {
    String today =
        LocalDate.now(ZoneId.of("UTC"))
            .format(DateTimeFormatter.ofPattern("dd MMMM yyyy", Locale.ENGLISH));
    Map<String, Object> client = new HashMap<>();
    client.put("officeId", 1);
    client.put("legalFormId", 1);
    client.put("firstname", "Delete");
    client.put("lastname", UUID.randomUUID().toString().substring(0, 8));
    client.put("dateFormat", "dd MMMM yyyy");
    client.put("locale", "en_GB");
    client.put("active", true);
    client.put("activationDate", today);
    return given(SelfServiceTestUtils.requestSpecWithAuth(getFineractPort(), "mifos", "password"))
        .body(client)
        .post(SelfServiceTestUtils.CONTEXT_PATH + "/api/v1/clients")
        .then()
        .statusCode(200)
        .extract()
        .path("clientId");
  }

  /** Adds a self-service user linked to the client and returns the user id. */
  private static String insertUserLinkedTo(Integer clientId) {
    String username = "ssdel_" + UUID.randomUUID().toString().substring(0, 8);
    executeSqlInPostgres(
        """
        INSERT INTO m_appselfservice_user(
            office_id, username, password, email, firstname, lastname, is_deleted,
            nonexpired, nonlocked, nonexpired_credentials, enabled, firsttime_login_remaining,
            password_never_expires, is_self_service_user, password_reset_required
        )
        VALUES (1, %1$s, 'not-used', %2$s, 'SS', 'DELETE', false,
            true, true, true, true, false, true, true, false);

        INSERT INTO m_selfservice_user_client_mapping(appuser_id, client_id)
        SELECT id, %3$s FROM m_appselfservice_user WHERE username = %1$s;
        """
            .formatted(
                sqlLiteral(username),
                sqlLiteral(username + "@fineract.org"),
                sqlLiteral(clientId)));
    return querySingleValueInPostgres(
        "SELECT id FROM m_appselfservice_user WHERE username = " + sqlLiteral(username));
  }
}
