/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.support.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CrmWebhookClientTest {

  private final CrmWebhookClient client = new CrmWebhookClient();
  private HttpServer server;
  private int status = 200;
  private Headers headers;
  private String body;

  @BeforeEach
  void setUp() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext(
        "/",
        exchange -> {
          headers = exchange.getRequestHeaders();
          body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(status, -1);
          exchange.close();
        });
    server.start();
  }

  @AfterEach
  void tearDown() {
    server.stop(0);
  }

  private SupportSettings.Crm crm(final String header, final String key, final String secret) {
    final URI url = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/hook");
    return new SupportSettings.Crm(url, header, key, secret, true);
  }

  @Test
  void sendsTheEventSignedAndWithItsId() throws Exception {
    client.send(crm("Authorization", "fake-key", "fake-secret"), "UNE-1", "{\"a\":\"ñ\"}");
    assertEquals("{\"a\":\"ñ\"}", body);
    assertEquals("Bearer fake-key", headers.getFirst("Authorization"));
    assertEquals("UNE-1", headers.getFirst(CrmWebhookClient.ID_HEADER));
    assertEquals(
        CrmEvent.signature(
            "fake-secret", headers.getFirst(CrmWebhookClient.TIMESTAMP_HEADER), body),
        headers.getFirst(CrmWebhookClient.SIGNATURE_HEADER));
  }

  @Test
  void anotherHeaderCarriesTheKeyAsIs() throws Exception {
    client.send(crm("X-Api-Key", "fake-key", ""), "UNE-1", "{}");
    assertEquals("fake-key", headers.getFirst("X-Api-Key"));
    assertNull(headers.getFirst("Authorization"));
    assertNull(headers.getFirst(CrmWebhookClient.SIGNATURE_HEADER));
  }

  @Test
  void anErrorOrARedirectOfTheCrmIsAFailure() {
    for (final int answer : new int[] {302, 401, 500}) {
      status = answer;
      final IOException e =
          assertThrows(
              IOException.class,
              () -> client.send(crm("Authorization", "fake-key", ""), "UNE-1", "{}"));
      assertEquals("The webhook answered HTTP " + answer, e.getMessage());
    }
  }

  @Test
  void aKeyThatCannotBeAHeaderIsNotRepeatedInTheError() {
    final IOException e =
        assertThrows(
            IOException.class,
            () -> client.send(crm("Authorization", "fake\nkey", ""), "UNE-1", "{}"));
    assertFalse(e.getMessage().contains("fake"));
  }
}
