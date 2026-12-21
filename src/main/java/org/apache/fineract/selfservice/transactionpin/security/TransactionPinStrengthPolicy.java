/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.security;

import java.util.Optional;
import java.util.Set;

/**
 * Rejects PINs that are trivially guessed (FR-02). It never sees more than the candidate PIN and
 * never logs or returns it: a refusal is only a reason code.
 */
public final class TransactionPinStrengthPolicy {

  /** Length of every transaction PIN. */
  public static final int PIN_LENGTH = 6;

  /** Why a candidate PIN was refused (the suffix of the error code). */
  public enum Weakness {
    FORMAT("format"),
    REPEATED("repeated.digits"),
    SEQUENTIAL("sequential"),
    PATTERN("pattern"),
    COMMON("common");

    private final String code;

    Weakness(final String code) {
      this.code = code;
    }

    public String code() {
      return code;
    }
  }

  /**
   * Frequently chosen 6-digit PINs that the structural rules below do not already catch (public
   * PIN-frequency studies; keypad shapes and mirrored sequences).
   */
  private static final Set<String> COMMON =
      Set.of(
          "123321", "654456", "112233", "332211", "998877", "778899", "159753", "357951", "147258",
          "258369", "369258", "852456", "456852", "789456", "456789", "147852", "258963", "963852",
          "741852", "852963", "159357", "753159", "102030", "010203", "112358", "131313", "696969",
          "007007", "000007", "100000", "200000", "111222", "222111", "121314", "123654", "321654",
          "110011", "001100", "199999", "200001", "520520", "520131", "123789", "987321", "142536",
          "102938");

  private TransactionPinStrengthPolicy() {}

  /** Returns the first weakness found, or empty when the candidate is acceptable. */
  public static Optional<Weakness> check(final String pin) {
    if (pin == null || pin.length() != PIN_LENGTH || !allDigits(pin)) {
      return Optional.of(Weakness.FORMAT);
    }
    if (allSame(pin)) {
      return Optional.of(Weakness.REPEATED);
    }
    if (isSequential(pin, 1) || isSequential(pin, -1)) {
      return Optional.of(Weakness.SEQUENTIAL);
    }
    if (repeatsBlock(pin, 2) || repeatsBlock(pin, 3) || fewDistinct(pin)) {
      return Optional.of(Weakness.PATTERN);
    }
    if (COMMON.contains(pin)) {
      return Optional.of(Weakness.COMMON);
    }
    return Optional.empty();
  }

  /** {@code true} when the value is exactly {@link #PIN_LENGTH} ASCII digits. */
  public static boolean isWellFormed(final String pin) {
    return pin != null && pin.length() == PIN_LENGTH && allDigits(pin);
  }

  private static boolean allDigits(final String pin) {
    for (int i = 0; i < pin.length(); i++) {
      final char c = pin.charAt(i);
      if (c < '0' || c > '9') {
        return false;
      }
    }
    return true;
  }

  private static boolean allSame(final String pin) {
    for (int i = 1; i < pin.length(); i++) {
      if (pin.charAt(i) != pin.charAt(0)) {
        return false;
      }
    }
    return true;
  }

  /** Ascending (step 1) or descending (step -1), wrapping 9-0 (e.g. 890123, 210987). */
  private static boolean isSequential(final String pin, final int step) {
    for (int i = 1; i < pin.length(); i++) {
      final int expected = Math.floorMod(pin.charAt(i - 1) - '0' + step, 10);
      if (pin.charAt(i) - '0' != expected) {
        return false;
      }
    }
    return true;
  }

  /** 121212 (block of 2) or 123123 (block of 3). */
  private static boolean repeatsBlock(final String pin, final int block) {
    for (int i = block; i < pin.length(); i++) {
      if (pin.charAt(i) != pin.charAt(i - block)) {
        return false;
      }
    }
    return true;
  }

  /** At most two distinct digits (e.g. 110001, 999990) is too small a key space. */
  private static boolean fewDistinct(final String pin) {
    return pin.chars().distinct().count() <= 2;
  }
}
