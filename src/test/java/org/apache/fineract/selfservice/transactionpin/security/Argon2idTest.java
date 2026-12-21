/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;

/** Known-answer tests: RFC 9106 and the reference implementation (phc-winner-argon2). */
class Argon2idTest {

  private static byte[] filled(final int length, final int value) {
    final byte[] bytes = new byte[length];
    Arrays.fill(bytes, (byte) value);
    return bytes;
  }

  private static String hex(final byte[] bytes) {
    return HexFormat.of().formatHex(bytes);
  }

  private static byte[] ascii(final String value) {
    return value.getBytes(StandardCharsets.US_ASCII);
  }

  @Test
  void rfc9106_section5_3_testVector() {
    final byte[] tag =
        Argon2id.hash(
            filled(32, 0x01), filled(16, 0x02), filled(8, 0x03), filled(12, 0x04), 3, 32, 4, 32);
    assertEquals("0d640df58d78766c08c037a34a8b53c9d01ef0452d75b65eb52520e96b01e659", hex(tag));
  }

  @Test
  void matchesReferenceImplementation_productionCost() {
    // argon2-cffi 23 (libargon2 20190702): hash_secret_raw(b"123456", b"saltsaltsaltsalt", 2,
    // 19456, 1, 32, Type.ID)
    assertEquals(
        "28a51ce2cb6be51b646e4fc668a4a62e251b2c37684e05bb97995c4ae8e62fe7",
        hex(
            Argon2id.hash(
                ascii("123456"), ascii("saltsaltsaltsalt"), null, null, 2, 19_456, 1, 32)));
  }

  @Test
  void matchesReferenceImplementation_severalLanesAndShortTag() {
    assertEquals(
        "957560f38f6f48d0f53f65b77732ec662ed13e1020c84c83",
        hex(Argon2id.hash(ascii("password"), ascii("somesalt"), null, null, 3, 4096, 2, 24)));
  }

  @Test
  void matchesReferenceImplementation_minimumMemory() {
    assertEquals(
        "b2532be28806750f269c4daf1fc485a36fa25ba2a1eb29b6e8d0dcced02711a6",
        hex(Argon2id.hash(ascii("284719"), ascii("0123456789abcdef"), null, null, 1, 64, 1, 32)));
  }

  @Test
  void secretAndAssociatedDataChangeTheTag() {
    final byte[] salt = ascii("0123456789abcdef");
    final String plain = hex(Argon2id.hash(ascii("284719"), salt, null, null, 1, 64, 1, 32));
    final String peppered =
        hex(Argon2id.hash(ascii("284719"), salt, ascii("pepper"), null, 1, 64, 1, 32));
    final String bound =
        hex(Argon2id.hash(ascii("284719"), salt, ascii("pepper"), ascii("user=1"), 1, 64, 1, 32));
    assertNotEquals(plain, peppered);
    assertNotEquals(peppered, bound);
  }

  @Test
  void rejectsUnsafeParameters() {
    final byte[] pin = ascii("284719");
    assertThrows(
        IllegalArgumentException.class,
        () -> Argon2id.hash(pin, ascii("short"), null, null, 1, 64, 1, 32));
    assertThrows(
        IllegalArgumentException.class,
        () -> Argon2id.hash(pin, ascii("0123456789abcdef"), null, null, 0, 64, 1, 32));
    assertThrows(
        IllegalArgumentException.class,
        () -> Argon2id.hash(pin, ascii("0123456789abcdef"), null, null, 1, 4, 1, 32));
  }
}
