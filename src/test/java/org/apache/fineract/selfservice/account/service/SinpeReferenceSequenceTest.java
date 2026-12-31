/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class SinpeReferenceSequenceTest {

  @Test
  void incrementsDocumentedReferenceBeyondLongRange() {
    assertEquals(
        "2026102137322010000004901", SinpeReferenceSequence.increment("2026102137322010000004900"));
  }

  @Test
  void preservesLeadingZerosAndHandlesCarry() {
    assertEquals("REF-0100", SinpeReferenceSequence.increment(" REF-0099 "));
    assertEquals("REF-1000", SinpeReferenceSequence.increment("REF-999"));
    assertEquals("0001", SinpeReferenceSequence.increment("0000"));
  }

  @Test
  void leavesMissingOrNonNumericReferencesUnchanged() {
    assertEquals("", SinpeReferenceSequence.increment(null));
    assertEquals("", SinpeReferenceSequence.increment("  "));
    assertEquals("REF", SinpeReferenceSequence.increment(" REF "));
  }

  @Test
  void normalizesDecimalDigitsToAscii() {
    assertEquals("REF-010", SinpeReferenceSequence.increment("REF-٠٠٩"));
  }
}
