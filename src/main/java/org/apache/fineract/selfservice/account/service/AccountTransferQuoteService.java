/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.exchangerate.service.BccrExchangeRateService;
import org.apache.fineract.infrastructure.core.service.DateUtils;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.selfservice.account.data.AccountTransferPrepareRequest;
import org.apache.fineract.selfservice.account.data.AccountTransferQuoteResponse;
import org.apache.fineract.selfservice.account.domain.SelfServiceAccountForFeesRepository;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferAuditRepository;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferFee;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferFeeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service responsible for calculating transfer fees based on business rules and current exchange
 * rates from the Central Bank of Costa Rica (BCCR).
 *
 * <p>Fee calculation mirrors {@code executeFeeTransaction} so that the amount quoted to the client
 * matches the amount later collected on confirm. For SINPE_MOVIL with a DAILY threshold, the
 * projected total (already transferred today + current amount) is evaluated against the threshold.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AccountTransferQuoteService {

  private final SelfServiceTransferFeeRepository feeRepository;
  private final BccrExchangeRateService exchangeRateService;
  private final SelfServiceTransferAuditRepository transferAuditRepository;
  private final SelfServiceAccountForFeesRepository feeProperties;

  /**
   * Calculates the transfer fee for the given request and validated transfer source client.
   *
   * @param request the transfer preparation request containing amount, type, currency, and mode
   * @param sourceClient the client that owns the already-validated transfer source account
   * @return the calculated fee response with fee amount, total amount, currency, and description
   */
  @Transactional(readOnly = true)
  public AccountTransferQuoteResponse calculateFee(
      AccountTransferPrepareRequest request, Client sourceClient) {
    String currency = currencyFor(request);
    if (!isFeeCollectionEnabled()) {
      return noFee(request, currency);
    }
    return findFee(request, currency)
        .map(config -> calculateFee(request, sourceClient, currency, config))
        .orElseGet(() -> noFee(request, currency));
  }

  boolean isFeeCollectionEnabled() {
    return Boolean.parseBoolean(
        feeProperties.getProperties("SELF_SERVICE_FEE_CONFIG").get("transfer_fee_enabled"));
  }

  private static AccountTransferQuoteResponse noFee(
      AccountTransferPrepareRequest request, String currency) {
    return new AccountTransferQuoteResponse(
        BigDecimal.ZERO, request.getTransferAmount(), currency, "Sin comisión");
  }

  /** Reprices fees that depend on a BCCR rate before a transfer can move funds. */
  @Transactional(readOnly = true)
  public Optional<AccountTransferQuoteResponse> calculateConvertedFeeForConfirmation(
      AccountTransferPrepareRequest request, Client sourceClient) {
    if (!isFeeCollectionEnabled()) {
      return Optional.empty();
    }
    String currency = currencyFor(request);
    return findFee(request, currency)
        .filter(config -> TransferFeeConversion.isRequired(config, currency))
        .map(config -> calculateFee(request, sourceClient, currency, config));
  }

  private static String currencyFor(AccountTransferPrepareRequest request) {
    return StringUtils.defaultIfBlank(request.getCurrencyCode(), "CRC");
  }

  private Optional<SelfServiceTransferFee> findFee(
      AccountTransferPrepareRequest request, String currency) {
    return feeRepository.findByTransferTypeAndCurrencyCodeAndTransferModeAndIsActiveTrue(
        request.getTransferType(),
        currency,
        StringUtils.defaultIfBlank(request.getTransferMode(), "INSTANT"));
  }

  private AccountTransferQuoteResponse calculateFee(
      AccountTransferPrepareRequest request,
      Client sourceClient,
      String currency,
      SelfServiceTransferFee config) {
    BigDecimal fee = BigDecimal.ZERO;
    String feeDescription =
        StringUtils.defaultIfBlank(config.getDescription(), "Comisión de transferencia");

    // 2. Calculate base fee (mirrors confirm logic)
    if ("PERCENTAGE".equalsIgnoreCase(config.getFeeType())) {
      fee =
          request
              .getTransferAmount()
              .multiply(config.getFeeValue())
              .setScale(2, RoundingMode.HALF_UP);
      log.debug(
          "Calculated percentage fee: {} of {} = {}",
          config.getFeeValue(),
          request.getTransferAmount(),
          fee);
    } else { // FIXED
      TransferFeeConversion convertedFee =
          TransferFeeConversion.convert(
              config.getFeeValue(),
              config.getFeeCurrency(),
              currency,
              feeDescription,
              exchangeRateService);
      fee = convertedFee.amount();
      feeDescription = convertedFee.description();
    }

    if (TransferFeeThreshold.isConfigured(config)) {
      BigDecimal thresholdBasis = request.getTransferAmount();
      boolean daily = TransferFeeThreshold.isDaily(config);
      if (daily) {
        if (sourceClient == null) {
          throw new IllegalArgumentException(
              "Source client is required for daily fee calculation.");
        }
        LocalDate today = DateUtils.getLocalDateOfTenant();
        BigDecimal alreadyTransferredToday =
            transferAuditRepository.getDailySinpeMovilTotal(sourceClient.getId(), today);
        if (alreadyTransferredToday != null) {
          thresholdBasis = thresholdBasis.add(alreadyTransferredToday);
        }
      }

      TransferFeeThreshold threshold = TransferFeeThreshold.apply(config, thresholdBasis, fee);
      fee = threshold.feeAmount();
      if (daily && threshold.waived()) {
        feeDescription = TransferFeeThreshold.DAILY_WAIVER_DESCRIPTION;
      }
    }

    BigDecimal total = request.getTransferAmount().add(fee);

    log.info(
        "Fee calculation complete: baseFee={}, finalFee={}, total={}, currency={}",
        config.getFeeValue(),
        fee,
        total,
        currency);

    return new AccountTransferQuoteResponse(fee, total, currency, feeDescription);
  }
}
