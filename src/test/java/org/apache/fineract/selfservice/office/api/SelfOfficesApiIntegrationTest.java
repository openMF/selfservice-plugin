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

class SelfOfficesApiIntegrationTest extends SelfServiceIntegrationTestBase {

  private static final String SELF_OFFICES_PATH = SelfServiceTestUtils.SELF_OFFICES_PATH;

  private static String headOfficeUser;
  private static String branchAUser;
  private static int headOfficeId;
  private static int branchAId;
  private static int branchBId;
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
    headOfficeUser = "office_ho_" + uniqueSuffix;
    branchAUser = "office_ba_" + uniqueSuffix;
    headOfficeId = 1;

    // Create two sibling child offices under Head Office (1)
    branchAId = createOffice("Branch A " + uniqueSuffix, "BA-" + uniqueSuffix, headOfficeId);
    branchBId = createOffice("Branch B " + uniqueSuffix, "BB-" + uniqueSuffix, headOfficeId);

    // Ensure m_office_address and m_selfservice_office_working_hours tables exist in Postgres
    // (created by Savings Plugin in full deployments; created here if standalone IT container lacks
    // Savings Plugin)
    executeSqlInPostgres(
        """
        CREATE TABLE IF NOT EXISTS m_office_address (
            id BIGSERIAL PRIMARY KEY,
            office_id BIGINT NOT NULL UNIQUE REFERENCES m_office(id),
            address_id BIGINT NOT NULL REFERENCES m_address(id),
            address_type_id INT NOT NULL REFERENCES m_code_value(id),
            is_active BOOLEAN NOT NULL DEFAULT TRUE
        );
        CREATE TABLE IF NOT EXISTS m_selfservice_office_working_hours (
            id BIGSERIAL PRIMARY KEY,
            office_id BIGINT NOT NULL REFERENCES m_office(id),
            weekday VARCHAR(9) NOT NULL,
            enabled BOOLEAN NOT NULL DEFAULT FALSE,
            opening_time TIME,
            closing_time TIME,
            CONSTRAINT uk_it_office_working_hours_day UNIQUE (office_id, weekday)
        );
        """);

    // Seed m_code + m_code_value entries for state, country, and address type
    executeSqlInPostgres(
        """
        INSERT INTO m_code(code_name, is_system_defined)
        SELECT 'STATE', false WHERE NOT EXISTS (SELECT 1 FROM m_code WHERE code_name = 'STATE');
        INSERT INTO m_code(code_name, is_system_defined)
        SELECT 'COUNTRY', false WHERE NOT EXISTS (SELECT 1 FROM m_code WHERE code_name = 'COUNTRY');
        INSERT INTO m_code(code_name, is_system_defined)
        SELECT 'ADDRESS_TYPE', false WHERE NOT EXISTS (SELECT 1 FROM m_code WHERE code_name = 'ADDRESS_TYPE');

        INSERT INTO m_code_value(code_id, code_value, order_position, is_active, is_mandatory)
        SELECT c.id, 'CDMX', 1, true, false FROM m_code c
        WHERE c.code_name = 'STATE'
          AND NOT EXISTS (SELECT 1 FROM m_code_value cv WHERE cv.code_id = c.id AND cv.code_value = 'CDMX');

        INSERT INTO m_code_value(code_id, code_value, order_position, is_active, is_mandatory)
        SELECT c.id, 'Mexico', 1, true, false FROM m_code c
        WHERE c.code_name = 'COUNTRY'
          AND NOT EXISTS (SELECT 1 FROM m_code_value cv WHERE cv.code_id = c.id AND cv.code_value = 'Mexico');

        INSERT INTO m_code_value(code_id, code_value, order_position, is_active, is_mandatory)
        SELECT c.id, 'Branch', 1, true, false FROM m_code c
        WHERE c.code_name = 'ADDRESS_TYPE'
          AND NOT EXISTS (SELECT 1 FROM m_code_value cv WHERE cv.code_id = c.id AND cv.code_value = 'Branch');
        """);

