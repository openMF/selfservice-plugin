/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.support.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.selfservice.support.domain.SupportTopic;
import org.apache.fineract.selfservice.support.service.SupportRequestService.Draft;
import org.junit.jupiter.api.Test;

class SelfSupportApiResourceTest {

  private static String body(final String topic, final String subject, final String message) {
    return "{\"requestId\":\"11111111-2222-4333-8444-555555555555\",\"topic\":\""
        + topic
        + "\",\"subject\":\""
        + subject
        + "\",\"message\":\""
        + message
        + "\",\"locale\":\"en-US\"}";
  }

  @Test
  void readsAValidRequest() {
    final Draft draft =
        SelfSupportApiResource.parse(body("arco", " Mis datos ", "Primera\\r\\nsegunda línea"));
    assertEquals(SupportTopic.ARCO, draft.topic());
    assertEquals("Mis datos", draft.subject());
    assertEquals("Primera\nsegunda línea", draft.message());
    assertEquals("MOBILE", draft.channel());
    assertEquals("en", draft.language());
  }

  @Test
  void theSubjectIsOneLine() {
    assertEquals(
        "Hola Bcc: x",
        SelfSupportApiResource.parse(body("UNE", "Hola\\r\\nBcc: x", "Un mensaje largo"))
            .subject());
  }

  @Test
  void rejectsWhatIsMissingTooLongOrUnknown() {
    for (final String invalid :
        new String[] {
          null,
          "[]",
          "{",
          body("SALES", "Asunto", "Un mensaje largo"),
          body("CHAT", "Asunto", "Un mensaje largo"),
          body("UNE", "ab", "Un mensaje largo"),
          body("UNE", "Asunto", "corto"),
          body("UNE", "x".repeat(81), "Un mensaje largo"),
          body("UNE", "Asunto", "x".repeat(2001)),
          body("UNE", "Asunto", "Un mensaje largo").replace("requestId", "id"),
          body("UNE", "Asunto", "Un mensaje largo").replace("\"Asunto\"", "12345"),
          body("UNE", "Asunto", "Un mensaje largo")
              .replace("\"locale\"", "\"channel\":true,\"locale\""),
          body("UNE", "Asunto", "Un mensaje largo").replace("\"en-US\"", "true"),
          body("UNE", "Asunto", "Un mensaje largo").replace("locale", "email")
        }) {
      assertThrows(
          PlatformApiDataValidationException.class, () -> SelfSupportApiResource.parse(invalid));
    }
  }
}
