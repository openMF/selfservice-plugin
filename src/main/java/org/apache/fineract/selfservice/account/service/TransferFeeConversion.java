/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.apache.fineract.exchangerate.domain.BccrExchangeRate;
import org.apache.fineract.exchangerate.service.BccrExchangeRateService;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferFee;

/** Converts fixed transfer fees between USD and CRC. */
record TransferFeeConversion(BigDecimal amount, String description) {

  static boolean isRequired(SelfServiceTransferFee config, String transferCurrency) {
    return !"PERCENTAGE".equalsIgnoreCase(config.getFeeType())
        && (isUsdToCrc(config.getFeeCurrency(), transferCurrency)
            || isCrcToUsd(config.getFeeCurrency(), transferCurrency));
  }

  private static boolean isUsdToCrc(String feeCurrency, String transferCurrency) {
    return "USD".equalsIgnoreCase(feeCurrency) && "CRC".equalsIgnoreCase(transferCurrency);
  }

  private static boolean isCrcToUsd(String feeCurrency, String transferCurrency) {
    return "CRC".equalsIgnoreCase(feeCurrency) && "USD".equalsIgnoreCase(transferCurrency);
  }

  static TransferFeeConversion convert(
      BigDecimal feeAmount,
      String feeCurrency,
      String transferCurrency,
      String feeDescription,
      BccrExchangeRateService exchangeRateService) {
    boolean usdToCrc = isUsdToCrc(feeCurrency, transferCurrency);
    if (!usdToCrc && !isCrcToUsd(feeCurrency, transferCurrency)) {
      return new TransferFeeConversion(feeAmount, feeDescription);
    }

    // The transfer fee catalog exposes the BCCR sell rate for fees requiring conversion.
    BigDecimal sellRate =
        exchangeRateService
            .getLatestRate()
            .map(BccrExchangeRate::getSellRate)
            .orElseThrow(() -> new IllegalArgumentException("Exchange Rate not found"));
    if (sellRate.signum() <= 0) {
      throw new IllegalArgumentException("BCCR sell rate must be positive");
    }

    BigDecimal converted =
        usdToCrc
            ? feeAmount.multiply(sellRate).setScale(2, RoundingMode.HALF_UP)
            : feeAmount.divide(sellRate, 2, RoundingMode.HALF_UP);
    String description =
        String.format("%s (Tasa BCCR venta: %s CRC/USD)", feeDescription, sellRate.toPlainString());
    return new TransferFeeConversion(converted, description);
  }
}
