/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.support.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SupportFolioTest {

  private static final LocalDate DAY = LocalDate.of(2026, 12, 24);

  @Test
  void saysTheAreaAndTheDay() {
    final Random random = new Random(7);
    assertTrue(SupportFolio.next(SupportTopic.UNE, DAY, random).startsWith("UNE-20261224-"));
    assertTrue(SupportFolio.next(SupportTopic.ARCO, DAY, random).startsWith("ARCO-20261224-"));
    assertTrue(
        SupportFolio.next(SupportTopic.CUSTOMER_SERVICE, DAY, random).startsWith("ATN-20261224-"));
  }

  @Test
  void isAlwaysValidAndDoesNotRepeatInPractice() {
    final Random random = new Random(7);
    final Set<String> seen = new HashSet<>();
    for (int i = 0; i < 1000; i++) {
      final String folio = SupportFolio.next(SupportTopic.ARCO, DAY, random);
      assertTrue(SupportFolio.isValid(folio), folio);
      seen.add(folio);
    }
    assertEquals(1000, seen.size());
  }

  @Test
  void rejectsWhatIsNotAFolio() {
    for (final String text :
        new String[] {null, "", "UNE-20261224-ILOU00", "une-20261224-7K3M9Q", "UNE-1-7K3M9Q"}) {
      assertFalse(SupportFolio.isValid(text), text);
    }
  }
}
