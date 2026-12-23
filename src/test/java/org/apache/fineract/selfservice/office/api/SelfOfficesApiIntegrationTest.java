/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.fineract.selfservice.testing.support.SelfServiceIntegrationTestBase;
import org.apache.fineract.selfservice.testing.support.SelfServiceTestUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SelfOfficesApiIntegrationTest extends SelfServiceIntegrationTestBase {

  private static final String SELF_OFFICES_PATH = SelfServiceTestUtils.SELF_OFFICES_PATH;

  private static String selfServiceUsername;
  private static int officeId;
  private static int emptyOfficeId;

  // MX-712: three offices 1.1, 2.2 and 3.3 km north of a point far from every other test office.
  private static final double NEAREST_LATITUDE = -45.0;
  private static final double NEAREST_LONGITUDE = 170.0;
  private static String nearestSuffix;
  private static int nearestA;
  private static int nearestB;
  private static int nearestC;
  private static LocalTime nearestAOpening;
  private static LocalTime nearestAClosing;

  @BeforeAll
  static void seedTestData() {
    String uniqueSuffix = UUID.randomUUID().toString().substring(0, 8);
    selfServiceUsername = "office_user_" + uniqueSuffix;
    officeId = 1;

    executeSqlInPostgres(
"""
INSERT INTO m_selfservice_office_service(office_id, service_name, service_external_id, working_hours)
VALUES (%s, %s, %s, %s);
""",
        officeId, "Account Opening " + uniqueSuffix, "SVC-" + uniqueSuffix, "Mon-Fri 09:00-17:00");

    executeSqlInPostgres(
        """
        INSERT INTO m_selfservice_office_geolocation(office_id, latitude, longitude)
        SELECT %s, 19.4326077, -99.1332080
        WHERE NOT EXISTS (
            SELECT 1 FROM m_selfservice_office_geolocation WHERE office_id = %s
        );
        """,
        officeId, officeId);

    seedOfficeProfile(uniqueSuffix);
    seedNearestOffices(uniqueSuffix);

    emptyOfficeId =
        staffRequest()
            .body(
                Map.of(
                    "name",
                    "Unconfigured Office " + uniqueSuffix,
                    "parentId",
                    officeId,
                    "openingDate",
                    "01 January 2026",
                    "locale",
                    "en",
                    "dateFormat",
                    "dd MMMM yyyy"))
            .post(SelfServiceTestUtils.CONTEXT_PATH + "/api/v1/offices")
            .then()
            .statusCode(200)
            .extract()
            .path("officeId");

    Map<String, Object> clientBody = new HashMap<>();
    clientBody.put("officeId", 1);
    clientBody.put("legalFormId", 1);
    clientBody.put("firstname", "OffTest");
    clientBody.put("lastname", "cli_" + uniqueSuffix);
    clientBody.put("externalId", "offcli_" + uniqueSuffix);
    clientBody.put("dateFormat", "dd MMMM yyyy");
    clientBody.put("locale", "en");
    clientBody.put("active", true);
    clientBody.put("activationDate", "01 January 2026");

    Integer clientId =
        given(SelfServiceTestUtils.requestSpecWithAuth(getFineractPort(), "mifos", "password"))
            .body(clientBody)
            .post(SelfServiceTestUtils.CONTEXT_PATH + "/api/v1/clients")
            .then()
            .statusCode(200)
            .extract()
            .path("clientId");

    assertThat(clientId).as("Created clientId must be present").isNotNull();

    Integer roleId =
        given(SelfServiceTestUtils.requestSpecWithAuth(getFineractPort(), "mifos", "password"))
            .get(SelfServiceTestUtils.CONTEXT_PATH + "/api/v1/roles")
            .jsonPath()
            .getInt("find { it.name == 'Self Service User' }.id");

    assertThat(roleId).as("Self Service User role must exist").isNotNull();

    createCustomer(selfServiceUsername, officeId, roleId, clientId);
    clientBody.put("officeId", nearestA);
    clientBody.put("externalId", "childcli_" + uniqueSuffix);
    clientBody.put("lastname", "child_" + uniqueSuffix);
    int childClient =
        staffRequest()
            .body(clientBody)
            .post(SelfServiceTestUtils.CONTEXT_PATH + "/api/v1/clients")
            .then()
            .statusCode(200)
            .extract()
            .path("clientId");
    createCustomer("child_" + uniqueSuffix, nearestA, roleId, childClient);
  }

  private static RequestSpecification childRequest() {
    return given(
        SelfServiceTestUtils.requestSpecWithAuth(
            getFineractPort(), "child_" + nearestSuffix, "password"));
  }

  private static void createCustomer(String username, int home, int roleId, int clientId) {
    executeSqlInPostgres(
        """
        WITH new_self_user AS (
            INSERT INTO m_appselfservice_user(
                office_id, username, password, email, firstname, lastname, is_deleted,
                nonexpired, nonlocked, nonexpired_credentials, enabled, firsttime_login_remaining,
                password_never_expires, is_self_service_user, password_reset_required
            )
            VALUES (
                %s, %s, (SELECT password FROM m_appuser WHERE username = 'mifos' LIMIT 1), %s,
                'OffTest', 'User', false, true, true, true, true, false, true, true, false
            )
            RETURNING id
        ), self_user_role AS (
            INSERT INTO m_appselfservice_user_role(appuser_id, role_id)
            SELECT id, %s FROM new_self_user
        )
        INSERT INTO m_selfservice_user_client_mapping(appuser_id, client_id)
        SELECT id, %s FROM new_self_user;
        """,
        home, username, username + "@fineract.org", roleId, clientId);
  }

  private static RequestSpecification staffRequest() {
    return given(SelfServiceTestUtils.requestSpecWithAuth(getFineractPort(), "mifos", "password"));
  }

  private static RequestSpecification customerRequest() {
    return given(
        SelfServiceTestUtils.requestSpecWithAuth(
            getFineractPort(), selfServiceUsername, "password"));
  }

  private static void seedOfficeProfile(String uniqueSuffix) {
    executeSqlInPostgres(
        """
        WITH test_code AS (
            INSERT INTO m_code (code_name, is_system_defined)
            VALUES (%s, false)
            RETURNING id
        )
        INSERT INTO m_code_value (code_id, code_value, order_position, is_active)
        SELECT test_code.id, value, 0, true FROM test_code
        CROSS JOIN (VALUES ('Test State'), ('Test Country'), ('Test Address Type')) AS codes(value);
        """,
        "MX713-" + uniqueSuffix);

    final String staffOfficePath =
        SelfServiceTestUtils.CONTEXT_PATH + "/api/v2/offices/" + officeId;
    staffRequest()
        .body(
            Map.of(
                "street",
                "101 Main Street",
                "addressLine1",
                "Unit 2",
                "stateProvinceId",
                findCodeValue("Test State", uniqueSuffix),
                "countryId",
                findCodeValue("Test Country", uniqueSuffix),
                "addressTypeId",
                findCodeValue("Test Address Type", uniqueSuffix),
                "latitude",
                20.0,
                "longitude",
                -100.0,
                "locale",
                "en"))
        .post(staffOfficePath + "/addresses")
        .then()
        .statusCode(200);

    final List<Map<String, Object>> days =
        Arrays.stream(DayOfWeek.values())
            .sorted(java.util.Comparator.reverseOrder())
            .map(
                day -> {
                  final Map<String, Object> hours = new HashMap<>();
                  hours.put("weekday", day.name());
                  hours.put("enabled", day != DayOfWeek.SUNDAY);
                  if (day != DayOfWeek.SUNDAY) {
                    hours.put("openingTime", "09:00");
                    hours.put("closingTime", "17:00");
                  }
                  return hours;
                })
            .toList();
    staffRequest()
        .body(Map.of("days", days))
        .put(staffOfficePath + "/schedules")
        .then()
        .statusCode(200);
  }

  /**
   * Seeds three offices for the nearest-branch search.
   *
   * <ul>
   *   <li>A: pinned, offers cash and withdrawal, open every day from up to two hours before the
   *       tenant's current time to up to two hours after it. The staff API rejects hours that cross
   *       midnight, so the window stops at 00:00 and 23:59.
   *   <li>B: pinned, offers cash, closed every day.
   *   <li>C: no pin, coordinates and city on its address, no schedule.
   * </ul>
   */
  private static void seedNearestOffices(String uniqueSuffix) {
    nearestSuffix = uniqueSuffix;
    nearestA = createOffice("Nearest A " + uniqueSuffix, "MX712-A-" + uniqueSuffix);
    nearestB = createOffice("Nearest B " + uniqueSuffix, "MX712-B-" + uniqueSuffix);
    nearestC = createOffice("Nearest C " + uniqueSuffix, "MX712-C-" + uniqueSuffix);

    executeSqlInPostgres(
        """
        INSERT INTO m_selfservice_office_geolocation(office_id, latitude, longitude)
        VALUES (%s, %s, %s), (%s, %s, %s);
        """,
        nearestA,
        NEAREST_LATITUDE + 0.01,
        NEAREST_LONGITUDE,
        nearestB,
        NEAREST_LATITUDE + 0.02,
        NEAREST_LONGITUDE);

    executeSqlInPostgres(
        """
        INSERT INTO m_selfservice_office_service(office_id, service_name, service_external_id)
        VALUES (%s, %s, %s), (%s, %s, %s), (%s, %s, %s);
        """,
        nearestA,
        "Cash " + uniqueSuffix,
        "CASH-" + uniqueSuffix,
        nearestA,
        "Withdrawal " + uniqueSuffix,
        "WDR-" + uniqueSuffix,
        nearestB,
        "Cash " + uniqueSuffix,
        "CASH-" + uniqueSuffix);

    staffRequest()
        .body(
            Map.of(
                "street",
                "1 Nearest Street",
                "city",
                "Testville " + uniqueSuffix,
                "stateProvinceId",
                findCodeValue("Test State", uniqueSuffix),
                "countryId",
                findCodeValue("Test Country", uniqueSuffix),
                "addressTypeId",
                findCodeValue("Test Address Type", uniqueSuffix),
                "latitude",
                NEAREST_LATITUDE + 0.03,
                "longitude",
                NEAREST_LONGITUDE,
                "locale",
                "en"))
        .post(SelfServiceTestUtils.CONTEXT_PATH + "/api/v2/offices/" + nearestC + "/addresses")
        .then()
        .statusCode(200);

    final LocalTime now = LocalTime.now(tenantZone()).truncatedTo(ChronoUnit.MINUTES);
    nearestAOpening = now.isBefore(LocalTime.of(2, 0)) ? LocalTime.MIDNIGHT : now.minusHours(2);
    nearestAClosing = now.isAfter(LocalTime.of(21, 59)) ? LocalTime.of(23, 59) : now.plusHours(2);
    final DateTimeFormatter hhmm = DateTimeFormatter.ofPattern("HH:mm");
    putSchedule(nearestA, true, nearestAOpening.format(hhmm), nearestAClosing.format(hhmm));
    putSchedule(nearestB, false, null, null);
  }

  /** Whether the tenant's clock is still inside office A's hours; false only near midnight. */
  private static boolean nearestAIsOpenNow() {
    final LocalTime now = LocalTime.now(tenantZone());
    return !now.isBefore(nearestAOpening) && now.isBefore(nearestAClosing);
  }

  private static int createOffice(String name, String externalId) {
    return staffRequest()
        .body(
            Map.of(
                "name",
                name,
                "externalId",
                externalId,
                "parentId",
                1,
                "openingDate",
                "01 January 2026",
                "locale",
                "en",
                "dateFormat",
                "dd MMMM yyyy"))
        .post(SelfServiceTestUtils.CONTEXT_PATH + "/api/v1/offices")
        .then()
        .statusCode(200)
        .extract()
        .path("officeId");
  }

  private static void putSchedule(int office, boolean enabled, String opening, String closing) {
    final List<Map<String, Object>> days =
        Arrays.stream(DayOfWeek.values())
            .map(
                day -> {
                  final Map<String, Object> hours = new HashMap<>();
                  hours.put("weekday", day.name());
                  hours.put("enabled", enabled);
                  if (enabled) {
                    hours.put("openingTime", opening);
                    hours.put("closingTime", closing);
                  }
                  return hours;
                })
            .toList();
    staffRequest()
        .body(Map.of("days", days))
        .put(SelfServiceTestUtils.CONTEXT_PATH + "/api/v2/offices/" + office + "/schedules")
        .then()
        .statusCode(200);
  }

  /** The default tenant's time zone, which the API uses to decide whether an office is open. */
  private static ZoneId tenantZone() {
    try {
      final String zone =
          postgres
              .execInContainer(
                  "psql",
                  "-U",
                  postgres.getUsername(),
                  "-d",
                  "fineract_tenants",
                  "-tA",
                  "-c",
                  "SELECT timezone_id FROM tenants WHERE identifier = 'default'")
              .getStdout()
              .strip();
      return ZoneId.of(zone);
    } catch (Exception e) {
      throw new IllegalStateException("Could not read the default tenant's time zone", e);
    }
  }

  private static long findCodeValue(String value, String uniqueSuffix) {
    return Long.parseLong(
        querySingleValueInPostgres(
            """
            SELECT cv.id FROM m_code_value cv JOIN m_code c ON cv.code_id = c.id
            WHERE cv.code_value = %s AND c.code_name = %s
            """
                .formatted(sqlLiteral(value), sqlLiteral("MX713-" + uniqueSuffix))));
  }

  @Test
  @DisplayName("GET /v1/self/offices/{id}/details without auth returns 403")
  void retrieveDetails_withoutAuth_returns403() {
    given(SelfServiceTestUtils.requestSpec(getFineractPort()))
        .when()
        .get(SELF_OFFICES_PATH + "/" + officeId + "/details")
        .then()
        .statusCode(403);
  }

  @Test
  @DisplayName("GET /v1/self/offices/{id}/details with superuser returns 401")
  void retrieveDetails_withSuperUser_returns401() {
    given(SelfServiceTestUtils.requestSpecWithAuth(getFineractPort(), "mifos", "password"))
        .when()
        .get(SELF_OFFICES_PATH + "/" + officeId + "/details")
        .then()
        .statusCode(401);
  }

  @Test
  @DisplayName("GET /v1/self/offices/{id}/details with self-service user returns 200")
  void retrieveDetails_withSelfServiceUser_returns200() {
    Response response =
        given(
                SelfServiceTestUtils.requestSpecWithAuth(
                    getFineractPort(), selfServiceUsername, "password"))
            .when()
            .get(SELF_OFFICES_PATH + "/" + officeId + "/details")
            .then()
            .statusCode(200)
            .extract()
            .response();

    assertThat(response.jsonPath().getLong("id")).isEqualTo(officeId);
    assertThat(response.jsonPath().getString("name")).isNotBlank();
    assertThat(response.jsonPath().getString("address.state")).isEqualTo("Test State");
    assertThat(response.jsonPath().getString("geolocation.source")).isEqualTo("OFFICE_GEOLOCATION");
    assertThat(response.jsonPath().getList("schedule.days")).hasSize(7);
    assertThat(response.jsonPath().getList("services")).isNotEmpty();
  }

  @Test
  @DisplayName("GET /v1/self/offices/{id}/services without auth returns 403")
  void retrieveServices_withoutAuth_returns403() {
    given(SelfServiceTestUtils.requestSpec(getFineractPort()))
        .when()
        .get(SELF_OFFICES_PATH + "/" + officeId + "/services")
        .then()
        .statusCode(403);
  }

  @Test
  @DisplayName("GET /v1/self/offices/{id}/services with self-service user returns 200")
  void retrieveServices_withSelfServiceUser_returns200() {
    Response response =
        given(
                SelfServiceTestUtils.requestSpecWithAuth(
                    getFineractPort(), selfServiceUsername, "password"))
            .when()
            .get(SELF_OFFICES_PATH + "/" + officeId + "/services")
            .then()
            .statusCode(200)
            .extract()
            .response();

    List<?> services = response.jsonPath().getList("$");
    assertThat(services).isNotEmpty();
    assertThat(response.jsonPath().getString("[0].serviceName")).isNotBlank();
  }

  @Test
  @DisplayName("GET /v1/self/offices/{id}/geolocation without auth returns 403")
  void retrieveGeolocation_withoutAuth_returns403() {
    given(SelfServiceTestUtils.requestSpec(getFineractPort()))
        .when()
        .get(SELF_OFFICES_PATH + "/" + officeId + "/geolocation")
        .then()
        .statusCode(403);
  }

  @Test
  @DisplayName("GET /v1/self/offices/{id}/geolocation with self-service user returns 200")
  void retrieveGeolocation_withSelfServiceUser_returns200() {
    Response response =
        given(
                SelfServiceTestUtils.requestSpecWithAuth(
                    getFineractPort(), selfServiceUsername, "password"))
            .when()
            .get(SELF_OFFICES_PATH + "/" + officeId + "/geolocation")
            .then()
            .statusCode(200)
            .extract()
            .response();

    assertThat(response.jsonPath().getFloat("latitude")).isNotZero();
    assertThat(response.jsonPath().getFloat("longitude")).isNotZero();
  }

  @Test
  void retrieveAddress_resolvesStateAndCountry() {
    final Response response =
        customerRequest().get(SELF_OFFICES_PATH + "/" + officeId + "/address");
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.jsonPath().getString("state")).isEqualTo("Test State");
    assertThat(response.jsonPath().getString("country")).isEqualTo("Test Country");
    assertThat(response.jsonPath().getString("addressLine1")).isEqualTo("Unit 2");
    assertThat(response.jsonPath().getString("addressType")).isEqualTo("Test Address Type");
  }

  @Test
  void listOffices_resolvesStateAndCountry() {
    final Response response =
        customerRequest().queryParam("fields", "id,address").get(SELF_OFFICES_PATH);
    assertThat(response.statusCode()).isEqualTo(200);
    final String addressPath = "find { it.id == " + officeId + " }.address";
    assertThat(response.jsonPath().getString(addressPath + ".state")).isEqualTo("Test State");
    assertThat(response.jsonPath().getString(addressPath + ".country")).isEqualTo("Test Country");
  }

  @Test
  void retrieveOfficeById_returnsRequestedAddressAndGeolocation() {
    final String officePath = SELF_OFFICES_PATH + "/" + officeId;
    final Response details = customerRequest().get(officePath + "/details");
    final Response response =
        customerRequest().queryParam("fields", "id,address, geolocation").get(officePath);

    assertThat(details.statusCode()).isEqualTo(200);
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.jsonPath().getMap("$")).containsOnlyKeys("id", "address", "geolocation");
    assertThat(response.jsonPath().getInt("id")).isEqualTo(officeId);
    assertThat(response.jsonPath().getString("address.state")).isEqualTo("Test State");
    assertThat(response.jsonPath().getString("address.country")).isEqualTo("Test Country");
    assertThat(response.jsonPath().getMap("geolocation"))
        .containsKeys("latitude", "longitude")
        .containsEntry("source", "OFFICE_GEOLOCATION")
        .isEqualTo(details.jsonPath().getMap("geolocation"));
  }

  @Test
  void retrieveOfficeById_onlyAddsExplicitlyRequestedSections() {
    final String officePath = SELF_OFFICES_PATH + "/" + officeId;
    final Response address = customerRequest().queryParam("fields", "id,address").get(officePath);
    final Response geolocation =
        customerRequest().queryParam("fields", "id,geolocation").get(officePath);
    final Response id = customerRequest().queryParam("fields", "id").get(officePath);
    final Response defaults = customerRequest().get(officePath);

    assertThat(address.statusCode()).isEqualTo(200);
    assertThat(address.jsonPath().getMap("$")).containsOnlyKeys("id", "address");
    assertThat(geolocation.statusCode()).isEqualTo(200);
    assertThat(geolocation.jsonPath().getMap("$")).containsOnlyKeys("id", "geolocation");
    assertThat(id.statusCode()).isEqualTo(200);
    assertThat(id.jsonPath().getMap("$")).isEqualTo(Map.of("id", officeId));
    assertThat(defaults.statusCode()).isEqualTo(200);
    assertThat(defaults.jsonPath().getMap("$"))
        .containsKeys("id", "name", "fullName")
        .doesNotContainKeys("address", "geolocation");
  }

  @Test
  void retrieveOfficeById_omitsRequestedSectionsWhenUnconfigured() {
    final Response response =
        customerRequest()
            .queryParam("fields", "id,address,geolocation")
            .get(SELF_OFFICES_PATH + "/" + emptyOfficeId);

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.jsonPath().getMap("$")).isEqualTo(Map.of("id", emptyOfficeId));
  }

  @Test
  void officeLookups_returnRequestedFullNameEvenWhenUnconfigured() {
    final Response detail =
        customerRequest()
            .queryParam("fields", "id,fullName")
            .get(SELF_OFFICES_PATH + "/" + emptyOfficeId);
    assertThat(detail.statusCode()).isEqualTo(200);
    assertThat(detail.jsonPath().getMap("$"))
        .containsOnlyKeys("id", "fullName")
        .containsEntry("id", emptyOfficeId)
        .containsEntry("fullName", null);

    final Response list =
        customerRequest().queryParam("fields", "id,fullName").get(SELF_OFFICES_PATH);
    assertThat(list.statusCode()).isEqualTo(200);
    assertThat(list.jsonPath().getList("$", Map.class))
        .isNotEmpty()
        .allSatisfy(office -> assertThat(office).containsOnlyKeys("id", "fullName"))
        .contains(detail.jsonPath().getMap("$"));
  }

  @Test
  void retrieveOfficeByExternalId_returnsOnlyRequestedFields() {
    final String officePath = SELF_OFFICES_PATH + "/external-id/MX712-A-" + nearestSuffix;
    final Response response = customerRequest().queryParam("fields", "id").get(officePath);

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.jsonPath().getMap("$")).isEqualTo(Map.of("id", nearestA));

    final Response defaultResponse = customerRequest().get(officePath);
    assertThat(defaultResponse.statusCode()).isEqualTo(200);
    assertThat(defaultResponse.jsonPath().getMap("$"))
        .containsEntry("id", nearestA)
        .containsEntry("name", "Nearest A " + nearestSuffix)
        .doesNotContainKey("parentName");
  }

  @ParameterizedTest
  @ValueSource(strings = {"address", "geolocation"})
  void listOffices_ignoresSpaceAfterFieldSeparator(String field) {
    final Response compact =
        customerRequest().queryParam("fields", "id," + field).get(SELF_OFFICES_PATH);
    final Response spaced =
        customerRequest().queryParam("fields", "id, " + field).get(SELF_OFFICES_PATH);

    assertThat(compact.statusCode()).isEqualTo(200);
    assertThat(spaced.statusCode()).isEqualTo(200);
    final String headOfficePath = "find { it.id == " + officeId + " }";
    final Map<String, Object> expected = compact.jsonPath().getMap(headOfficePath);
    assertThat(expected).containsOnlyKeys("id", field).doesNotContainEntry(field, null);
    assertThat(spaced.jsonPath().<String, Object>getMap(headOfficePath)).isEqualTo(expected);
  }

  @Test
  void listOffices_returnsOnlyIdWhenRequested() {
    final Response response = customerRequest().queryParam("fields", "id").get(SELF_OFFICES_PATH);

    assertThat(response.statusCode()).isEqualTo(200);
    final String headOfficePath = "find { it.id == " + officeId + " }";
    assertThat(response.jsonPath().<String, Object>getMap(headOfficePath))
        .isEqualTo(Map.of("id", officeId));
  }

  @Test
  void retrieveSchedule_returnsSavedHoursInWeekdayOrder() {
    final Response response =
        customerRequest().get(SELF_OFFICES_PATH + "/" + officeId + "/schedules");
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.jsonPath().getList("days.weekday", String.class))
        .containsExactly(
            "MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY");
    assertThat(response.jsonPath().getString("days[0].openingTime")).isEqualTo("09:00");
    assertThat(response.jsonPath().getString("days[0].closingTime")).isEqualTo("17:00");
    assertThat(response.jsonPath().getBoolean("days[6].enabled")).isFalse();
    assertThat(response.jsonPath().getMap("days[6]")).containsEntry("openingTime", null);
  }

  @Test
  void missingProfileSections_returnEmptyResponses() {
    final String path = SELF_OFFICES_PATH + "/" + emptyOfficeId;
    final Response address = customerRequest().get(path + "/address");
    final Response geolocation = customerRequest().get(path + "/geolocation");
    final Response schedule = customerRequest().get(path + "/schedules");

    assertThat(address.statusCode()).isEqualTo(200);
    assertThat(address.jsonPath().getMap("$")).isEmpty();
    assertThat(geolocation.statusCode()).isEqualTo(200);
    assertThat(geolocation.jsonPath().getMap("$")).isEmpty();
    assertThat(schedule.statusCode()).isEqualTo(200);
    assertThat(schedule.jsonPath().getList("days")).isEmpty();
  }

  @Test
  @DisplayName("GET /v1/self/offices/{id}/address with self-service user returns success")
  void retrieveAddress_withSelfServiceUser_returnsSuccess() {
    int statusCode =
        given(
                SelfServiceTestUtils.requestSpecWithAuth(
                    getFineractPort(), selfServiceUsername, "password"))
            .when()
            .get(SELF_OFFICES_PATH + "/" + officeId + "/address")
            .then()
            .extract()
            .statusCode();

    assertThat(statusCode).isIn(200, 204);
  }

  @Test
  @DisplayName("GET /v1/self/offices/999999/details for non-existent office returns 404")
  void retrieveDetails_nonExistentOffice_returns404() {
    given(
            SelfServiceTestUtils.requestSpecWithAuth(
                getFineractPort(), selfServiceUsername, "password"))
        .when()
        .get(SELF_OFFICES_PATH + "/999999/details")
        .then()
        .statusCode(404);
  }

  @Test
  @DisplayName("GET /v1/self/offices/999999/services for non-existent office returns 404")
  void retrieveServices_nonExistentOffice_returns404() {
    given(
            SelfServiceTestUtils.requestSpecWithAuth(
                getFineractPort(), selfServiceUsername, "password"))
        .when()
        .get(SELF_OFFICES_PATH + "/999999/services")
        .then()
        .statusCode(404);
  }

  private static Response nearest(Map<String, Object> filters) {
    final Map<String, Object> query = new HashMap<>(filters);
    query.put("latitude", NEAREST_LATITUDE);
    query.put("longitude", NEAREST_LONGITUDE);
    return customerRequest().queryParams(query).get(SELF_OFFICES_PATH + "/nearest");
  }

  private static List<Integer> nearestIds(Map<String, Object> filters) {
    final Response response = nearest(filters);
    assertThat(response.statusCode()).as(response.asString()).isEqualTo(200);
    return response.jsonPath().getList("id", Integer.class);
  }

  @Test
  @DisplayName("GET /v1/self/offices/nearest orders offices by distance")
  void nearest_ordersByDistance() {
    final Response response = nearest(Map.of("limit", 3));

    assertThat(response.statusCode()).as(response.asString()).isEqualTo(200);
    assertThat(response.jsonPath().getList("id", Integer.class))
        .containsExactly(nearestA, nearestB, nearestC);
    assertThat(response.jsonPath().getList("distanceMeters", Integer.class))
        .satisfiesExactly(
            a -> assertThat(a).isBetween(1110, 1114),
            b -> assertThat(b).isBetween(2222, 2226),
            c -> assertThat(c).isBetween(3334, 3338));
    assertThat(response.jsonPath().getString("[0].geolocation.source"))
        .isEqualTo("OFFICE_GEOLOCATION");
    assertThat(response.jsonPath().getString("[2].geolocation.source")).isEqualTo("OFFICE_ADDRESS");
    assertThat(response.jsonPath().getString("[2].address.municipality"))
        .isEqualTo("Testville " + nearestSuffix);
    assertThat(response.jsonPath().getList("[0].services.serviceName", String.class))
        .containsExactlyInAnyOrder("Cash " + nearestSuffix, "Withdrawal " + nearestSuffix);
    assertThat(response.jsonPath().getBoolean("[1].openNow")).isFalse();
    assertThat(response.jsonPath().getMap("[2]")).containsEntry("openNow", null);
  }

  @Test
  @DisplayName("GET /v1/self/offices/nearest applies limit, radius and text filters")
  void nearest_appliesFilters() {
    // Other test classes share this database, so only the closest three are known.
    assertThat(nearestIds(Map.of()))
        .hasSizeLessThanOrEqualTo(5)
        .startsWith(nearestA, nearestB, nearestC);
    assertThat(nearestIds(Map.of("limit", 1))).containsExactly(nearestA);
    assertThat(nearestIds(Map.of("radiusKm", 2.5))).containsExactly(nearestA, nearestB);
    assertThat(nearestIds(Map.of("name", "EAREST b " + nearestSuffix))).containsExactly(nearestB);
    assertThat(nearestIds(Map.of("externalId", "MX712-C-" + nearestSuffix)))
        .containsExactly(nearestC);
    assertThat(nearestIds(Map.of("city", "testville " + nearestSuffix))).containsExactly(nearestC);
    assertThat(nearestIds(Map.of("name", "no such office " + nearestSuffix))).isEmpty();
  }

  @Test
  @DisplayName("GET /v1/self/offices/nearest requires every requested service")
  void nearest_filtersByServices() {
    assertThat(nearestIds(Map.of("services", "cash " + nearestSuffix)))
        .containsExactly(nearestA, nearestB);
    assertThat(
            nearestIds(
                Map.of("services", "CASH-" + nearestSuffix + ",withdrawal " + nearestSuffix)))
        .containsExactly(nearestA);
  }

  @Test
  @DisplayName("GET /v1/self/offices/nearest?openNow=true keeps only open offices")
  void nearest_openNow_keepsOnlyOpenOffices() {
    assumeTrue(nearestAIsOpenNow(), "the tenant clock passed office A's closing time");
    assertThat(nearest(Map.of("limit", 1)).jsonPath().getBoolean("[0].openNow")).isTrue();
    assertThat(nearestIds(Map.of("openNow", true, "radiusKm", 5))).containsExactly(nearestA);
  }

  @Test
  @DisplayName("GET /v1/self/offices/nearest?fields selects profile sections")
  void nearest_fieldsSelectSections() {
    final Response response = nearest(Map.of("limit", 1, "fields", "address"));

    assertThat(response.statusCode()).isEqualTo(200);
    final Map<String, Object> office = response.jsonPath().getMap("[0]");
    assertThat(office).containsKeys("id", "name", "distanceMeters", "openNow", "address");
    assertThat(office).doesNotContainKeys("geolocation", "schedule", "services");
  }

  @Test
  @DisplayName("GET /v1/self/offices/nearest with an invalid parameter returns 400")
  void nearest_invalidParameter_returns400() {
    customerRequest()
        .queryParam("latitude", 91)
        .queryParam("longitude", NEAREST_LONGITUDE)
        .get(SELF_OFFICES_PATH + "/nearest")
        .then()
        .statusCode(400);
    customerRequest()
        .queryParam("longitude", NEAREST_LONGITUDE)
        .get(SELF_OFFICES_PATH + "/nearest")
        .then()
        .statusCode(400);
    assertThat(nearest(Map.of("limit", 6)).statusCode()).isEqualTo(400);
  }

  @Test
  @DisplayName("GET /v1/self/offices/nearest without auth returns 403")
  void nearest_withoutAuth_returns403() {
    given(SelfServiceTestUtils.requestSpec(getFineractPort()))
        .queryParam("latitude", NEAREST_LATITUDE)
        .queryParam("longitude", NEAREST_LONGITUDE)
        .when()
        .get(SELF_OFFICES_PATH + "/nearest")
        .then()
        .statusCode(403);
  }

  @Test
  @DisplayName("GET /v1/self/offices/nearest with superuser returns 401")
  void nearest_withSuperUser_returns401() {
    staffRequest()
        .queryParam("latitude", NEAREST_LATITUDE)
        .queryParam("longitude", NEAREST_LONGITUDE)
        .when()
        .get(SELF_OFFICES_PATH + "/nearest")
        .then()
        .statusCode(401);
  }

  @Test
  void discoveryRequiresCustomerAuthentication() {
    String services = SelfServiceTestUtils.CONTEXT_PATH + "/api/v1/self/services";
    for (String path :
        List.of(
            services,
            services + "/REMITTANCE",
            services + "/REMITTANCE/offices",
            SELF_OFFICES_PATH + "/1/mobile-stops")) {
      given(SelfServiceTestUtils.requestSpec(getFineractPort())).get(path).then().statusCode(403);
      staffRequest().get(path).then().statusCode(401);
    }
  }

  @Test
  void disabledBranchesRemainAvailableByIdOnly() {
    int id = createOffice("Closed " + nearestSuffix, "closed-" + nearestSuffix);
    executeSqlInPostgres(
        """
        INSERT INTO m_office_operational_profile(office_id,status,status_reason,status_note,planned_reenable_on,created_by,updated_by)
        VALUES (%s,'DISABLED','Renovation','private','2030-04-02','it','it');
        INSERT INTO m_selfservice_office_geolocation(office_id,latitude,longitude) VALUES (%s,-45,170);
        """,
        id, id);
    var ids =
        customerRequest()
            .queryParam("fields", "id")
            .get(SELF_OFFICES_PATH)
            .then()
            .statusCode(200)
            .extract()
            .jsonPath()
            .getList("id", Integer.class);
    assertThat(ids).contains(officeId).doesNotContain(id);
    assertThat(nearestIds(Map.of("radiusKm", 1))).doesNotContain(id);
    for (String suffix : List.of("", "/details")) {
      var result =
          customerRequest()
              .get(SELF_OFFICES_PATH + "/" + id + suffix)
              .then()
              .statusCode(200)
              .extract()
              .jsonPath();
      assertThat(result.getString("status")).isEqualTo("DISABLED");
      assertThat(result.getString("statusReason")).isEqualTo("Renovation");
      assertThat(result.getString("plannedReenableOn")).isEqualTo("2030-04-02");
      assertThat(result.getMap("$")).doesNotContainKeys("statusNote", "createdBy");
    }
  }

  private static final String CATALOG = SelfServiceTestUtils.CONTEXT_PATH + "/api/v1/self/services";

  private record Fixture(String code, int id) {
    String service() {
      return CATALOG + "/" + code;
    }

    String branch() {
      return SELF_OFFICES_PATH + "/" + id;
    }
  }

  private static Fixture mobileFixture() {
    String code =
        "REM_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(java.util.Locale.ROOT);
    int id = createOffice("Mobile " + code, "mobile-" + code);

    executeSqlInPostgres(
        """
        INSERT INTO m_office_operational_profile(office_id,office_type,created_by,updated_by) VALUES (%s,'MOBILE','it','it');
        INSERT INTO m_selfservice_office_geolocation(office_id,latitude,longitude) VALUES (%s,10,10);
        INSERT INTO m_office_mobile_stop(office_id,stop_name,weekday,arrival_time,departure_time,latitude,longitude,is_active,created_by,updated_by)
        VALUES (%s,'Market',4,'09:00','12:00',22,33,true,'it','it'),(%s,'Old',3,'08:00','09:00',22,33,false,'it','it');
        INSERT INTO m_service_catalog(code,name,customer_instructions,created_by,updated_by)
        VALUES (%s,'Remittance','Bring ID','it','it');
        INSERT INTO m_service_requirement(service_id,requirement_type,name,is_mandatory,display_order,created_by,updated_by)
        SELECT id,'DOCUMENT','Official ID',true,1,'it','it' FROM m_service_catalog WHERE code=%s;
        INSERT INTO m_selfservice_office_service(office_id,service_name,catalog_service_id)
        SELECT %s,'Local remittance',id FROM m_service_catalog WHERE code=%s;
        INSERT INTO m_selfservice_office_service(office_id,service_name) VALUES (%s,'Legacy');
        """,
        id, id, id, id, code, code, id, code, id);
    return new Fixture(code, id);
  }

  @Test
  void catalogIncludesRequirementsAndLegacyServices() {
    var f = mobileFixture();
    String code = f.code();
    String branch = f.branch();
    String service = f.service();
    assertThat(
            customerRequest()
                .get(CATALOG)
                .then()
                .statusCode(200)
                .extract()
                .jsonPath()
                .getList("code", String.class))
        .contains(code);
    var item = customerRequest().get(service).then().statusCode(200).extract().jsonPath();
    assertThat(item.getString("requirements[0].name")).isEqualTo("Official ID");
    assertThat(item.getBoolean("requirements[0].mandatory")).isTrue();
    var services =
        customerRequest().get(branch + "/services").then().statusCode(200).extract().jsonPath();
    assertThat(services.getString("[0].code")).isEqualTo(code);
    assertThat(services.getBoolean("[0].requirements[0].mandatory")).isTrue();
    assertThat(services.getString("[1].serviceName")).isEqualTo("Legacy");
    assertThat(services.getList("[1].requirements")).isEmpty();
  }

  @Test
  void mobileDiscoveryUsesStopCoordinatesAndCatalogCode() {
    var f = mobileFixture();
    String code = f.code();
    String branch = f.branch();
    String service = f.service();
    int id = f.id();
    assertThat(
            customerRequest()
                .get(branch + "/mobile-stops")
                .then()
                .statusCode(200)
                .extract()
                .jsonPath()
                .getList("name", String.class))
        .containsExactly("Market");
    assertThat(
            customerRequest()
                .queryParam("serviceCode", code)
                .get(SELF_OFFICES_PATH)
                .then()
                .statusCode(200)
                .extract()
                .jsonPath()
                .getList("id", Integer.class))
        .containsExactly(id);
    assertThat(
            customerRequest()
                .get(service + "/offices")
                .then()
                .statusCode(200)
                .extract()
                .jsonPath()
                .getList("id", Integer.class))
        .containsExactly(id);
    for (String path :
        List.of(service + "/offices", SELF_OFFICES_PATH + "/nearest?services=" + code)) {
      var results =
          customerRequest()
              .queryParams(Map.of("latitude", 22, "longitude", 33, "radiusKm", 1))
              .get(path)
              .then()
              .statusCode(200)
              .extract()
              .jsonPath();
      assertThat(results.getList("id", Integer.class)).containsExactly(id);
      assertThat(results.getString("[0].nextStop.weekday")).isEqualTo("THURSDAY");
      assertThat(results.getInt("[0].distanceMeters")).isZero();
    }
  }

  @Test
  void inactiveAssignmentsAndCatalogServicesAreHidden() {
    var f = mobileFixture();
    String code = f.code();
    String branch = f.branch();
    String service = f.service();
    int id = f.id();
    executeSqlInPostgres(
        "UPDATE m_selfservice_office_service SET is_active=false WHERE office_id=%s AND"
            + " catalog_service_id IS NOT NULL;",
        id);
    assertThat(
            customerRequest()
                .get(service + "/offices")
                .then()
                .statusCode(200)
                .extract()
                .jsonPath()
                .getList("$"))
        .isEmpty();
    executeSqlInPostgres(
        "UPDATE m_selfservice_office_service SET is_active=true WHERE office_id=%s; UPDATE"
            + " m_service_catalog SET is_active=false WHERE code=%s;",
        id, code);
    assertThat(
            customerRequest()
                .get(branch + "/services")
                .then()
                .statusCode(200)
                .extract()
                .jsonPath()
                .getList("name", String.class))
        .containsExactly("Legacy");
    customerRequest().get(service).then().statusCode(404);
  }

  @Test
  void disabledSiblingIsExcludedEvenWhenCoreReturnsAllBranches() {
    int id = createOffice("Sibling " + nearestSuffix, "sibling-" + nearestSuffix);
    executeSqlInPostgres(
        """
        INSERT INTO m_office_operational_profile(office_id,status,status_reason,planned_reenable_on,created_by,updated_by)
        VALUES (%s,'DISABLED','Repair','2030-04-01','it','it');
        """,
        id);
    for (String fields : List.of("id", "id,name,status")) {
      var result =
          childRequest()
              .queryParam("includeAllOffices", true)
              .queryParam("fields", fields)
              .get(SELF_OFFICES_PATH)
              .then()
              .statusCode(200)
              .extract()
              .jsonPath();
      assertThat(result.getList("id", Integer.class))
          .contains(nearestA, nearestB)
          .doesNotContain(id);
    }
    var direct =
        childRequest()
            .queryParam("fields", "status,plannedReenableOn")
            .get(SELF_OFFICES_PATH + "/" + id)
            .then()
            .statusCode(200)
            .extract()
            .jsonPath();
    assertThat(direct.getMap("$")).containsOnlyKeys("status", "plannedReenableOn");
    assertThat(direct.getString("status")).isEqualTo("DISABLED");
    assertThat(direct.getString("plannedReenableOn")).isEqualTo("2030-04-01");
    childRequest().get(SELF_OFFICES_PATH + "/" + id + "/details").then().statusCode(404);
    var parents =
        customerRequest()
            .get(SELF_OFFICES_PATH + "/template")
            .then()
            .statusCode(200)
            .extract()
            .jsonPath()
            .getList("allowedParents.id", Integer.class);
    assertThat(parents).contains(nearestA).doesNotContain(id);
  }

  @Test
  void serviceFilterRespectsCoreOfficeScopeAndExcludesDisabledSiblings() {
    var f = mobileFixture();
    int disabled = createOffice("Closed " + f.code(), "closed-" + f.code());
    executeSqlInPostgres(
        """
        INSERT INTO m_office_operational_profile(office_id,status,status_reason,planned_reenable_on,created_by,updated_by)
        VALUES (%s,'DISABLED','Repair','2030-04-01','it','it');
        INSERT INTO m_selfservice_office_service(office_id,service_name,catalog_service_id)
        SELECT %s,'Local remittance',id FROM m_service_catalog WHERE code=%s;
        """,
        disabled, disabled, f.code());
    for (boolean all : List.of(false, true)) {
      var ids =
          childRequest()
              .queryParam("serviceCode", f.code())
              .queryParam("includeAllOffices", all)
              .queryParam("fields", "id")
              .get(SELF_OFFICES_PATH)
              .then()
              .statusCode(200)
              .extract()
              .jsonPath()
              .getList("id", Integer.class);
      if (all) assertThat(ids).containsExactly(f.id());
      else assertThat(ids).isEmpty();
    }
    var result =
        childRequest()
            .queryParam("serviceCode", f.code())
            .queryParam("includeAllOffices", true)
            .get(SELF_OFFICES_PATH)
            .then()
            .statusCode(200)
            .extract()
            .jsonPath();
    assertThat(result.getList("id", Integer.class)).containsExactly(f.id());
    assertThat(result.getString("[0].officeType")).isEqualTo("MOBILE");
  }

  @Test
  void externalIdReturnsClosureDetailsAndHonorsFieldSelection() {
    String external = "repair-" + nearestSuffix;
    int id = createOffice("Repair " + nearestSuffix, external);
    executeSqlInPostgres(
        """
        INSERT INTO m_office_operational_profile(office_id,status,status_reason,status_note,planned_reenable_on,created_by,updated_by)
        VALUES (%s,'DISABLED','Repair','private','2030-04-01','it','it');
        """,
        id);
    var path = SELF_OFFICES_PATH + "/external-id/" + external;
    var result = customerRequest().get(path).then().statusCode(200).extract().jsonPath();
    assertThat(result.getString("officeType")).isEqualTo("FIXED");
    assertThat(result.getString("status")).isEqualTo("DISABLED");
    assertThat(result.getString("statusReason")).isEqualTo("Repair");
    assertThat(result.getString("plannedReenableOn")).isEqualTo("2030-04-01");
    assertThat(result.getMap("$")).doesNotContainKeys("statusNote", "createdBy");
    var partial =
        customerRequest()
            .queryParam("fields", "id,status")
            .get(path)
            .then()
            .statusCode(200)
            .extract()
            .jsonPath();
    assertThat(partial.getMap("$")).containsOnlyKeys("id", "status");
    assertThat(partial.getString("status")).isEqualTo("DISABLED");
  }

  @Test
  void serviceSearchRanksMultipleOfficesBeforeApplyingTheLimit() {
    var f = mobileFixture();
    var expected = new java.util.ArrayList<Integer>();
    for (int i = 6; i >= 1; i--) {
      int id = createOffice("Rank " + i + " " + f.code(), "rank-" + i + "-" + f.code());
      expected.addFirst(id);
      executeSqlInPostgres(
          """
          INSERT INTO m_selfservice_office_geolocation(office_id,latitude,longitude) VALUES (%s,%s,33);
          INSERT INTO m_selfservice_office_service(office_id,service_name,catalog_service_id)
          SELECT %s,'Remittance',id FROM m_service_catalog WHERE code=%s;
          """,
          id, 22 + i * 0.01, id, f.code());
    }
    expected.addFirst(f.id());
    var path = f.service() + "/offices";
    assertThat(
            customerRequest()
                .get(path)
                .then()
                .statusCode(200)
                .extract()
                .jsonPath()
                .getList("id", Integer.class))
        .containsExactlyInAnyOrderElementsOf(expected);
    assertThat(
            customerRequest()
                .queryParams(Map.of("latitude", 22, "longitude", 33))
                .get(path)
                .then()
                .statusCode(200)
                .extract()
                .jsonPath()
                .getList("id", Integer.class))
        .containsExactlyElementsOf(expected.subList(0, 5));
    assertThat(
            customerRequest()
                .queryParams(Map.of("latitude", 22, "longitude", 33, "radiusKm", 2.5))
                .get(path)
                .then()
                .statusCode(200)
                .extract()
                .jsonPath()
                .getList("id", Integer.class))
        .containsExactlyElementsOf(expected.subList(0, 3));
  }

  @Test
  void mobileWithoutUsableStopNeverFallsBackToItsPin() {
    var f = mobileFixture();
    executeSqlInPostgres(
        "UPDATE m_office_mobile_stop SET latitude=NULL,longitude=NULL WHERE office_id=%s;", f.id());
    var search = Map.of("latitude", 10, "longitude", 10, "services", f.code());
    assertThat(
            customerRequest()
                .queryParams(search)
                .get(SELF_OFFICES_PATH + "/nearest")
                .then()
                .statusCode(200)
                .extract()
                .jsonPath()
                .getList("$"))
        .isEmpty();
    executeSqlInPostgres(
        "UPDATE m_office_mobile_stop SET is_active=false WHERE office_id=%s;", f.id());
    assertThat(
            customerRequest()
                .queryParams(search)
                .get(SELF_OFFICES_PATH + "/nearest")
                .then()
                .statusCode(200)
                .extract()
                .jsonPath()
                .getList("$"))
        .isEmpty();
    assertThat(
            customerRequest()
                .get(f.branch() + "/mobile-stops")
                .then()
                .statusCode(200)
                .extract()
                .jsonPath()
                .getList("$"))
        .isEmpty();
  }

  @Test
  void mobileCityFilterUsesRegisteredAddressAndDistanceUsesStop() {
    var f = mobileFixture();
    staffRequest()
        .body(
            Map.of(
                "street",
                "Registered Road",
                "city",
                "Registered",
                "stateProvinceId",
                findCodeValue("Test State", nearestSuffix),
                "countryId",
                findCodeValue("Test Country", nearestSuffix),
                "addressTypeId",
                findCodeValue("Test Address Type", nearestSuffix),
                "latitude",
                10,
                "longitude",
                10,
                "locale",
                "en"))
        .post(SelfServiceTestUtils.CONTEXT_PATH + "/api/v2/offices/" + f.id() + "/addresses")
        .then()
        .statusCode(200);
    executeSqlInPostgres(
        "UPDATE m_office_mobile_stop SET address='Visiting' WHERE office_id=%s;", f.id());
    var query = Map.of("latitude", 22, "longitude", 33, "radiusKm", 1, "services", f.code());
    assertThat(
            customerRequest()
                .queryParams(query)
                .queryParam("city", "Registered")
                .get(SELF_OFFICES_PATH + "/nearest")
                .then()
                .statusCode(200)
                .extract()
                .jsonPath()
                .getList("id", Integer.class))
        .containsExactly(f.id());
    assertThat(
            customerRequest()
                .queryParams(query)
                .queryParam("city", "Visiting")
                .get(SELF_OFFICES_PATH + "/nearest")
                .then()
                .statusCode(200)
                .extract()
                .jsonPath()
                .getList("$"))
        .isEmpty();
  }

  @Test
  void unknownAndMalformedCodes() {
    customerRequest().get(CATALOG + "/UNKNOWN_" + nearestSuffix).then().statusCode(404);
    customerRequest()
        .get(CATALOG + "/UNKNOWN_" + nearestSuffix + "/offices")
        .then()
        .statusCode(404);
    customerRequest().queryParam("serviceCode", " ").get(SELF_OFFICES_PATH).then().statusCode(400);
    customerRequest()
        .queryParam("serviceCode", "X".repeat(101))
        .get(SELF_OFFICES_PATH)
        .then()
        .statusCode(400);
  }
}
