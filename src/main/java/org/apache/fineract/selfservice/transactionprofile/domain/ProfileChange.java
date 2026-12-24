/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.domain;

import java.time.LocalDateTime;
import java.util.List;

/**
 * One declaration of a profile. It is written once and kept: together they are the history.
 *
 * @param requestId chosen by the client application, so a repeated request is stored once
 * @param userId who declared it in a digital channel; {@code null} when staff registered it
 * @param staffId who registered it; {@code null} in the digital channels
 * @param previous the profile in force at that moment, {@code null} for the first one
 * @param reviewReasons rules of the tenant this change met, empty when none
 * @param authentication how the person confirmed it: {@code PIN}, {@code CODE} or {@code STAFF}
 * @param createdAt tenant clock, for people
 * @param createdAtUtc the same moment in UTC, for other systems
 */
public record ProfileChange(
    Long id,
    String folio,
    String requestId,
    Long clientId,
    Long userId,
    Long staffId,
    String channel,
    Status status,
    TransactionProfile previous,
    TransactionProfile updated,
    List<String> reviewReasons,
    String authentication,
    String declarationVersion,
    LocalDateTime createdAt,
    LocalDateTime createdAtUtc,
    LocalDateTime decidedAt) {

  public enum Status {
    /** In force when it was declared, or after its review. */
    APPLIED,
    /** Waiting for a member of staff; the previous profile is still in force. */
    PENDING_REVIEW,
    REJECTED
  }

  public List<ProfileField> changedFields() {
    return updated.changedFrom(previous);
  }
}
