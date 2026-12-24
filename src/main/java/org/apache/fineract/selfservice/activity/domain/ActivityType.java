/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.activity.domain;

/**
 * What a self-service user did (or tried to do). Only the code is stored: clients translate it, so
 * no localized text lives in the database.
 */
public enum ActivityType {
  LOGIN,
  LOGIN_FAILED,
  LOGIN_NEW_DEVICE,
  LOGOUT,
  PASSWORD_CHANGED,
  PASSWORD_RESET,
  TRANSFER_CONFIRMED,
  BENEFICIARY_ADDED,
  BENEFICIARY_UPDATED,
  BENEFICIARY_DELETED,
  PROFILE_IMAGE_CHANGED,
  PROFILE_IMAGE_REMOVED,
  SINPE_SUBSCRIPTION_CHANGED,
  STEP_UP_REQUESTED,
  STEP_UP_VERIFIED,
  STEP_UP_LOCKED,
  AUTHENTICATOR_ENROLLED,
  AUTHENTICATOR_REMOVED,
  /** A staff member removed the authenticator (lost phone). The staff address is not kept. */
  AUTHENTICATOR_RESET,
  AUTHENTICATOR_LOCKED,
  RECOVERY_CODES_REGENERATED,
  RECOVERY_CODE_USED,
  TRANSACTION_PIN_CREATED,
  TRANSACTION_PIN_CHANGED,
  TRANSACTION_PIN_RECOVERED,
  /** A wrong PIN, in an operation or as the current PIN of a change. */
  TRANSACTION_PIN_FAILED,
  TRANSACTION_PIN_LOCKED,
  /** A staff member requires the user to choose a new PIN. The staff address is not kept. */
  TRANSACTION_PIN_RESET_REQUIRED,
  /** A staff member blocked the PIN. */
  TRANSACTION_PIN_DISABLED,
  /** A staff member ended the block. */
  TRANSACTION_PIN_ENABLED,
  /** A message to an area of the institution; the details carry its folio. */
  SUPPORT_REQUEST_SENT,
  /** A chat with the institution; the details carry its folio, never what was said. */
  CHAT_STARTED,
  /** The transaction profile changed; the details carry only the folio, never the values. */
  TRANSACTION_PROFILE_UPDATED,
  /** The new profile waits for a review. */
  TRANSACTION_PROFILE_IN_REVIEW,
  TRANSACTION_PROFILE_REJECTED
}
