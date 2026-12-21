/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.security;

import java.security.SecureRandom;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Wires the PIN hasher. The Argon2id cost can be raised per deployment with {@code
 * selfservice.transaction-pin.argon2.memory-kib}, {@code ...iterations} and {@code ...parallelism};
 * existing hashes keep verifying and are upgraded on the next correct PIN.
 */
@Configuration
@Slf4j
public class TransactionPinSecurityConfiguration {

  static final String MEMORY_KEY = "selfservice.transaction-pin.argon2.memory-kib";
  static final String ITERATIONS_KEY = "selfservice.transaction-pin.argon2.iterations";
  static final String PARALLELISM_KEY = "selfservice.transaction-pin.argon2.parallelism";

  @Bean
  public PepperSource transactionPinPepperSource(final Environment environment) {
    return new EnvironmentPepperSource(environment::getProperty);
  }

  @Bean
  public TransactionPinHasher transactionPinHasher(
      final PepperSource transactionPinPepperSource, final Environment environment) {
    final TransactionPinHasher.Parameters defaults = TransactionPinHasher.Parameters.DEFAULT;
    TransactionPinHasher.Parameters parameters;
    try {
      parameters =
          new TransactionPinHasher.Parameters(
              Math.max(
                  defaults.memoryKib(),
                  environment.getProperty(MEMORY_KEY, Integer.class, defaults.memoryKib())),
              Math.max(
                  defaults.iterations(),
                  environment.getProperty(ITERATIONS_KEY, Integer.class, defaults.iterations())),
              Math.max(
                  1,
                  environment.getProperty(PARALLELISM_KEY, Integer.class, defaults.parallelism())));
    } catch (RuntimeException e) {
      log.warn("Invalid Argon2id settings for the transaction PIN; using the defaults.");
      parameters = defaults;
    }
    final TransactionPinHasher hasher =
        new TransactionPinHasher(transactionPinPepperSource, parameters, new SecureRandom());
    if (!hasher.isConfigured()) {
      // Not fatal: the feature is off by default. Enrolment fails closed until it is set.
      log.warn(
          "Transaction PIN pepper '{}{}' is not configured (min {} characters); PIN enrolment and"
              + " verification are refused until it is set.",
          EnvironmentPepperSource.PEPPER_KEY_PREFIX,
          transactionPinPepperSource.currentVersion(),
          EnvironmentPepperSource.MIN_LENGTH);
    }
    return hasher;
  }
}
