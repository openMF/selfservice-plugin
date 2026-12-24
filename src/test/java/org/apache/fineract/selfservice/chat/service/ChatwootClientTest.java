/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.chat.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.fineract.selfservice.support.domain.SupportRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ChatwootClientTest {

  private static final SupportRequest.Contact ANA =
      new SupportRequest.Contact("Ana", "Prueba", "ana@example.org", "5500000000", "9");

  private final ChatwootClient client = new ChatwootClient();
  private final List<String> calls = new ArrayList<>();
  private HttpServer server;
  private int status = 200;
  private String contactAnswer = "{\"source_id\":\"abc-123\",\"id\":7}";
  private String gatewayKey;

  @BeforeEach
  void setUp() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext(
        "/",
        exchange -> {
          final String path = exchange.getRequestURI().getPath();
          calls.add(
              path
                  + " "
                  + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
          gatewayKey = exchange.getRequestHeaders().getFirst("X-Gravitee-Api-Key");
          final byte[] answer =
              (path.endsWith("/conversations")
                      ? "{\"id\":42,\"status\":\"pending\"}"
                      : contactAnswer)
                  .getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(status, answer.length);
          exchange.getResponseBody().write(answer);
          exchange.close();
        });
    server.start();
  }

  @AfterEach
  void tearDown() {
    server.stop(0);
  }

  private ChatwootClient.Opened open() throws Exception {
    final ChatSettings settings =
        ChatSettings.fromProperties(
            Map.of(
                "enabled", "true",
                "apiUrl", "http://127.0.0.1:" + server.getAddress().getPort() + "/chat",
                "inboxIdentifier", "fakeInbox123",
                "hmacToken", "fake",
                "apiKey", "fake-key"));
    return client.open(settings, "selfservice-default-5", ANA, "CHAT-20261224-7K3M9Q");
  }

  @Test
  void createsTheContactAndItsConversation() throws Exception {
    final ChatwootClient.Opened opened = open();
    assertEquals("abc-123", opened.sourceId());
    assertEquals(42, opened.conversationId());
    assertEquals("fake-key", gatewayKey);
    assertTrue(calls.get(0).startsWith("/chat/public/api/v1/inboxes/fakeInbox123/contacts {"));
    assertTrue(calls.get(0).contains("\"identifier\":\"selfservice-default-5\""));
    // echo -n 'selfservice-default-5' | openssl dgst -sha256 -hmac 'fake'
    assertTrue(
        calls.get(0).contains("8e8c0cb50ce25c49be5822079fc1ffadd4da8f8b1ed12f2683c4254f7f0d52ac"));
    assertTrue(calls.get(1).contains("/contacts/abc-123/conversations "));
    assertTrue(calls.get(1).contains("CHAT-20261224-7K3M9Q"));
  }

  @Test
  void theHashNeedsTheKey() {
    assertFalse(ChatwootClient.hash("a", "x").equals(ChatwootClient.hash("b", "x")));
  }

  @Test
  void anythingUnexpectedIsAFailure() {
    status = 401;
    assertEquals(
        "Creating the contact: HTTP 401",
        assertThrows(IOException.class, () -> open()).getMessage());
    status = 200;
    for (final String answer : new String[] {"<html></html>", "[]", "{}"}) {
      contactAnswer = answer;
      assertThrows(IOException.class, () -> open());
    }
  }

  @Test
  void theAddressCannotLeaveTheInbox() {
    assertEquals(
        "https://g.example.org/public/api/v1/inboxes/in/contacts/a%2F..%2Fb/conversations/42",
        ChatwootClient.conversationUrl("https://g.example.org", "in", "a/../b", 42));
  }
}
