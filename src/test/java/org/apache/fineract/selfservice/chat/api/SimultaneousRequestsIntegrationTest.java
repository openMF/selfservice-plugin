/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.chat.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;
import org.apache.fineract.selfservice.registration.SelfServiceApiConstants;
import org.apache.fineract.selfservice.testing.support.SelfServiceIntegrationTestBase;
import org.apache.fineract.selfservice.testing.support.SelfServiceTestUtils;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.Container;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

/** Chats and contact requests of one user that arrive at the same moment. */
class SimultaneousRequestsIntegrationTest extends SelfServiceIntegrationTestBase {

  private static final String CP = SelfServiceTestUtils.CONTEXT_PATH + "/api/v1";
  private static final String CHATS = CP + "/self/chat/conversations";
  private static final String CONTACT_REQUESTS = CP + "/self/support/requests";
  private static final String CHAT = "SELF_SERVICE_CHAT";
  private static final String SUPPORT = "SELF_SERVICE_SUPPORT";
  private static final String OPEN_CONTACT = "/public/api/v1/inboxes/inbox-123/contacts";
  private static final String OPEN_CONVERSATION = OPEN_CONTACT + "/[^/]+/conversations";
  private static final int AT_ONCE = 8;

  /**
   * Plain http is only accepted on the machine of Fineract, so the simulated Chatwoot shares its
   * network.
   */
  private static final GenericContainer<?> chatwoot =
      new GenericContainer<>("wiremock/wiremock:3.9.1")
          .withNetworkMode("container:" + fineract.getContainerId())
          .withCommand("--port", "9099", "--global-response-templating")
          .waitingFor(Wait.forLogMessage(".*port:\\s+9099.*\\n", 1));

  private static Integer roleId;

  private record Session(Integer userId, String authHeader) {}

  @BeforeAll
  static void start() {
    chatwoot.start();
    roleId =
        given(admin())
            .get(CP + "/roles")
            .then()
            .statusCode(200)
            .extract()
            .path(
                "find { it.name == '" + SelfServiceApiConstants.SELF_SERVICE_USER_ROLE + "' }.id");
    setProperty(CHAT, "apiUrl", "http://localhost:9099");
    setProperty(CHAT, "inboxIdentifier", "inbox-123");
    setProperty(CHAT, "enabled", "true");
    setProperty(SUPPORT, "enabled", "true");
  }

  /** The integration tests share one tenant, so the settings are left as they were. */
  @AfterAll
  static void restoreSharedSettings() {
    setProperty(CHAT, "enabled", "false");
    setProperty(CHAT, "apiUrl", "https://apis.mifos.community/1.0/chat");
    setProperty(CHAT, "inboxIdentifier", "");
    setProperty(CHAT, "maxPerHour", "10");
    setProperty(SUPPORT, "enabled", "false");
    setProperty(SUPPORT, "maxPerHour", "5");
    chatwoot.stop();
  }

  @BeforeEach
  void chatwootAnswersSlowly() {
    setProperty(CHAT, "maxPerHour", "10");
    chatwootAdmin("/reset", "");
    stub(OPEN_CONTACT, 200, "{\\\"source_id\\\":\\\"{{randomValue type='UUID'}}\\\"}");
    stub(OPEN_CONVERSATION, 200, "{\\\"id\\\":{{randomInt lower=1 upper=1000000000}} }");
  }

  @Test
  @DisplayName("the same chat request sent several times at once opens one conversation")
  void sameChatRequest_opensOneConversation() {
    Session user = newUser();
    String requestId = UUID.randomUUID().toString();

    List<Response> responses = atOnce(() -> startChat(user, requestId));

    assertEquals(List.of(201), statuses(responses));
    assertEquals(1, responses.stream().map(Response::asString).distinct().count());
    assertEquals(1, conversationsOpened());
    assertEquals("1", stored(user, "CHAT"));
  }

  @Test
  @DisplayName("the hourly limit of chats also holds for requests that arrive at once")
  void chatLimit_holdsForSimultaneousRequests() {
    setProperty(CHAT, "maxPerHour", "3");
    Session user = newUser();

    List<Response> responses = atOnce(() -> startChat(user, UUID.randomUUID().toString()));

    assertEquals(3, responses.stream().filter(r -> r.statusCode() == 201).count());
    assertEquals(List.of(201, 429), statuses(responses));
    assertEquals(3, conversationsOpened());
    assertEquals("3", stored(user, "CHAT"));
  }

