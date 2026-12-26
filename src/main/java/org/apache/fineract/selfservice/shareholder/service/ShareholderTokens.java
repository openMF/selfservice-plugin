/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.service;

import java.security.SecureRandom;
import java.util.Base64;
import org.apache.fineract.selfservice.stepup.service.StepUpCrypto;

/** Links and sessions: 256 random bits, and only their hash is stored. */
final class ShareholderTokens {

  private static final SecureRandom RANDOM = new SecureRandom();
  private static final int BYTES = 32;
  private static final String FORMAT = "[A-Za-z0-9_-]{43}";

  private ShareholderTokens() {}

  static String next() {
    final byte[] bytes = new byte[BYTES];
    RANDOM.nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  static boolean isValid(final String token) {
    return token != null && token.matches(FORMAT);
  }

  static String hash(final String token) {
    return StepUpCrypto.sha256Hex(token);
  }
}
