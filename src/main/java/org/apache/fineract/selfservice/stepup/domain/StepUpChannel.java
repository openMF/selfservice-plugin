/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.stepup.domain;

/**
 * How a step-up code reaches, or is produced for, the user: SMS and EMAIL send a code; TOTP is the
 * code of the user's authenticator app, nothing is sent. TRANSACTION_PIN is the 6-digit PIN the
 * user chose (something the user knows): nothing is sent either, and it is governed by its own
 * tenant configuration ({@code SELF_SERVICE_TRANSACTION_PIN}), never by the {@code channels} list.
 */
public enum StepUpChannel {
  SMS,
  EMAIL,
  TOTP,
  TRANSACTION_PIN;

  /** {@code true} for the channels that prove possession of a verified channel or device. */
  public boolean isPossessionFactor() {
    return this != TRANSACTION_PIN;
  }
}