  @Test
  @DisplayName("a chat that could not be opened does not count and can be started again")
  void failedChat_isNotStored() {
    setProperty(CHAT, "maxPerHour", "1");
    chatwootAdmin("/reset", "");
    stub(OPEN_CONTACT, 500, "{}");
    Session user = newUser();
    String requestId = UUID.randomUUID().toString();

    assertEquals(List.of(503), statuses(atOnce(() -> startChat(user, requestId))));
    assertEquals("0", stored(user, "CHAT"));

    chatwootAnswersSlowlyWithLimitOfOne();
    assertEquals(201, startChat(user, requestId).statusCode());
  }

  @Test
  @DisplayName("a chat left half open by a node that stopped is replaced")
  void abandonedChat_isReplaced() {
    Session user = newUser();
    String requestId = UUID.randomUUID().toString();
    assertEquals(201, startChat(user, requestId).statusCode());
    executeSqlInPostgres(
        "DELETE FROM m_selfservice_chat_conversation WHERE support_request_id IN (SELECT id FROM"
            + " m_selfservice_support_request WHERE appuser_id = %s); UPDATE"
            + " m_selfservice_support_request SET folio = 'CHAT-20261224-AAAAAA', created_at_utc ="
            + " created_at_utc - INTERVAL '2 minutes' WHERE appuser_id = %s;",
        user.userId(), user.userId());

    Response again = startChat(user, requestId);

    assertEquals(201, again.statusCode(), again.asString());
    assertNotEquals("CHAT-20261224-AAAAAA", again.path("folio"));
    assertEquals("1", stored(user, "CHAT"));
  }

  @Test
  @DisplayName("the hourly limit of contact requests also holds for requests that arrive at once")
  void contactRequestLimit_holdsForSimultaneousRequests() throws Exception {
    setProperty(SUPPORT, "maxPerHour", "3");
    Session user = newUser();

    List<Response> responses;
    try (var thread = Executors.newSingleThreadExecutor()) {
      // For a moment the requests can be counted but not stored, so all of them really overlap.
      Future<?> pause =
          thread.submit(
              () ->
                  executeSqlInPostgres(
                      "LOCK TABLE m_selfservice_support_request IN SHARE ROW EXCLUSIVE MODE;"
                          + " SELECT pg_sleep(4);"));
      Thread.sleep(1000);
      responses = atOnce(() -> sendContactRequest(user));
      pause.get();
    }

    assertEquals(3, responses.stream().filter(r -> r.statusCode() == 201).count());
    assertEquals(List.of(201, 429), statuses(responses));
    assertEquals("3", stored(user, "UNE"));
  }

  // helpers: requests ----------------------------------------------------------------------------

  private static Response startChat(Session user, String requestId) {
    return given(session(user))
        .body(Map.of("requestId", requestId, "channel", "MOBILE", "locale", "es"))
        .post(CHATS);
  }

  private static Response sendContactRequest(Session user) {
    return given(session(user))
        .body(
            Map.of(
                "requestId", UUID.randomUUID().toString(),
                "topic", "UNE",
                "subject", "Unknown charge",
                "message", "I do not recognise a charge",
                "locale", "en"))
        .post(CONTACT_REQUESTS);
  }

