/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.security;

import java.util.Optional;

/**
 * Supplies the server-side pepper (the Argon2 secret K) by version. The pepper lives outside the
 * database (environment, JVM property, or a KMS/HSM-backed secret mounted into one of them), so a
 * leaked database alone is not enough to brute-force the 10^6 possible PINs.
 */
public interface PepperSource {

  /** Version used for new hashes. */
  int currentVersion();

  /** The pepper of {@code version}, empty when it is not configured. */
  Optional<byte[]> pepper(int version);
}
