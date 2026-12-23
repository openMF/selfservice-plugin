/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.security.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class ForwardedHeaderTest {

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {" ", ",", ",,", " ,192.0.2.1"})
  void missingFirstEntryReturnsNull(String header) {
    assertNull(ForwardedHeader.firstAddress(header));
  }

  @Test
  void returnsOnlyTheFirstEntry() {
    assertEquals("192.0.2.1", ForwardedHeader.firstAddress(" 192.0.2.1 , 192.0.2.2"));
    assertEquals("2001:db8::1", ForwardedHeader.firstAddress("2001:db8::1"));
  }
}