  /** Sends the request from several threads that start together. */
  private static List<Response> atOnce(Supplier<Response> request) {
    CountDownLatch go = new CountDownLatch(1);
    try (var threads = Executors.newFixedThreadPool(AT_ONCE)) {
      List<Future<Response>> sent = new ArrayList<>();
      for (int i = 0; i < AT_ONCE; i++) {
        sent.add(
            threads.submit(
                () -> {
                  go.await();
                  return request.get();
                }));
      }
      go.countDown();
      List<Response> responses = new ArrayList<>();
      for (Future<Response> response : sent) {
        responses.add(response.get());
      }
      return responses;
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static List<Integer> statuses(List<Response> responses) {
    return responses.stream().map(Response::statusCode).distinct().sorted().toList();
  }

  private static String stored(Session user, String topic) {
    return querySingleValueInPostgres(
        "SELECT COUNT(*) FROM m_selfservice_support_request WHERE topic = '"
            + topic
            + "' AND appuser_id = "
            + user.userId());
  }

  // helpers: the simulated Chatwoot --------------------------------------------------------------

  private void chatwootAnswersSlowlyWithLimitOfOne() {
    chatwootAnswersSlowly();
    setProperty(CHAT, "maxPerHour", "1");
  }

  private static void stub(String path, int status, String body) {
    chatwootAdmin(
        "/mappings",
        """
        {"request": {"method": "POST", "urlPathPattern": "%s"},
         "response": {"status": %d, "fixedDelayMilliseconds": 500, "body": "%s"}}
        """
            .formatted(path, status, body));
  }

  private static int conversationsOpened() {
    String answer =
        chatwootAdmin(
            "/requests/count",
            "{\"method\": \"POST\", \"urlPathPattern\": \"" + OPEN_CONVERSATION + "\"}");
    return JsonPath.from(answer).getInt("count");
  }

  /** It has no port of its own, so it is called from inside its container. */
  private static String chatwootAdmin(String path, String body) {
    try {
      Container.ExecResult result =
          chatwoot.execInContainer(
              "curl", "-sSf", "-X", "POST", "-d", body, "http://localhost:9099/__admin" + path);
      assertEquals(0, result.getExitCode(), result.getStderr());
      return result.getStdout();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  // helpers: settings and seeding ----------------------------------------------------------------

  private static void setProperty(String service, String name, String value) {
    executeSqlInPostgres(
        "UPDATE c_external_service_properties SET value = %s WHERE name = %s AND"
            + " external_service_id = (SELECT id FROM c_external_service WHERE name = %s);",
        value, name, service);
  }

  private static RequestSpecification admin() {
    return SelfServiceTestUtils.requestSpecWithAuth(getFineractPort(), "mifos", "password");
  }

  private static RequestSpecification session(Session user) {
    return SelfServiceTestUtils.requestSpec(getFineractPort())
        .header("Authorization", user.authHeader());
  }

  private static Session newUser() {
    String suffix = UUID.randomUUID().toString().substring(0, 8);
    Integer clientId =
        given(admin())
            .body(
                Map.of(
                    "officeId",
                    1,
                    "legalFormId",
                    1,
                    "firstname",
                    "chat",
                    "lastname",
                    suffix,
                    "externalId",
                    "chat-" + suffix,
                    "dateFormat",
                    "dd MMMM yyyy",
                    "locale",
                    "en_GB",
                    "active",
                    true,
                    "activationDate",
                    LocalDate.now(ZoneId.of("UTC"))
                        .format(DateTimeFormatter.ofPattern("dd MMMM yyyy"))))
            .post(CP + "/clients")
            .then()
            .statusCode(200)
            .extract()
            .path("clientId");
    String username = insertSelfServiceUser(clientId, 1);
    Response response = SelfServiceTestUtils.authenticate(getFineractPort(), username, "password");
    assertEquals(200, response.statusCode(), response.asString());
    return new Session(
        response.path("userId"), "Basic " + response.path("base64EncodedAuthenticationKey"));
  }

  private static String insertSelfServiceUser(Integer clientId, Integer officeId) {
    String username = "sschat_" + UUID.randomUUID().toString().substring(0, 8);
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
    VALUES (
        %s, %s, (SELECT password FROM m_appuser WHERE username = 'mifos' LIMIT 1), %s,
        'SS', 'CHAT', false, true, true, true, true, false
    )
    RETURNING id
), appuser_role AS (
    INSERT INTO m_appuser_role(appuser_id, role_id)
    SELECT id, %s FROM new_appuser
), new_self_user AS (
    INSERT INTO m_appselfservice_user(
        id, office_id, username, password, email, firstname, lastname, is_deleted,
        nonexpired, nonlocked, nonexpired_credentials, enabled, firsttime_login_remaining,
        password_never_expires, is_self_service_user, password_reset_required
    )
    SELECT id, %s, %s, (SELECT password FROM m_appuser WHERE username = 'mifos' LIMIT 1), %s,
        'SS', 'CHAT', false, true, true, true, true, false, true, true, false
    FROM new_appuser
    RETURNING id
), self_user_role AS (
    INSERT INTO m_appselfservice_user_role(appuser_id, role_id)
    SELECT id, %s FROM new_self_user
)
INSERT INTO m_selfservice_user_client_mapping(appuser_id, client_id)
SELECT id, %s FROM new_self_user;

SELECT setval(
    pg_get_serial_sequence('m_appselfservice_user', 'id'),
    (SELECT MAX(id) FROM m_appselfservice_user)
);
""",
        officeId,
        username,
        username + "@fineract.org",
        roleId,
        officeId,
        username,
        username + "@fineract.org",
        roleId,
        clientId);
    return username;
  }
}