    // Seed address for Head Office (1) with state_province_id, country_id, address_type_id
    executeSqlInPostgres(
        """
        WITH new_addr AS (
            INSERT INTO m_address(
                street, address_line_1, address_line_2, address_line_3,
                town_village, city, county_district,
                state_province_id, country_id, postal_code, latitude, longitude
            )
            VALUES (
                'Av. Paseo de la Reforma 505', 'Floor 12', 'Suite 1200', 'Torre Mayor',
                'Cuauhtemoc', 'Mexico City', 'Cuauhtemoc District',
                (SELECT cv.id FROM m_code_value cv JOIN m_code c ON cv.code_id = c.id WHERE c.code_name = 'STATE' AND cv.code_value = 'CDMX' LIMIT 1),
                (SELECT cv.id FROM m_code_value cv JOIN m_code c ON cv.code_id = c.id WHERE c.code_name = 'COUNTRY' AND cv.code_value = 'Mexico' LIMIT 1),
                '06500', 19.4240000, -99.1750000
            )
            RETURNING id
        )
        INSERT INTO m_office_address(office_id, address_id, address_type_id, is_active)
        SELECT %s, id,
            (SELECT cv.id FROM m_code_value cv JOIN m_code c ON cv.code_id = c.id WHERE c.code_name = 'ADDRESS_TYPE' AND cv.code_value = 'Branch' LIMIT 1),
            true
        FROM new_addr
        ON CONFLICT (office_id) DO NOTHING;
        """,
        headOfficeId);

    // Seed address-only geolocation for Branch A (no m_selfservice_office_geolocation row)
    executeSqlInPostgres(
        """
        WITH branch_addr AS (
            INSERT INTO m_address(street, city, state_province_id, country_id, postal_code, latitude, longitude)
            VALUES (
                'Av. Vallarta 1000', 'Guadalajara',
                (SELECT cv.id FROM m_code_value cv JOIN m_code c ON cv.code_id = c.id WHERE c.code_name = 'STATE' AND cv.code_value = 'CDMX' LIMIT 1),
                (SELECT cv.id FROM m_code_value cv JOIN m_code c ON cv.code_id = c.id WHERE c.code_name = 'COUNTRY' AND cv.code_value = 'Mexico' LIMIT 1),
                '44100', 20.6736000, -103.3440000
            )
            RETURNING id
        )
        INSERT INTO m_office_address(office_id, address_id, address_type_id, is_active)
        SELECT %s, id,
            (SELECT cv.id FROM m_code_value cv JOIN m_code c ON cv.code_id = c.id WHERE c.code_name = 'ADDRESS_TYPE' AND cv.code_value = 'Branch' LIMIT 1),
            true
        FROM branch_addr
        ON CONFLICT (office_id) DO NOTHING;
        """,
        branchAId);

