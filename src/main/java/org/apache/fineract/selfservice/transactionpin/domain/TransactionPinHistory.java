/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import org.apache.fineract.infrastructure.core.domain.AbstractPersistableCustom;

/** A previous PIN hash of a user, kept only to refuse reusing it (FR-02). */
@Entity
@Table(name = "m_selfservice_transaction_pin_history")
public class TransactionPinHistory extends AbstractPersistableCustom<Long> {

  @Column(name = "appuser_id", nullable = false)
  private Long appUserId;

  @Column(name = "pin_hash", length = 255, nullable = false)
  private String pinHash;

  @Column(name = "pepper_version", nullable = false)
  private int pepperVersion;

  @Column(name = "created_at", nullable = false)
  private LocalDateTime createdAt;

  protected TransactionPinHistory() {
    // JPA
  }

  public static TransactionPinHistory of(
      final Long appUserId,
      final String pinHash,
      final int pepperVersion,
      final LocalDateTime createdAt) {
    final TransactionPinHistory history = new TransactionPinHistory();
    history.appUserId = appUserId;
    history.pinHash = pinHash;
    history.pepperVersion = pepperVersion;
    history.createdAt = createdAt;
    return history;
  }

  public Long getAppUserId() {
    return appUserId;
  }

  public String getPinHash() {
    return pinHash;
  }

  public int getPepperVersion() {
    return pepperVersion;
  }

  public LocalDateTime getCreatedAt() {
    return createdAt;
  }

  @Override
  public String toString() {
    return "TransactionPinHistory[appUserId=" + appUserId + ", createdAt=" + createdAt + "]";
  }
}
