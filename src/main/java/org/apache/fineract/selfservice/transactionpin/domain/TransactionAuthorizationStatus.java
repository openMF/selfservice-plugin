/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.domain;

/** Life cycle of a transaction authorization challenge. */
public enum TransactionAuthorizationStatus {
  /** Waiting for the PIN. */
  PENDING,
  /** The PIN was correct but the operation also needs an additional factor. */
  AWAITING_ADDITIONAL_FACTOR,
  /** A single-use grant was issued. */
  AUTHORIZED,
  /** Too many wrong PINs on this challenge. */
  LOCKED,
  /** Not completed in time. */
  EXPIRED,
  /** Replaced by a newer challenge for the same operation, or cancelled by a PIN change. */
  SUPERSEDED
}
