/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.domain;

/** PIN status reported to the client (FR-09). */
public enum TransactionPinStatus {
  /** No PIN has been set. */
  NOT_ENROLLED,
  /** The PIN can be used. */
  ACTIVE,
  /** Too many wrong PINs; usable again after the lockout. */
  TEMPORARILY_LOCKED,
  /** The PIN was invalidated and must be recovered before it can be used. */
  RESET_REQUIRED,
  /** The PIN was disabled (for example by the institution); it cannot be used. */
  DISABLED
}
