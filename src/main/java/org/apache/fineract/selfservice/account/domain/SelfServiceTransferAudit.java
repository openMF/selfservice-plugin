/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "m_selfservice_transfer_audit")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SelfServiceTransferAudit {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "client_id", nullable = false)
  private Long clientId;

  @Column(name = "transfer_type", nullable = false, length = 50)
  private String transferType;

  @Column(name = "currency_code", nullable = false, length = 10)
  private String currencyCode;

  @Column(name = "transfer_amount", nullable = false, precision = 19, scale = 6)
  private BigDecimal transferAmount;

  @Column(name = "fee_amount", precision = 19, scale = 6)
  private BigDecimal feeAmount;

  @Column(name = "processing_date", nullable = false)
  private OffsetDateTime processingDate;

  @Column(name = "status", length = 100)
  private String status;

  /**
   * Called after dispatch. SINPE Móvil always sends CRC to the gateway. Its principal counts toward
   * the daily total even if collecting the commission fails. Keep legacy FAILED rows excluded
   * because their principal outcome cannot be inferred from the status alone.
   */
  public static SelfServiceTransferAudit forProcessedTransfer(
      Long clientId,
      String transferType,
      String currencyCode,
      BigDecimal transferAmount,
      BigDecimal feeAmount,
      OffsetDateTime processingDate,
      boolean feeFailed) {
    boolean sinpeMovil = "SINPE_MOVIL".equalsIgnoreCase(transferType);
    String status = "COMPLETED";
    if (feeFailed) {
      status = sinpeMovil ? "COMPLETED_FEE_FAILED" : "FAILED";
    }
    return builder()
        .clientId(clientId)
        .transferType(sinpeMovil ? "SINPE_MOVIL" : transferType)
        .currencyCode(sinpeMovil ? "CRC" : currencyCode)
        .transferAmount(transferAmount)
        .feeAmount(feeAmount)
        .processingDate(processingDate)
        .status(status)
        .build();
  }
}