    // Seed service and primary geolocation for Head Office
    executeSqlInPostgres(
        """
        INSERT INTO m_selfservice_office_service(office_id, service_name, service_external_id, working_hours)
        VALUES (%s, %s, %s, %s);
        """,
        headOfficeId,
        "Account Opening " + uniqueSuffix,
        "SVC-" + uniqueSuffix,
        "Mon-Fri 09:00-17:00");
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
        headOfficeId, headOfficeId);

    // Seed full 7-day weekly schedule for Head Office (including disabled Sunday)
    executeSqlInPostgres(
        """
        INSERT INTO m_selfservice_office_working_hours(office_id, weekday, enabled, opening_time, closing_time)
        VALUES
            (%s, 'SUNDAY',    false, NULL,    NULL),
            (%s, 'FRIDAY',    true,  '09:00', '17:00'),
            (%s, 'MONDAY',    true,  '09:00', '17:00'),
            (%s, 'WEDNESDAY', true,  '09:00', '17:00'),
            (%s, 'SATURDAY',  true,  '09:00', '13:00'),
            (%s, 'TUESDAY',   true,  '09:00', '17:00'),
            (%s, 'THURSDAY',  true,  '09:00', '17:00')
        ON CONFLICT (office_id, weekday) DO NOTHING;
        """,
        headOfficeId,
        headOfficeId,
        headOfficeId,
        headOfficeId,
        headOfficeId,
        headOfficeId,
        headOfficeId);

    // Create self-service users for Head Office and Branch A
    createSelfServiceUser(headOfficeUser, headOfficeId, uniqueSuffix + "_ho");
    createSelfServiceUser(branchAUser, branchAId, uniqueSuffix + "_ba");
  }

  private static int createOffice(String name, String externalId, int parentId) {
    Map<String, Object> body = new HashMap<>();
    body.put("name", name);
    body.put("externalId", externalId);
    body.put("parentId", parentId);
    body.put("openingDate", "01 January 2026");
    body.put("dateFormat", "dd MMMM yyyy");
    body.put("locale", "en");

    Integer id =
        given(SelfServiceTestUtils.requestSpecWithAuth(getFineractPort(), "mifos", "password"))
            .body(body)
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
    assertThat(id).isNotNull();
    return id;
  }

  private static void createSelfServiceUser(String username, int officeId, String suffix) {

    Map<String, Object> clientBody = new HashMap<>();
    clientBody.put("officeId", officeId);
    clientBody.put("legalFormId", 1);
    clientBody.put("firstname", "OffTest");
    clientBody.put("lastname", "cli_" + suffix);
    clientBody.put("externalId", "offcli_" + suffix);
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
        officeId, username, username + "@fineract.org", roleId, clientId);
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
        .get(SELF_OFFICES_PATH + "/" + headOfficeId + "/details")
        .then()
        .statusCode(403);
  }

  @Test
  @DisplayName("GET /v1/self/offices/{id}/details with superuser returns 401")
  void retrieveDetails_withSuperUser_returns401() {
    given(SelfServiceTestUtils.requestSpecWithAuth(getFineractPort(), "mifos", "password"))
        .when()
        .get(SELF_OFFICES_PATH + "/" + headOfficeId + "/details")
        .then()
        .statusCode(401);
  }

  @Test
  @DisplayName("GET /v1/self/offices/{id}/details returns full consolidated profile")
  void retrieveDetails_fullConsolidatedProfile_returns200() {
    Response response =
        given(
                SelfServiceTestUtils.requestSpecWithAuth(
                    getFineractPort(), headOfficeUser, "password"))
            .when()
            .get(SELF_OFFICES_PATH + "/" + headOfficeId + "/details")
            .then()
            .statusCode(200)
            .extract()
            .response();

    assertThat(response.jsonPath().getLong("id")).isEqualTo(headOfficeId);
    assertThat(response.jsonPath().getString("name")).isNotBlank();
    assertThat(response.jsonPath().getString("openingDate")).isNotBlank();
    assertThat(response.jsonPath().getString("address.state")).isEqualTo("CDMX");
    assertThat(response.jsonPath().getString("address.country")).isEqualTo("Mexico");
    assertThat(response.jsonPath().getString("address.addressLine1")).isEqualTo("Floor 12");
    assertThat(response.jsonPath().getString("address.state")).isEqualTo("Test State");
    assertThat(response.jsonPath().getString("geolocation.source")).isEqualTo("OFFICE_GEOLOCATION");
    assertThat(response.jsonPath().getList("schedule.days")).hasSize(7);
    assertThat(response.jsonPath().getList("services")).isNotEmpty();
  }

  @Test
  @DisplayName("GET /v1/self/offices/{id}/details?fields=schedule,services filters sections")
  void retrieveDetails_withFieldsFilter_returnsOnlyRequestedSections() {
    Response response =
        given(
                SelfServiceTestUtils.requestSpecWithAuth(
                    getFineractPort(), headOfficeUser, "password"))
            .queryParam("fields", "schedule,services")
            .when()
            .get(SELF_OFFICES_PATH + "/" + headOfficeId + "/details")
            .then()
            .statusCode(200)
            .extract()
            .response();

    assertThat(response.jsonPath().getLong("id")).isEqualTo(headOfficeId);
    assertThat(response.jsonPath().getObject("address", Map.class)).isNull();
    assertThat(response.jsonPath().getObject("geolocation", Map.class)).isNull();
    assertThat(response.jsonPath().getList("schedule.days")).hasSize(7);
    assertThat(response.jsonPath().getList("services")).isNotEmpty();
  }

  @Test
  @DisplayName(
      "GET /v1/self/offices/{id}/address returns extended address with resolved state and country")
  void retrieveAddress_withSeededAddress_returns200WithStateAndCountry() {
    Response response =
        given(
                SelfServiceTestUtils.requestSpecWithAuth(
                    getFineractPort(), headOfficeUser, "password"))
            .when()
            .get(SELF_OFFICES_PATH + "/" + headOfficeId + "/address")
            .then()
            .statusCode(200)
            .extract()
            .response();

    assertThat(response.jsonPath().getString("streetAndNumber"))
        .isEqualTo("Av. Paseo de la Reforma 505");
    assertThat(response.jsonPath().getString("addressLine1")).isEqualTo("Floor 12");
    assertThat(response.jsonPath().getString("addressLine2")).isEqualTo("Suite 1200");
    assertThat(response.jsonPath().getString("addressLine3")).isEqualTo("Torre Mayor");
    assertThat(response.jsonPath().getString("townVillage")).isEqualTo("Cuauhtemoc");
    assertThat(response.jsonPath().getString("countyDistrict")).isEqualTo("Cuauhtemoc District");
    assertThat(response.jsonPath().getString("postalCode")).isEqualTo("06500");
    assertThat(response.jsonPath().getString("municipality")).isEqualTo("Mexico City");
    assertThat(response.jsonPath().getString("state")).isEqualTo("CDMX");
    assertThat(response.jsonPath().getString("country")).isEqualTo("Mexico");
    assertThat(response.jsonPath().getString("addressType")).isEqualTo("Branch");
    assertThat(response.jsonPath().getFloat("latitude")).isNotZero();
    assertThat(response.jsonPath().getFloat("longitude")).isNotZero();
  }

  @Test
  @DisplayName("GET /v1/self/offices returns 200 with enriched address state and country")
  void retrieveOffices_returnsEnrichedAddressWithoutSqlError() {
    Response response =
        given(
                SelfServiceTestUtils.requestSpecWithAuth(
                    getFineractPort(), headOfficeUser, "password"))
            .when()
            .get(SELF_OFFICES_PATH)
            .then()
            .statusCode(200)
            .extract()
            .response();

    String state =
        response.jsonPath().getString("find { it.id == " + headOfficeId + " }.address.state");
    String country =
        response.jsonPath().getString("find { it.id == " + headOfficeId + " }.address.country");
    assertThat(state).isEqualTo("CDMX");
    assertThat(country).isEqualTo("Mexico");
  }

  @Test
  @DisplayName(
      "GET /v1/self/offices/{id}/schedules returns 7-day schedule ordered Monday to Sunday")
  void retrieveSchedules_withSeededWeek_returnsOrderedDays() {
    Response response =
        given(
                SelfServiceTestUtils.requestSpecWithAuth(
                    getFineractPort(), headOfficeUser, "password"))
            .when()
            .get(SELF_OFFICES_PATH + "/" + headOfficeId + "/schedules")
            .then()
            .statusCode(200)
            .extract()
            .response();

    assertThat(response.jsonPath().getLong("officeId")).isEqualTo(headOfficeId);
    List<String> weekdays = response.jsonPath().getList("days.weekday");
    assertThat(weekdays)
        .containsExactly(
            "MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY");
    assertThat(response.jsonPath().getString("days[0].openingTime")).isEqualTo("09:00");
    assertThat(response.jsonPath().getString("days[0].closingTime")).isEqualTo("17:00");
    assertThat(response.jsonPath().getBoolean("days[6].enabled")).isFalse();
    assertThat(response.jsonPath().getString("days[6].openingTime")).isNull();
  }

  @Test
  @DisplayName("GET /v1/self/offices/{id}/geolocation falls back to OFFICE_ADDRESS coordinates")
  void retrieveGeolocation_whenPrimaryMissing_fallsBackToAddress() {
    Response response =
        given(
                SelfServiceTestUtils.requestSpecWithAuth(
                    getFineractPort(), headOfficeUser, "password"))
            .when()
            .get(SELF_OFFICES_PATH + "/" + branchAId + "/geolocation")
            .then()
            .statusCode(200)
            .extract()
            .response();

    assertThat(response.jsonPath().getString("source")).isEqualTo("OFFICE_ADDRESS");
    assertThat(response.jsonPath().getFloat("latitude")).isNotZero();
    assertThat(response.jsonPath().getFloat("longitude")).isNotZero();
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
  @DisplayName("Unconfigured office returns consistent empty states (never bare null)")
  void unconfiguredOffice_returnsConsistentEmptyStates() {
    String addrBody =
        given(
                SelfServiceTestUtils.requestSpecWithAuth(
                    getFineractPort(), headOfficeUser, "password"))
            .when()
            .get(SELF_OFFICES_PATH + "/" + branchBId + "/address")
            .then()
            .statusCode(200)
            .extract()
            .asString();
    assertThat(addrBody.trim()).isEqualTo("{}");

    String geoBody =
        given(
                SelfServiceTestUtils.requestSpecWithAuth(
                    getFineractPort(), headOfficeUser, "password"))
            .when()
            .get(SELF_OFFICES_PATH + "/" + branchBId + "/geolocation")
            .then()
            .statusCode(200)
            .extract()
            .asString();
    assertThat(geoBody.trim()).isEqualTo("{}");

    Response schedResp =
        given(
                SelfServiceTestUtils.requestSpecWithAuth(
                    getFineractPort(), headOfficeUser, "password"))
            .when()
            .get(SELF_OFFICES_PATH + "/" + branchBId + "/schedules")
            .then()
            .statusCode(200)
            .extract()
            .response();
    assertThat(schedResp.jsonPath().getList("days")).isEmpty();

    Response svcResp =
        given(
                SelfServiceTestUtils.requestSpecWithAuth(
                    getFineractPort(), headOfficeUser, "password"))
            .when()
            .get(SELF_OFFICES_PATH + "/" + branchBId + "/services")
            .then()
            .statusCode(200)
            .extract()
            .response();
    assertThat(svcResp.jsonPath().getList("$")).isEmpty();
  }

  @Test
  @DisplayName("Sibling branch outside user hierarchy returns 404 on every endpoint")
  void siblingBranch_returns404OnAllEndpoints() {
    for (String suffix :
        List.of("/details", "/address", "/geolocation", "/schedules", "/services")) {
      given(SelfServiceTestUtils.requestSpecWithAuth(getFineractPort(), branchAUser, "password"))
          .when()
          .get(SELF_OFFICES_PATH + "/" + branchBId + suffix)
          .then()
          .statusCode(404);
    }
  }

  @Test
  @DisplayName("Migration ss-0022-1 aligns m_selfservice_office_service column lengths")
  void officeServiceTable_hasAlignedColumnLengths() {
    String serviceNameLen =
        querySingleValueInPostgres(
            "SELECT character_maximum_length FROM information_schema.columns"
                + " WHERE table_name = 'm_selfservice_office_service' AND column_name = 'service_name';");
    String workingHoursLen =
        querySingleValueInPostgres(
            "SELECT character_maximum_length FROM information_schema.columns"
                + " WHERE table_name = 'm_selfservice_office_service' AND column_name = 'working_hours';");

    assertThat(serviceNameLen).isEqualTo("255");
    assertThat(workingHoursLen).isEqualTo("500");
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
}
