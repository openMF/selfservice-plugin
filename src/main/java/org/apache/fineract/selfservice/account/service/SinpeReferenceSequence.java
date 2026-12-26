/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.service;

/** Increment the trailing decimal digits of a routing reference without a fixed-width integer. */
final class SinpeReferenceSequence {

  private SinpeReferenceSequence() {}

  static String increment(String routingCode) {
    if (routingCode == null || routingCode.isBlank()) {
      return "";
    }
    String code = routingCode.trim();
    int start = code.length();
    while (start > 0 && Character.digit(code.charAt(start - 1), 10) >= 0) {
      start--;
    }
    if (start == code.length()) {
      return code;
    }

    char[] digits = code.substring(start).toCharArray();
    int carry = 1;
    for (int i = digits.length - 1; i >= 0; i--) {
      int value = Character.digit(digits[i], 10) + carry;
      digits[i] = (char) ('0' + value % 10);
      carry = value / 10;
    }
    return code.substring(0, start) + (carry == 0 ? "" : "1") + new String(digits);
  }
}
