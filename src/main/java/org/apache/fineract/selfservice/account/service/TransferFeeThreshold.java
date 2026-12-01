/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.service;

import java.math.BigDecimal;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferFee;

/** Applies the same threshold rule to a single transfer or the projected daily total. */
record TransferFeeThreshold(BigDecimal feeAmount, boolean waived) {

  static final String DAILY_WAIVER_DESCRIPTION = "Exento: Dentro del umbral diario SINPE Móvil";

  static boolean isConfigured(SelfServiceTransferFee config) {
    return config.getThresholdAmount() != null && config.getThresholdAmount().signum() > 0;
  }

  static boolean isDaily(SelfServiceTransferFee config) {
    return "DAILY".equalsIgnoreCase(config.getThresholdPeriod());
  }

  static TransferFeeThreshold apply(
      SelfServiceTransferFee config, BigDecimal thresholdBasis, BigDecimal baseFee) {
    if (thresholdBasis.compareTo(config.getThresholdAmount()) <= 0) {
      return new TransferFeeThreshold(BigDecimal.ZERO, true);
    }
    BigDecimal overrideFee = config.getThresholdFeeValue();
    return new TransferFeeThreshold(overrideFee != null ? overrideFee : baseFee, false);
  }
}
