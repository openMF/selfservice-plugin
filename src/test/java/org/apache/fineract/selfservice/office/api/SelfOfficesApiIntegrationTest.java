/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import io.restassured.response.Response;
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
}
