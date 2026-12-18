/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Tracks external SINPE subscription operations whose gateway outcome is uncertain or reconciled.
 */
@Entity
@Table(name = "m_selfservice_sinpe_subscription_op")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SelfServiceSinpeSubscriptionOperation {

  public enum OperationType {
    CREATE,
    EDIT,
    DELETE
  }

  public enum Status {
    DISPATCHING,
    PENDING_RECONCILIATION,
    RECONCILING,
    COMPLETED,
    FAILED
  }

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "operation_reference", nullable = false, unique = true, length = 64)
  private String operationReference;

  @Column(name = "app_selfservice_user_id", nullable = false)
  private Long appSelfServiceUserId;

  @Column(name = "client_id", nullable = false)
  private Long clientId;

  @Column(name = "phone_number", nullable = false, length = 30)
  private String phoneNumber;

  @Column(name = "iban", length = 100)
  private String iban;

  @Enumerated(EnumType.STRING)
  @Column(name = "operation_type", nullable = false, length = 20)
  private OperationType operationType;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 32)
  private Status status;

  @Column(name = "error_reason", length = 100)
  private String errorReason;

  @Column(name = "reconciled_by")
  private Long reconciledBy;

  @Column(name = "reconciliation_notes", length = 255)
  private String reconciliationNotes;

  @Column(name = "created_at", nullable = false)
  private LocalDateTime createdAt;

  @Column(name = "updated_at", nullable = false)
  private LocalDateTime updatedAt;

  @Column(name = "reconciled_at")
  private LocalDateTime reconciledAt;
}
