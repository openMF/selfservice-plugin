/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.security;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * Reads the pepper from the Spring environment, which covers environment variables, JVM system
 * properties and externally mounted configuration (for example a secret injected from a KMS or a
 * vault). Keys:
 *
 * <ul>
 *   <li>{@code selfservice.transaction-pin.pepper.version} (env {@code
 *       SELFSERVICE_TRANSACTION_PIN_PEPPER_VERSION}), default {@code 1};
 *   <li>{@code selfservice.transaction-pin.pepper.v<N>} (env {@code
 *       SELFSERVICE_TRANSACTION_PIN_PEPPER_V<N>}), at least {@value #MIN_LENGTH} characters.
 * </ul>
 *
 * <p>Never read from the tenant database: a database dump must not contain it.
 */
public final class EnvironmentPepperSource implements PepperSource {

  public static final String VERSION_KEY = "selfservice.transaction-pin.pepper.version";
  public static final String PEPPER_KEY_PREFIX = "selfservice.transaction-pin.pepper.v";
  public static final int MIN_LENGTH = 32;

  private final UnaryOperator<String> lookup;

  /**
   * @param lookup resolves a property key to its value or {@code null}
   */
  public EnvironmentPepperSource(final UnaryOperator<String> lookup) {
    this.lookup = lookup;
  }

  @Override
  public int currentVersion() {
    final String raw = lookup.apply(VERSION_KEY);
    if (raw == null || raw.isBlank()) {
      return 1;
    }
    try {
      final int version = Integer.parseInt(raw.trim());
      return version > 0 ? version : 1;
    } catch (NumberFormatException e) {
      return 1;
    }
  }

  @Override
  public Optional<byte[]> pepper(final int version) {
    final String raw = lookup.apply(PEPPER_KEY_PREFIX + version);
    if (raw == null || raw.trim().length() < MIN_LENGTH) {
      return Optional.empty();
    }
    return Optional.of(raw.trim().getBytes(StandardCharsets.UTF_8));
  }

  @Override
  public String toString() {
    return "EnvironmentPepperSource[currentVersion=" + currentVersion() + "]";
  }
}
