/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.apache.fineract.selfservice.transactionpin.security.TransactionPinStrengthPolicy.Weakness;
import org.junit.jupiter.api.Test;

class TransactionPinStrengthPolicyTest {

  private static Optional<Weakness> check(final String pin) {
    return TransactionPinStrengthPolicy.check(pin);
  }

  @Test
  void acceptsAnUnremarkablePin() {
    assertTrue(check("284719").isEmpty());
    assertTrue(check("530926").isEmpty());
    assertTrue(check("907314").isEmpty());
  }

  @Test
  void requiresExactlySixAsciiDigits() {
    for (final String bad :
        new String[] {null, "", "12345", "1234567", "12a456", "12 456", "١٢٣٤٥٦"}) {
      assertEquals(Optional.of(Weakness.FORMAT), check(bad), String.valueOf(bad));
    }
    assertFalse(TransactionPinStrengthPolicy.isWellFormed("12345"));
    assertTrue(TransactionPinStrengthPolicy.isWellFormed("000000"));
  }

  @Test
  void rejectsRepeatedDigits() {
    assertEquals(Optional.of(Weakness.REPEATED), check("000000"));
    assertEquals(Optional.of(Weakness.REPEATED), check("777777"));
  }

  @Test
  void rejectsAscendingDescendingAndWrappingSequences() {
    assertEquals(Optional.of(Weakness.SEQUENTIAL), check("123456"));
    assertEquals(Optional.of(Weakness.SEQUENTIAL), check("654321"));
    assertEquals(Optional.of(Weakness.SEQUENTIAL), check("890123"));
    assertEquals(Optional.of(Weakness.SEQUENTIAL), check("210987"));
    assertEquals(Optional.of(Weakness.SEQUENTIAL), check("456789"));
  }

  @Test
  void rejectsRepeatedBlocksAndTinyAlphabets() {
    assertEquals(Optional.of(Weakness.PATTERN), check("121212"));
    assertEquals(Optional.of(Weakness.PATTERN), check("123123"));
    assertEquals(Optional.of(Weakness.PATTERN), check("110001"));
    assertEquals(Optional.of(Weakness.PATTERN), check("999990"));
  }

  @Test
  void rejectsCommonPins() {
    assertEquals(Optional.of(Weakness.COMMON), check("123321"));
    assertEquals(Optional.of(Weakness.COMMON), check("159753"));
    assertEquals(Optional.of(Weakness.COMMON), check("147258"));
    assertEquals(Optional.of(Weakness.COMMON), check("112233"));
  }

  @Test
  void reasonCodesAreStable() {
    assertEquals("repeated.digits", Weakness.REPEATED.code());
    assertEquals("sequential", Weakness.SEQUENTIAL.code());
    assertEquals("common", Weakness.COMMON.code());
  }
}
