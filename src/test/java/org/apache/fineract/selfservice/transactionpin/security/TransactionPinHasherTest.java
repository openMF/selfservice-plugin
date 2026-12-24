/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class TransactionPinHasherTest {

  private static final String PEPPER_1 = "unit-test-pepper-one-unit-test-pepper-one";
  private static final String PEPPER_2 = "unit-test-pepper-two-unit-test-pepper-two";
  private static final String BINDING =
      "fineract-selfservice-transaction-pin;tenant=default;user=7";

  /** Cheap parameters so the suite stays fast; the algorithm is the same. */
  private static final TransactionPinHasher.Parameters FAST =
      new TransactionPinHasher.Parameters(64, 1, 1);

  /** Mutable pepper source for rotation tests. */
  static final class FakePepperSource implements PepperSource {
    final Map<Integer, String> peppers = new HashMap<>();
    int current = 1;

    FakePepperSource with(final int version, final String pepper) {
      peppers.put(version, pepper);
      return this;
    }

    @Override
    public int currentVersion() {
      return current;
    }

    @Override
    public Optional<byte[]> pepper(final int version) {
      return Optional.ofNullable(peppers.get(version)).map(p -> p.getBytes(StandardCharsets.UTF_8));
    }
  }

  private static TransactionPinHasher hasher(final PepperSource source) {
    return new TransactionPinHasher(source, FAST, new SecureRandom());
  }

  @Test
  void storesAnArgon2idPhcStringThatNeverContainsThePin() {
    final TransactionPinHasher.HashedPin hashed =
        hasher(new FakePepperSource().with(1, PEPPER_1)).hash("284719", BINDING);
    assertTrue(hashed.encoded().startsWith("$argon2id$v=19$m=64,t=1,p=1$"));
    assertFalse(hashed.encoded().contains("284719"));
    assertEquals(1, hashed.pepperVersion());
    assertFalse(hashed.toString().contains("argon2id"));
  }

  @Test
  void usesAFreshSaltEveryTime() {
    final TransactionPinHasher h = hasher(new FakePepperSource().with(1, PEPPER_1));
    assertNotEquals(h.hash("284719", BINDING).encoded(), h.hash("284719", BINDING).encoded());
  }

  @Test
  void matchesOnlyTheRightPinForTheRightUser() {
    final TransactionPinHasher h = hasher(new FakePepperSource().with(1, PEPPER_1));
    final String encoded = h.hash("284719", BINDING).encoded();
    assertTrue(h.matches("284719", BINDING, encoded, 1));
    assertFalse(h.matches("284718", BINDING, encoded, 1));
    assertFalse(h.matches("284719", BINDING.replace("user=7", "user=8"), encoded, 1));
    assertFalse(h.matches("284719", BINDING.replace("default", "other"), encoded, 1));
    assertFalse(h.matches(null, BINDING, encoded, 1));
  }

  @Test
  void aStolenHashIsUselessWithoutThePepper() {
    final String encoded =
        hasher(new FakePepperSource().with(1, PEPPER_1)).hash("284719", BINDING).encoded();
    final TransactionPinHasher otherServer = hasher(new FakePepperSource().with(1, PEPPER_2));
    assertFalse(otherServer.matches("284719", BINDING, encoded, 1));
  }

  @Test
  void failsClosedWithoutPepper() {
    final TransactionPinHasher h = hasher(new FakePepperSource());
    assertFalse(h.isConfigured());
    assertThrows(IllegalStateException.class, () -> h.hash("284719", BINDING));
    assertFalse(h.matches("284719", BINDING, "$argon2id$v=19$m=64,t=1,p=1$AAAAAAAAAAA$AAAA", 1));
  }

  @Test
  void malformedOrTamperedHashesNeverMatchAndNeverThrow() {
    final TransactionPinHasher h = hasher(new FakePepperSource().with(1, PEPPER_1));
    final String encoded = h.hash("284719", BINDING).encoded();
    assertFalse(h.matches("284719", BINDING, "plain-text", 1));
    assertFalse(h.matches("284719", BINDING, "$argon2id$v=19$m=64,t=1$x$y", 1));
    assertFalse(h.matches("284719", BINDING, encoded.replace("t=1", "t=2"), 1));
    final int last = encoded.length() - 1;
    final String flipped =
        encoded.substring(0, last - 1)
            + (encoded.charAt(last - 1) == 'A' ? "B" : "A")
            + encoded.charAt(last);
    assertFalse(h.matches("284719", BINDING, flipped, 1));
  }

  @Test
  void pepperRotation_oldHashesVerifyAndAreFlaggedForRehash() {
    final FakePepperSource source = new FakePepperSource().with(1, PEPPER_1);
    final TransactionPinHasher h = hasher(source);
    final String old = h.hash("284719", BINDING).encoded();
    source.with(2, PEPPER_2).current = 2;
    assertTrue(h.matches("284719", BINDING, old, 1));
    assertTrue(h.needsRehash(old, 1));
    final TransactionPinHasher.HashedPin fresh = h.hash("284719", BINDING);
    assertEquals(2, fresh.pepperVersion());
    assertFalse(h.needsRehash(fresh.encoded(), 2));
  }

  @Test
  void strongerParametersFlagOldHashesForRehash() {
    final FakePepperSource source = new FakePepperSource().with(1, PEPPER_1);
    final String old = hasher(source).hash("284719", BINDING).encoded();
    final TransactionPinHasher stronger =
        new TransactionPinHasher(
            source, new TransactionPinHasher.Parameters(128, 2, 1), new SecureRandom());
    assertTrue(stronger.matches("284719", BINDING, old, 1));
    assertTrue(stronger.needsRehash(old, 1));
  }

  @Test
  void productionDefaultsMeetOwaspMinimum() {
    final TransactionPinHasher.Parameters p = TransactionPinHasher.Parameters.DEFAULT;
    assertTrue(p.memoryKib() >= 19_456);
    assertTrue(p.iterations() >= 2);
  }

  @Test
  void toStringRevealsNoSecret() {
    final String text = hasher(new FakePepperSource().with(1, PEPPER_1)).toString();
    assertFalse(text.contains(PEPPER_1));
  }
}
