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
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Tracks external SINPE Móvil transfers for duplicate prevention and timeout reconciliation. */
@Entity
@Table(name = "m_selfservice_sinpe_transfer")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SelfServiceSinpeTransfer {

  public enum Status {
    /** Pre-dispatch claim committed before calling the external gateway. */
    DISPATCHING,
    /** Gateway outcome is uncertain (e.g., read timeout or 5xx); reconciliation required. */
    PENDING_RECONCILIATION,
    /** Claimed atomically by an active reconciliation attempt. */
    RECONCILING,
    /** Gateway confirmed acceptance and local fee/notification/audit state is finalized. */
    COMPLETED,
    /** Gateway confirmed rejection; safe for the user to submit a fresh transfer. */
    FAILED
  }

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "client_reference", nullable = false, unique = true, length = 64)
  private String clientReference;

  @Column(name = "request_key", unique = true, length = 128)
  private String requestKey;

  @Column(name = "approval_id")
  private Long approvalId;

  @Column(name = "app_selfservice_user_id", nullable = false)
  private Long appSelfServiceUserId;

  @Column(name = "client_id", nullable = false)
  private Long clientId;

  @Column(name = "savings_account_id", nullable = false)
  private Long savingsAccountId;

  @Column(name = "from_account", nullable = false, length = 100)
  private String fromAccount;

  @Column(name = "destination_phone", nullable = false, length = 30)
  private String destinationPhone;

  @Column(name = "transfer_amount", nullable = false, precision = 19, scale = 6)
  private BigDecimal transferAmount;

  @Column(name = "currency_code", nullable = false, length = 10)
  private String currencyCode;

  @Column(name = "transfer_mode", length = 30)
  private String transferMode;

  @Column(name = "transfer_description", length = 255)
  private String transferDescription;

  @Column(name = "client_fee_amount", precision = 19, scale = 6)
  private BigDecimal clientFeeAmount;

  @Column(name = "confirmed_converted_fee", precision = 19, scale = 6)
  private BigDecimal confirmedConvertedFee;

  @Column(name = "confirmed_converted_fee_description", length = 255)
  private String confirmedConvertedFeeDescription;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 32)
  private Status status;

  @Column(name = "gateway_reference", unique = true, length = 100)
  private String gatewayReference;

  @Column(name = "fee_collected", nullable = false)
  private boolean feeCollected;

  @Column(name = "fee_transaction_id")
  private Long feeTransactionId;

  @Column(name = "notification_sent", nullable = false)
  private boolean notificationSent;

  @Column(name = "transfer_audit_id")
  private Long transferAuditId;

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
