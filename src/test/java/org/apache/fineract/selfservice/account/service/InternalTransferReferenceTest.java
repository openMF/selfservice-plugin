/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.OffsetDateTime;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

@ResourceLock(Resources.LOCALE)
class InternalTransferReferenceTest {

  @Test
  void usesAsciiDigitsRegardlessOfServerLocale() {
    Locale original = Locale.getDefault(Locale.Category.FORMAT);
    try {
      Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag("ar-EG"));
      OffsetDateTime date = OffsetDateTime.parse("2026-12-26T10:15:00Z");
      assertEquals(
          "2026122600012000000000345",
          SelfAccountTransferWritePlatformServiceImpl.generateInternalRefNumber(date, 12L, 345L));
      assertEquals(
          "2026122600000000000000000",
          SelfAccountTransferWritePlatformServiceImpl.generateInternalRefNumber(date, null, null));
    } finally {
      Locale.setDefault(Locale.Category.FORMAT, original);
    }
  }
}
