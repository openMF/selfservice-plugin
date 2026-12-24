/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.chat.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.junit.jupiter.api.Test;

class SelfChatApiResourceTest {

  @Test
  void readsTheRequest() {
    final SelfChatApiResource.StartRequest request =
        SelfChatApiResource.parse("{\"requestId\":\"11111111-2222\",\"locale\":\"en-US\"}");
    assertEquals("11111111-2222", request.requestId());
    assertEquals("MOBILE", request.channel());
    assertEquals("en", request.language());
  }

  @Test
  void rejectsAnInvalidOne() {
    for (final String body :
        new String[] {
          null, "[]", "{", "{}", "{\"requestId\":\"11111111-2222\",\"channel\":\"a b\"}"
        }) {
      assertThrows(PlatformApiDataValidationException.class, () -> SelfChatApiResource.parse(body));
    }
  }
}
