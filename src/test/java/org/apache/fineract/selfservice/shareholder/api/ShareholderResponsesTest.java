/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ShareholderResponsesTest {

  @ParameterizedTest
  @CsvSource({
    "LOPEZ PEÑA ANA, Ana, López, Peña, true",
    "ANA LOPEZ LOPEZ, Ana, Lopez, Lopez, true",
    "ANA LOPEZ LOPEZ, Ana, Lopez, '', false",
    "ANA LOPEZ, Ana, Lopez, Lopez, false",
    "王 小明, 小明, 王, '', true",
    "王 小明, 小華, 李, '', false"
  })
  void comparesEveryWordOfTheNameInAnyOrder(
      final String declared,
      final String name,
      final String first,
      final String second,
      final boolean matches) {
    final JsonObject person = new JsonObject();
    person.addProperty("nombre", name);
    person.addProperty("primerApellido", first);
    person.addProperty("segundoApellido", second);
    final JsonObject data = new JsonObject();
    data.add("persona", person);

    assertEquals(matches, ShareholderResponses.nameMatches(declared, data));
  }

  @Test
  void saysNothingBeforeThePersonCaptures() {
    assertNull(ShareholderResponses.nameMatches("ANA LOPEZ", new JsonObject()));
  }
}
