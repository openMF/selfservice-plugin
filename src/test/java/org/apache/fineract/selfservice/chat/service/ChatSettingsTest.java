/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.chat.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ChatSettingsTest {

  private static ChatSettings with(final String key, final String value) {
    final Map<String, String> properties = new HashMap<>();
    properties.put("enabled", "true");
    properties.put("apiUrl", "https://gateway.example.org/1.0/chat/");
    properties.put("inboxIdentifier", "fakeInbox123");
    properties.put(key, value);
    return ChatSettings.fromProperties(properties);
  }

  @Test
  void isOnOnlyWithEverythingItNeeds() {
    assertTrue(with("enabled", "true").enabled());
    assertFalse(ChatSettings.fromProperties(Map.of()).enabled());
    assertFalse(with("enabled", "").enabled());
    assertFalse(with("inboxIdentifier", "").enabled());
    assertFalse(with("inboxIdentifier", "../accounts").enabled());
    assertFalse(with("apiUrl", "http://gateway.example.org").enabled());
    assertFalse(with("apiUrl", "https://gateway.example.org/chat#fragment").enabled());
    assertFalse(with("apiUrl", "https://user:secret@gateway.example.org/chat").enabled());
    assertFalse(with("apiUrl", "https://gateway.example.org/chat?key=secret").enabled());
    assertFalse(with("apiUrl", "").enabled());
    assertFalse(with("apiKey", "two\nlines").enabled());
  }

  @Test
  void hasSafeValuesByDefault() {
    final ChatSettings settings = with("maxPerHour", "0");
    assertEquals("https://gateway.example.org/1.0/chat", settings.apiUrl());
    assertEquals("X-Gravitee-Api-Key", settings.apiKeyHeader());
    assertEquals(24, settings.resumeHours());
    assertEquals(1, settings.maxPerHour());
  }

  @Test
  void theKeysAreNeverPrinted() {
    assertFalse(with("hmacToken", "fake-key").toString().contains("fake-key"));
    assertFalse(with("apiKey", "fake-key").toString().contains("fake-key"));
    assertFalse(
        with("apiUrl", "https://user:secret@gateway.example.org").toString().contains("secret"));
  }
}
