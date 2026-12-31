/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.fineract.selfservice.testing.support.SelfServiceIntegrationTestBase;
import org.apache.fineract.selfservice.testing.support.SelfServiceTestUtils;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

/**
 * The shareholders of a company, from its enrolment to the decision of staff, on a real Fineract
 * and with a real mail server: the link is read from the e-mail, the only place it exists in.
 */
class ShareholderApiIntegrationTest extends SelfServiceIntegrationTestBase {

  private static final String API = SelfServiceTestUtils.CONTEXT_PATH + "/api/v1";
  private static final String ENROL = API + "/self/registration/client-user";
  private static final String PERSON = API + "/self/registration/shareholder";
  private static final String STAFF = API + "/selfservice/shareholders";
  private static final String NOTICE = "accionista-2026-12";
  private static final String PASSWORD = "Strong#Abc123";
  private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1};
  private static final byte[] PDF = {'%', 'P', 'D', 'F', '-', '1', '.', '4', '\n'};
  private static final Pattern LINK =
      Pattern.compile("https://portal\\.example\\.org/#accionista/(\\S+)");
  private static final AtomicLong SEQUENCE = new AtomicLong(System.nanoTime());

  private static final GenericContainer<?> mail =
      new GenericContainer<>("axllent/mailpit:v1.27")
          .withNetwork(fineract.getNetwork())
          .withNetworkAliases("mail")
          .withExposedPorts(8025)
          .waitingFor(Wait.forHttp("/readyz"));

  private static Map<String, String> smtpBefore;

  @BeforeAll
  static void useTheMailServer() {
    mail.start();
    smtpBefore =
        Map.of(
            "host", smtp("host"),
            "port", smtp("port"),
            "username", smtp("username"),
            "password", smtp("password"),
            "useTLS", smtp("useTLS"));
    setSmtp(
        Map.of("host", "mail", "port", "1025", "username", "", "password", "", "useTLS", "false"));
    setService("portalUrl", "https://portal.example.org/");
    setService("institutionName", "Banco de Prueba");
    setService("enabled", "true");
  }

  /** The other test classes use the same Fineract. */
  @AfterAll
  static void leaveItAsItWas() {
    setService("enabled", "false");
    setSmtp(smtpBefore);
    mail.stop();
  }

  @Test
  void aShareholderIsInvitedVerifiedCorrectedAndApproved() {
    final Company company =
        enrol(
            """
            "shareholders": [
              {"fullName": "Ana Prueba Uno", "percentage": 50.5, "phone": "5500001234", "email": "ana%1$s@example.org"},
              {"fullName": "Ben Prueba Dos", "percentage": 25, "phone": "5500005678", "email": "ben%1$s@example.org"}
            ]\
            """);
    final String ana = "ana" + company.id() + "@example.org";
    final JsonPath declared = json(staff().get(STAFF + "/clients/" + company.clientId()), 200);
    assertThat(declared.getBoolean("declared")).isTrue();
    assertThat(declared.getBoolean("noMajorShareholders")).isFalse();
    assertThat(declared.getList("shareholders.inviteStatus")).containsOnly("WAITING");
    assertThat(declared.getList("shareholders.percentage", Double.class))
        .containsExactly(50.5, 25.0);
    final String folio = declared.getString("shareholders[0].folio");
    final String clientBefore = client(company);

    // nobody is written to before the representative confirms, not even by staff
    json(staff().body("{}").post(STAFF + "/" + folio + "?command=resend"), 409);
    assertThat(messagesTo(ana)).isEmpty();
    final String confirmation = confirm(company);
    final String first = link(ana, 1);
    link("ben" + company.id() + "@example.org", 1);
    given(spec())
        .body(Map.of("externalAuthenticationToken", confirmation))
        .post(ENROL + "/confirm")
        .then()
        .statusCode(403);

    // staff correct the address: the first link is over
    final String corrected = "ana.nueva" + company.id() + "@example.org";
    json(
        staff().body(Map.of("email", corrected)).post(STAFF + "/" + folio + "?command=resend"),
        200);
    final String token = link(corrected, 1);
    json(open(first, "1234"), 410);

    final JsonPath opened = json(open(token, "1234"), 200);
    final String session = opened.getString("token");
    assertThat(opened.getString("application.folio")).isEqualTo(folio);
    json(person(session).body("{}").post(PERSON + "/current/submit"), 409);
    saveAllSections(session, true);
    json(submit(session), 409); // without documents
    json(upload(session, "ine_frente", PDF), 422);
    json(upload(session, "ine_frente", PNG), 200);
    json(upload(session, "ine_reverso", PNG), 200);
    json(upload(session, "pasaporte", PNG), 200); // not asked to a Mexican
    json(submit(session), 200);
    json(submit(session), 409);
    json(upload(session, "ine_frente", PNG), 409);

    // the files are of the client, and what was not asked for is gone
    assertThat(
            json(staff().get(API + "/clients/" + company.clientId() + "/documents"), 200)
                .getList("name", String.class))
        .containsExactlyInAnyOrder(
            "ACCIONISTA_" + folio + "_ine_frente", "ACCIONISTA_" + folio + "_ine_reverso");
    assertThat(
            querySingleValueInPostgres(
                "SELECT COUNT(*) FROM m_selfservice_shareholder_document d JOIN"
                    + " m_selfservice_shareholder s ON s.id = d.shareholder_id WHERE s.folio = "
                    + sqlLiteral(folio)
                    + " AND (d.content IS NOT NULL OR d.document_id IS NULL)"))
        .isEqualTo("0");

    final String reviewed =
        json(staff().get(STAFF + "/" + folio), 200).getString("submission.version");
    assertThat(reviewed).isNotBlank();

    // staff ask for a correction and the person sends it again
    json(staff().body("{}").post(STAFF + "/" + folio + "?command=return"), 422);
    json(
        staff()
            .body(Map.of("note", "La foto no se lee"))
            .post(STAFF + "/" + folio + "?command=return"),
        200);
    final JsonPath again = json(open(link(corrected, 2), "1234"), 200);
    assertThat(again.getString("application.correction")).isEqualTo("La foto no se lee");
    final String second = again.getString("token");
    json(upload(second, "ine_frente", PNG), 200);
    json(submit(second), 200);

    // who read the first one cannot decide on the second one
    assertThat(
            json(
                    staff()
                        .body(Map.of("submissionVersion", reviewed))
                        .post(STAFF + "/" + folio + "?command=approve"),
                    409)
                .getString("code"))
        .isEqualTo("changed");
    final String current =
        json(staff().get(STAFF + "/" + folio), 200).getString("submission.version");
    assertThat(current).isNotBlank().isNotEqualTo(reviewed);
    json(
        staff()
            .body(Map.of("note", "Coincide con la lista interna", "submissionVersion", current))
            .post(STAFF + "/" + folio + "?command=approve"),
        200);
    json(staff().body("{}").post(STAFF + "/" + folio + "?command=reject"), 409);
    final JsonPath detail = json(staff().get(STAFF + "/" + folio), 200);
    assertThat(detail.getString("status")).isEqualTo("APPROVED");
    assertThat(detail.getString("consents.noticeVersion")).isEqualTo(NOTICE);
    assertThat(detail.getDouble("submission.latitude")).isEqualTo(19.4);
    assertThat(detail.getList("history.command")).containsExactly("resend", "return", "approve");
    assertThat(detail.getString("history[0].previousEmail")).isEqualTo(ana);

    // the person is not told the result, and the client is as it was
    final Response seen = person(second).get(PERSON + "/current");
    json(seen, 200);
    assertThat(seen.asString()).contains("en_revision").doesNotContain("APPROVED", "interna");
    assertThat(client(company)).isEqualTo(clientBefore);
  }

  @Test
  void aForeignerSendsAPassportAndAProofOfAddress() {
    final Company company = enrol(oneShareholder());
    confirm(company);
    final String session = json(open(link(mailbox(company), 1), "1234"), 200).getString("token");
    saveAllSections(session, false);
    json(upload(session, "pasaporte", PNG), 200);
    json(submit(session), 409);
    json(upload(session, "comprobante_domicilio", PDF), 200);
    json(submit(session), 200);
  }

  @Test
  void theLinkNeedsTheConsentsAndIsBlockedAfterFiveWrongTries() {
    final Company company = enrol(oneShareholder());
    confirm(company);
    final String token = link(mailbox(company), 1);

    for (final String consents :
        List.of(
            "\"privacy\": true, \"financial\": true",
            "\"privacy\": true, \"financial\": true, \"noticeVersion\": null",
            "\"privacy\": true, \"financial\": true, \"noticeVersion\": \"otra\"",
            "\"privacy\": true, \"noticeVersion\": \"" + NOTICE + "\"")) {
      json(
          given(spec())
              .body("{\"token\": \"" + token + "\", \"phoneDigits\": \"1234\", " + consents + "}")
              .post(PERSON + "/open"),
          422);
    }
    for (int i = 0; i < 4; i++) {
      assertThat(json(open(token, "0000"), 403).getString("code")).isEqualTo("bad_phone");
    }
    assertThat(json(open(token, "0000"), 410).getString("code")).isEqualTo("link_blocked");
    assertThat(json(open(token, "1234"), 410).getString("code")).isEqualTo("link_blocked");
    json(open("x".repeat(token.length()), "1234"), 410);
    json(person("x".repeat(token.length())).get(PERSON + "/current"), 401);
  }

  @Test
  void theEnrolmentSaysWhoOwnsTheCompanyOrNothing() {
    final Company none = enrol("\"noMajorShareholders\": true");
    final JsonPath noOwners = json(staff().get(STAFF + "/clients/" + none.clientId()), 200);
    assertThat(noOwners.getBoolean("noMajorShareholders")).isTrue();
    assertThat(noOwners.getList("shareholders")).isEmpty();

    // an app that does not ask it yet
    final Company legacy = enrol("\"active\": true");
    assertThat(
            json(staff().get(STAFF + "/clients/" + legacy.clientId()), 200).getBoolean("declared"))
        .isFalse();

    final String row =
        "{\"fullName\": \"Ana Prueba\", \"percentage\": %s, \"phone\": \"5500001234\", \"email\":"
            + " \"%s\"}";
    for (final String wrong :
        List.of(
            "\"shareholders\": [" + row.formatted("24.99", "a@example.org") + "]",
            "\"shareholders\": []",
            "\"shareholders\": ["
                + row.formatted("60", "a@example.org")
                + ","
                + row.formatted("50", "b@example.org")
                + "]",
            "\"noMajorShareholders\": true, \"shareholders\": ["
                + row.formatted("50", "a@example.org")
                + "]")) {
      final String id = nextId();
      final Response refused = given(spec()).body(payload(id, wrong)).post(ENROL);
      json(refused, 400);
      assertThat(refused.asString()).contains("validation.msg.selfservice.shareholder.");
      assertThat(
              querySingleValueInPostgres(
                  "SELECT COUNT(*) FROM m_client WHERE mobile_no = " + sqlLiteral("555" + id)))
          .isEqualTo("0");
    }
  }

  @Test
  void eachPermissionAndOfficeIsChecked() {
    final Company company = enrol(oneShareholder());
    confirm(company);
    link(mailbox(company), 1);
    final String clientPath = STAFF + "/clients/" + company.clientId();
    final String folio = json(staff().get(clientPath), 200).getString("shareholders[0].folio");
    final String one = STAFF + "/" + folio;

    json(as(newStaff(1, "READ_CLIENT")).get(one), 403);
    final String reader = newStaff(1, "READ_SELFSERVICE_SHAREHOLDER");
    json(as(reader).get(one), 200);
    json(as(reader).body("{}").post(one + "?command=resend"), 403);
    final String updater = newStaff(1, "UPDATE_SELFSERVICE_SHAREHOLDER");
    json(as(updater).get(one), 403);
    json(as(updater).body("{}").post(one + "?command=approve"), 403);
    final Response resent = as(updater).body("{}").post(one + "?command=resend");
    json(resent, 200);
    assertThat(resent.asString()).contains(folio).doesNotContain("PRUEBA", "5500001234", "@");
    final String reviewer = newStaff(1, "REVIEW_SELFSERVICE_SHAREHOLDER");
    json(as(reviewer).body("{}").post(one + "?command=approve"), 409); // allowed, not sent yet

    // the company is of the head office: a branch does not know it exists
    final int branch =
        json(
                staff()
                    .body(
                        Map.of(
                            "name", "Sucursal " + company.id(),
                            "parentId", 1,
                            "openingDate", "01 January 2020",
                            "dateFormat", "dd MMMM yyyy",
                            "locale", "en"))
                    .post(API + "/offices"),
                200)
            .getInt("officeId");
    final String outsider =
        newStaff(
            branch,
            "READ_SELFSERVICE_SHAREHOLDER",
            "UPDATE_SELFSERVICE_SHAREHOLDER",
            "REVIEW_SELFSERVICE_SHAREHOLDER");
    json(as(outsider).get(one), 404);
    json(as(outsider).get(clientPath), 404);
    json(as(outsider).body("{}").post(one + "?command=resend"), 404);
    assertThat(as(outsider).get(STAFF + "?status=DECLARED").asString()).doesNotContain(folio);
    assertThat(as(reader).get(STAFF + "?status=DECLARED").asString()).contains(folio);

    // the user of the company is not staff
    given(
            SelfServiceTestUtils.requestSpecWithAuth(
                getFineractPort(), "company_" + company.id(), PASSWORD))
        .get(one)
        .then()
        .statusCode(org.hamcrest.Matchers.oneOf(401, 403));
  }

  @Test
  void anInvitationThatFailsIsKeptAndSwitchedOffNothingWorks() {
    setSmtp(Map.of("port", "1"));
    final Company company;
    try {
      company = enrol(oneShareholder());
      confirm(company);
      await(
          "the failed attempt",
          () -> "1|PENDING".equals(invitation(company, "invite_attempts || '|' || invite_status")));
      assertThat(invitation(company, "invite_error")).isNotBlank();
    } finally {
      setSmtp(Map.of("port", "1025"));
    }
    final String folio = invitation(company, "folio");
    json(staff().body("{}").post(STAFF + "/" + folio + "?command=resend"), 200);
    final String token = link(mailbox(company), 1);

    setService("enabled", "false");
    try {
      json(given(spec()).get(PERSON + "/config"), 503);
      json(open(token, "1234"), 503);
    } finally {
      setService("enabled", "true");
    }
    assertThat(json(given(spec()).get(PERSON + "/config"), 200).getString("noticeVersion"))
        .isEqualTo(NOTICE);
    json(open(token, "1234"), 200);
  }

  /** A company that enrolled; {@code id} makes its data unique. */
  private record Company(String id, long clientId) {}

  private static Company enrol(final String ownership) {
    final String id = nextId();
    json(given(spec()).body(payload(id, ownership.replace("%1$s", id))).post(ENROL), 200);
    return new Company(
        id,
        Long.parseLong(
            querySingleValueInPostgres(
                "SELECT id FROM m_client WHERE mobile_no = " + sqlLiteral("555" + id))));
  }

  private static String payload(final String id, final String ownership) {
    return """
    {"username": "company_%1$s", "password": "%2$s", "legalFormId": 2,
     "fullname": "EMPRESA DE PRUEBA %1$s", "mobileNumber": "555%1$s",
     "email": "company%1$s@example.org", "authenticationMode": "email", %3$s}\
    """
        .formatted(id, PASSWORD, ownership);
  }

  private static String oneShareholder() {
    return """
    "shareholders": [{"fullName": "Ana Prueba Uno", "percentage": 30, "phone": "5500001234", "email": "ana%1$s@example.org"}]\
    """;
  }

  private static String mailbox(final Company company) {
    return "ana" + company.id() + "@example.org";
  }

  private static String confirm(final Company company) {
    final String token =
        querySingleValueInPostgres(
            "SELECT external_authorization_token FROM request_audit_table WHERE request_type ="
                + " 'ENROLLMENT' AND username = "
                + sqlLiteral("company_" + company.id()));
    json(
        given(spec()).body(Map.of("externalAuthenticationToken", token)).post(ENROL + "/confirm"),
        200);
    return token;
  }

  private static Response open(final String token, final String digits) {
    return given(spec())
        .body(
            Map.of(
                "token", token,
                "phoneDigits", digits,
                "privacy", true,
                "financial", true,
                "noticeVersion", NOTICE))
        .post(PERSON + "/open");
  }

  private static void saveAllSections(final String session, final boolean mexican) {
    final String person =
        """
        {"nacionalidad": "%s", "pais": "Portugal", "nombre": "Ana", "primerApellido": "Prueba",
         "segundoApellido": "Uno", "fechaNacimiento": "1990-05-14", "genero": "M",
         "entidadNacimiento": "%s", "curp": "%s"}\
        """;
    json(
        person(session)
            .body(
                mexican
                    ? person.formatted("MX", "GT", fakeCurp())
                    : person.formatted("OTRA", "NE", ""))
            .put(PERSON + "/current/sections/persona"),
        200);
    json(
        person(session)
            .body(
                """
                {"codigoPostal": "36000", "estado": "GT", "municipio": "Guanajuato", "colonia":
                 "Centro", "calle": "Prueba", "numeroExterior": "1", "coincideIne": true}\
                """)
            .put(PERSON + "/current/sections/domicilio"),
        200);
    json(
        person(session)
            .body(
                """
                {"ocupacion": "empresario", "detalleOcupacion": "Comercio", "origenRecursos":
                 "negocio", "cuentaPropia": true, "pep": false}\
                """)
            .put(PERSON + "/current/sections/perfil"),
        200);
  }

  private static Response upload(final String session, final String kind, final byte[] content) {
    return person(session)
        .contentType(ContentType.BINARY)
        .body(content)
        .put(PERSON + "/current/documents/" + kind);
  }

  private static Response submit(final String session) {
    return person(session)
        .body(
            """
            {"truthful": true, "locationConsent": true,
             "geolocation": {"lat": 19.4, "lon": -99.1, "accuracy": 20}}\
            """)
        .post(PERSON + "/current/submit");
  }

  private static RequestSpecification spec() {
    return SelfServiceTestUtils.requestSpec(getFineractPort());
  }

  private static RequestSpecification person(final String session) {
    return given(spec()).header("X-Shareholder-Session", session);
  }

  private static RequestSpecification staff() {
    return given(SelfServiceTestUtils.requestSpecWithAuth(getFineractPort(), "mifos", "password"));
  }

  private static RequestSpecification as(final String username) {
    return given(SelfServiceTestUtils.requestSpecWithAuth(getFineractPort(), username, PASSWORD));
  }

  /** A staff user of the office with a role of only these permissions. */
  private static String newStaff(final int officeId, final String... permissions) {
    final String name = "staff_" + nextId();
    final int role =
        json(staff().body(Map.of("name", name, "description", name)).post(API + "/roles"), 200)
            .getInt("resourceId");
    final Map<String, Boolean> granted = new java.util.HashMap<>();
    for (final String permission : permissions) {
      granted.put(permission, true);
    }
    json(
        staff().body(Map.of("permissions", granted)).put(API + "/roles/" + role + "/permissions"),
        200);
    json(
        staff()
            .body(
                Map.of(
                    "username",
                    name,
                    "firstname",
                    "Staff",
                    "lastname",
                    "Prueba",
                    "email",
                    name + "@example.org",
                    "officeId",
                    officeId,
                    "roles",
                    List.of(role),
                    "sendPasswordToEmail",
                    false,
                    "password",
                    PASSWORD,
                    "repeatPassword",
                    PASSWORD))
            .post(API + "/users"),
        200);
    return name;
  }

  private static String client(final Company company) {
    return staff().get(API + "/clients/" + company.clientId()).asString();
  }

  private static JsonPath json(final Response response, final int status) {
    assertThat(response.statusCode()).as(response.asString()).isEqualTo(status);
    return response.jsonPath();
  }

  /** The link of the newest e-mail, once this address got so many. */
  private static String link(final String address, final int count) {
    await("message " + count + " to " + address, () -> messagesTo(address).size() == count);
    final String text =
        given()
            .baseUri("http://" + mail.getHost())
            .port(mail.getMappedPort(8025))
            .get("/api/v1/message/" + messagesTo(address).get(0))
            .jsonPath()
            .getString("Text");
    final Matcher matcher = LINK.matcher(text);
    assertThat(matcher.find()).as(text).isTrue();
    return matcher.group(1);
  }

  /** Newest first. */
  private static List<String> messagesTo(final String address) {
    return given()
        .baseUri("http://" + mail.getHost())
        .port(mail.getMappedPort(8025))
        .queryParam("query", "to:\"" + address + "\"")
        .get("/api/v1/search")
        .jsonPath()
        .getList("messages.ID", String.class);
  }

  private static void await(final String what, final java.util.function.BooleanSupplier condition) {
    final long end = System.nanoTime() + Duration.ofSeconds(30).toNanos();
    while (!condition.getAsBoolean()) {
      if (System.nanoTime() > end) {
        fail("Timed out waiting for " + what);
      }
      try {
        Thread.sleep(250);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        fail("Interrupted waiting for " + what);
      }
    }
  }

  private static String invitation(final Company company, final String column) {
    return querySingleValueInPostgres(
        "SELECT "
            + column
            + " FROM m_selfservice_shareholder WHERE client_id = "
            + company.clientId());
  }

  private static String smtp(final String name) {
    return querySingleValueInPostgres(
        "SELECT p.value FROM c_external_service_properties p JOIN c_external_service s ON s.id ="
            + " p.external_service_id WHERE s.name = 'SMTP_Email_Account' AND p.name = "
            + sqlLiteral(name));
  }

  private static void setSmtp(final Map<String, String> values) {
    values.forEach((name, value) -> setProperty("SMTP_Email_Account", name, value));
  }

  private static void setService(final String name, final String value) {
    setProperty("SELF_SERVICE_SHAREHOLDERS", name, value);
  }

  private static void setProperty(final String service, final String name, final String value) {
    executeSqlInPostgres(
        "UPDATE c_external_service_properties SET value = %s WHERE name = %s AND"
            + " external_service_id = (SELECT id FROM c_external_service WHERE name = %s);",
        value, name, service);
  }

  private static String nextId() {
    return String.format("%07d", Math.floorMod(SEQUENCE.incrementAndGet(), 10_000_000));
  }

  /** Built here: no identity number is written in the sources. */
  private static String fakeCurp() {
    final String first = "PUUA900514MGTRNC0";
    final String alphabet = "0123456789ABCDEFGHIJKLMNÑOPQRSTUVWXYZ";
    int sum = 0;
    for (int i = 0; i < first.length(); i++) {
      sum += alphabet.indexOf(first.charAt(i)) * (18 - i);
    }
    return first + (10 - sum % 10) % 10;
  }
}
