/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * A declared shareholder and how far the verification went.
 *
 * @param declaredAt clock of the tenant
 * @param tokenExpiresAt UTC; {@code null} while no invitation was sent
 * @param data what the person captured, JSON by section; {@code null} at first
 * @param submission consents, place and time of the submission, JSON
 * @param correction what staff asked to correct, shown to the person
 */
public record Shareholder(
    Long id,
    String folio,
    Long clientId,
    String companyName,
    String fullName,
    BigDecimal percentage,
    String phone,
    String email,
    Status status,
    LocalDateTime declaredAt,
    String inviteStatus,
    LocalDateTime invitedAt,
    LocalDateTime tokenExpiresAt,
    int phoneFailures,
    String data,
    String submission,
    LocalDateTime submittedAt,
    String correction,
    Long decidedBy,
    LocalDateTime decidedAt,
    String decisionNote) {

  public enum Status {
    /** Declared; the person has not opened the link. */
    DECLARED,
    IN_PROGRESS,
    /** Sent by the person, waiting for staff. */
    SUBMITTED,
    APPROVED,
    REJECTED;

    /** The person can still capture data. */
    public boolean isOpen() {
      return this == DECLARED || this == IN_PROGRESS;
    }
  }

  /** Never prints personal data. */
  @Override
  public String toString() {
    return "Shareholder[" + folio + ", " + status + "]";
  }
}
