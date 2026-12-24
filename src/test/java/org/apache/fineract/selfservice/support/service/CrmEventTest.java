/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.support.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.fineract.selfservice.support.SupportRequests;
import org.apache.fineract.selfservice.support.domain.SupportRequest;
import org.apache.fineract.selfservice.support.domain.SupportTopic;
import org.junit.jupiter.api.Test;

class CrmEventTest {

  private static final SupportRequest REQUEST =
      SupportRequests.sample("ana@example.org", "es", "Cargo", "No lo reconozco");

  @Test
  void identifiesThePersonByEmailAndTheRequestByFolio() {
    final JsonObject event =
        JsonParser.parseString(CrmEvent.toJson(REQUEST, "default", true)).getAsJsonObject();
    assertEquals("support.request.created", event.get("event").getAsString());
    assertEquals("UNE-20261224-7K3M9Q", event.get("folio").getAsString());
    assertEquals("2026-12-24T06:39:00Z", event.get("occurredAt").getAsString());
    assertEquals("UNE", event.get("topic").getAsString());
    assertEquals("No lo reconozco", event.get("message").getAsString());
    assertEquals("ana@example.org", event.getAsJsonObject("person").get("email").getAsString());
  }

  @Test
  void aChatHasItsOwnEventAndNoMessage() {
    final SupportRequest chat =
        new SupportRequest(
            2L,
            "CHAT-20261224-7K3M9Q",
            "id-000001",
            5L,
            9L,
            SupportTopic.CHAT,
            "MOBILE",
            "es",
            "Chat",
            "",
            REQUEST.contact(),
            REQUEST.createdAt(),
            REQUEST.createdAtUtc());
    final JsonObject event =
        JsonParser.parseString(CrmEvent.toJson(chat, "default", true, 42L)).getAsJsonObject();
    assertEquals("chat.conversation.started", event.get("event").getAsString());
    assertEquals(42, event.get("conversationId").getAsInt());
    assertTrue(event.get("message").isJsonNull());
  }

  @Test
  void theMessageCanStayOut() {
    final JsonObject event =
        JsonParser.parseString(CrmEvent.toJson(REQUEST, "default", false)).getAsJsonObject();
    assertTrue(event.get("message").isJsonNull());
  }

  @Test
  void theSignatureCoversTheTimeAndTheBody() {
    // echo -n '1.{}' | openssl dgst -sha256 -hmac 'fake'
    assertEquals(
        "sha256=509f3a0eac6c096ae10e53c2bf5be3faf9eafc5d51b10d534a7401fdc95253d1",
        CrmEvent.signature("fake", "1", "{}"));
    assertNotEquals(CrmEvent.signature("fake", "1", "{}"), CrmEvent.signature("fake", "2", "{}"));
  }
}
