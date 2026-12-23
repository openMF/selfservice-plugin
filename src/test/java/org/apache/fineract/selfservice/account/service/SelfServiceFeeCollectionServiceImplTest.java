/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.google.gson.JsonParser;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.Optional;
import org.apache.fineract.exchangerate.domain.BccrExchangeRate;
import org.apache.fineract.exchangerate.service.BccrExchangeRateService;
import org.apache.fineract.infrastructure.core.api.JsonCommand;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResultBuilder;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.portfolio.account.service.AccountTransfersWritePlatformService;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.portfolio.savings.domain.SavingsAccount;
import org.apache.fineract.portfolio.savings.domain.SavingsAccountAssembler;
import org.apache.fineract.selfservice.account.data.AccountTransferPrepareRequest;
import org.apache.fineract.selfservice.account.data.AccountTransferQuoteResponse;
import org.apache.fineract.selfservice.account.data.FeeCollectionRequest;
import org.apache.fineract.selfservice.account.data.FeeCollectionResult;
import org.apache.fineract.selfservice.account.domain.SelfServiceAccountForFeesRepository;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferAudit;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferAuditRepository;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferFee;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferFeeRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

@ExtendWith(MockitoExtension.class)
class SelfServiceFeeCollectionServiceImplTest {

  // UTC+14, far from any usual server zone, so the server clock and the tenant clock always differ
  // by hours.
  private static final String TENANT_TIMEZONE = "Pacific/Kiritimati";
  private static final Long CLIENT_ID = 5L;

  @Mock private BccrExchangeRateService exchangeRateService;
  @Mock private BccrExchangeRate exchangeRate;
  @Mock private SelfServiceAccountForFeesRepository externalServicePropertiesRepository;
  @Mock private SelfServiceTransferFeeRepository feeRepository;
  @Mock private SelfServiceTransferAuditRepository transferAuditRepository;

  @Mock private AccountTransfersWritePlatformService accountTransfersWritePlatformService;
  @Mock private SavingsAccountAssembler savingsAccountAssembler;
  @Mock private SavingsAccount savingsAccount;
  @Mock private Client client;
  @Mock private JdbcTemplate jdbcTemplate;
  @Mock private PlatformTransactionManager transactionManager;
  @Mock private TransactionStatus transactionStatus;

  private SelfServiceFeeCollectionServiceImpl service;

  @BeforeEach
  void setUp() {
    service =
        new SelfServiceFeeCollectionServiceImpl(
            externalServicePropertiesRepository,
            feeRepository,
            transferAuditRepository,
            accountTransfersWritePlatformService,
            null, // savingsAccountRepositoryWrapper
            null, // externalIdFactory
            savingsAccountAssembler,
            null, // loanAssembler
            new FromJsonHelper(),
            jdbcTemplate,
            transactionManager);
    ThreadLocalContextUtil.setTenant(
        new FineractPlatformTenant(1L, "default", "Default", TENANT_TIMEZONE, null));
  }

  @AfterEach
  void tearDown() {
    ThreadLocalContextUtil.reset();
  }

  @Test
  void feeSettingsQueryFailureIsNotAnEmptyConfiguration() {
    var repository = new SelfServiceAccountForFeesRepository(jdbcTemplate);
    doThrow(new DataAccessResourceFailureException("Database unavailable"))
        .when(jdbcTemplate)
        .query(any(String.class), any(RowCallbackHandler.class), eq("SELF_SERVICE_FEE_CONFIG"));

    assertThrows(
        DataAccessResourceFailureException.class,
        () -> repository.getProperties("SELF_SERVICE_FEE_CONFIG"));
  }

  @ParameterizedTest
  @CsvSource({"false, 0, 100", ", 0, 100", "true, 3, 103"})
  void pinQuoteRespectsTenantFeeSetting(String enabled, BigDecimal expectedFee, BigDecimal total) {
    when(externalServicePropertiesRepository.getProperties("SELF_SERVICE_FEE_CONFIG"))
        .thenReturn(enabled == null ? Map.of() : Map.of("transfer_fee_enabled", enabled));
    SelfServiceTransferFee fee = new SelfServiceTransferFee();
    fee.setFeeType("FIXED");
    fee.setFeeCurrency("USD");
    fee.setFeeValue(new BigDecimal("3"));
    lenient()
        .when(
            feeRepository.findByTransferTypeAndCurrencyCodeAndTransferModeAndIsActiveTrue(
                "PIN", "USD", "INMEDIATA"))
        .thenReturn(Optional.of(fee));
    var request = new AccountTransferPrepareRequest();
    request.setTransferType("PIN");
    request.setTransferMode("INMEDIATA");
    request.setCurrencyCode("USD");
    request.setTransferAmount(new BigDecimal("100"));
    var quoteService =
        new AccountTransferQuoteService(
            feeRepository,
            exchangeRateService,
            transferAuditRepository,
            externalServicePropertiesRepository);

    var quote = quoteService.calculateFee(request, client);

    assertEquals(expectedFee, quote.getFeeAmount());
    assertEquals(total, quote.getTotalAmount());
    assertEquals("USD", quote.getCurrencyCode());
    if (expectedFee.signum() == 0) {
      assertTrue(quoteService.calculateConvertedFeeForConfirmation(request, client).isEmpty());
      verifyNoInteractions(feeRepository, exchangeRateService, transferAuditRepository);
    }
  }

  @ParameterizedTest
  @CsvSource({"SINPE_MOVIL, COMPLETED_FEE_FAILED", "PIN, FAILED"})
  void recordsMissingCommissionResourceId(String type, String expectedStatus) {
    when(externalServicePropertiesRepository.getProperties("SELF_SERVICE_FEE_CONFIG"))
        .thenReturn(Map.of("transfer_fee_enabled", "true"));
    when(externalServicePropertiesRepository.getProperties("INSTITUTION_ACCOUNT_FOR_FEES"))
        .thenReturn(
            Map.of(
                "to_office_id",
                "1",
                "to_client_id",
                "2",
                "to_account_type",
                "2",
                "to_account_id_crc",
                "3"));
    when(savingsAccountAssembler.assembleFrom(10L, false)).thenReturn(savingsAccount);
    when(savingsAccount.getId()).thenReturn(10L);
    when(accountTransfersWritePlatformService.create(any(JsonCommand.class)))
        .thenReturn(new CommandProcessingResultBuilder().build());

    var result =
        service.collectFee(
            FeeCollectionRequest.builder()
                .transferType(type)
                .currencyCode("CRC")
                .clientId(CLIENT_ID)
                .transferAmount(new BigDecimal("20000"))
                .confirmedConvertedFee(new BigDecimal("150"))
                .fromOfficeId(1L)
                .fromAccount("10")
                .transferDateForFineract("2026-11-30")
                .dateFormat("yyyy-MM-dd")
                .build());

    assertEquals(FeeCollectionResult.Status.FAILED, result.getStatus());
    var audit = ArgumentCaptor.forClass(SelfServiceTransferAudit.class);
    verify(transferAuditRepository).saveAndFlush(audit.capture());
    assertEquals(expectedStatus, audit.getValue().getStatus());
    assertEquals(new BigDecimal("20000"), audit.getValue().getTransferAmount());
    assertEquals(new BigDecimal("150"), audit.getValue().getFeeAmount());
  }

  @ParameterizedTest
  @CsvSource({"true", "false"})
  void recordsAcceptedSinpeWhenFeeIsDisabledOrUnconfigured(boolean enabled) {
    when(externalServicePropertiesRepository.getProperties("SELF_SERVICE_FEE_CONFIG"))
        .thenReturn(Map.of("transfer_fee_enabled", Boolean.toString(enabled)));
    var result =
        service.collectFee(
            FeeCollectionRequest.builder()
                .transferType("SINPE_MOVIL")
                .currencyCode("CRC")
                .clientId(CLIENT_ID)
                .transferAmount(new BigDecimal("20000"))
                .build());

    assertEquals(FeeCollectionResult.Status.SKIPPED, result.getStatus());
    var audit = ArgumentCaptor.forClass(SelfServiceTransferAudit.class);
    verify(transferAuditRepository).saveAndFlush(audit.capture());
    assertEquals("COMPLETED_FEE_FAILED", audit.getValue().getStatus());
    assertEquals(BigDecimal.ZERO, audit.getValue().getFeeAmount());
    verifyNoInteractions(accountTransfersWritePlatformService);
  }

  @Test
  void skippedAuditRetriesWithZeroFeeAfterRollback() {
    when(externalServicePropertiesRepository.getProperties("SELF_SERVICE_FEE_CONFIG"))
        .thenReturn(Map.of("transfer_fee_enabled", "false"));
    when(transactionManager.getTransaction(any())).thenReturn(transactionStatus);
    when(transferAuditRepository.saveAndFlush(any()))
        .thenThrow(new DataAccessResourceFailureException("write failed"))
        .thenAnswer(invocation -> invocation.getArgument(0));

    var result =
        service.collectFee(
            FeeCollectionRequest.builder()
                .transferType("SINPE_MOVIL")
                .clientId(CLIENT_ID)
                .currencyCode("CRC")
                .clientFeeAmount(BigDecimal.TEN)
                .transferAmount(new BigDecimal("20000"))
                .build());

    assertEquals(FeeCollectionResult.Status.SKIPPED, result.getStatus());
    verify(transactionStatus).setRollbackOnly();
    var audit = ArgumentCaptor.forClass(SelfServiceTransferAudit.class);
    verify(transferAuditRepository, times(2)).saveAndFlush(audit.capture());
    assertEquals(BigDecimal.ZERO, audit.getValue().getFeeAmount());
    assertEquals("COMPLETED_FEE_FAILED", audit.getValue().getStatus());
    verifyNoInteractions(accountTransfersWritePlatformService);
  }

  @Test
  void collectFee_auditRowIsStampedWithTheTenantClock() {
    when(externalServicePropertiesRepository.getProperties("SELF_SERVICE_FEE_CONFIG"))
        .thenReturn(Map.of("transfer_fee_enabled", "true"));
    SelfServiceTransferFee fee = new SelfServiceTransferFee();
    fee.setTransferType("SINPE_MOVIL");
    fee.setFeeType("FIXED");
    fee.setFeeValue(new BigDecimal("150"));
    fee.setFeeCurrency("CRC");
    fee.setThresholdPeriod("DAILY");
    fee.setThresholdAmount(new BigDecimal("100000"));
    when(feeRepository.findByTransferTypeAndCurrencyCodeAndTransferModeAndIsActiveTrue(
            "SINPE_MOVIL", "CRC", "INSTANT"))
        .thenReturn(Optional.of(fee));
    when(transferAuditRepository.getDailySinpeMovilTotal(eq(CLIENT_ID), any()))
        .thenReturn(BigDecimal.ZERO);

    // Under the daily threshold, so the fee is waived and the transfer is audited as COMPLETED.
    service.collectFee(
        FeeCollectionRequest.builder()
            .transferType("SINPE_MOVIL")
            .currencyCode("CRC")
            .transferAmount(new BigDecimal("5000"))
            .clientId(CLIENT_ID)
            .build());

    ArgumentCaptor<LocalDate> queriedDay = ArgumentCaptor.forClass(LocalDate.class);
    verify(transferAuditRepository).getDailySinpeMovilTotal(eq(CLIENT_ID), queriedDay.capture());
    ArgumentCaptor<SelfServiceTransferAudit> audit =
        ArgumentCaptor.forClass(SelfServiceTransferAudit.class);
    verify(transferAuditRepository).saveAndFlush(audit.capture());

    assertEquals("COMPLETED", audit.getValue().getStatus());
    LocalDateTime stored = audit.getValue().getProcessingDate().toLocalDateTime();
    LocalDateTime tenantNow = LocalDateTime.now(ZoneId.of(TENANT_TIMEZONE));
    assertTrue(
        Duration.between(stored, tenantNow).abs().toMinutes() < 1,
        "processingDate " + stored + " should be the tenant's wall clock, about " + tenantNow);
    // The day the row lands on is the day the daily total query counts.
    assertEquals(queriedDay.getValue(), stored.toLocalDate());
  }

  @ParameterizedTest
  @CsvSource({
    "PER_TRANSFER, 99.99, 7, 0",
    "PER_TRANSFER, 100.00, 7, 0",
    "PER_TRANSFER, 100.01, 7, 7",
    "PER_TRANSFER, 100.01, , 3",
    "DAILY, 19.99, 7, 0",
    "DAILY, 20.00, 7, 0",
    "DAILY, 20.01, 7, 7",
    "DAILY, 20.01, , 3"
  })
  void collectFee_matchesQuoteAtThresholdBoundaries(
      String period, BigDecimal amount, BigDecimal thresholdFee, BigDecimal expectedFee) {
    String transferType = "SINPE_MOVIL";
    String currency = "CRC";
    String mode = "INSTANT";
    when(externalServicePropertiesRepository.getProperties("SELF_SERVICE_FEE_CONFIG"))
        .thenReturn(Map.of("transfer_fee_enabled", "true"));
    SelfServiceTransferFee fee = new SelfServiceTransferFee();
    fee.setFeeType("FIXED");
    fee.setFeeValue(new BigDecimal("3"));
    fee.setThresholdPeriod(period);
    fee.setThresholdAmount(new BigDecimal("100"));
    fee.setThresholdFeeValue(thresholdFee);
    when(feeRepository.findByTransferTypeAndCurrencyCodeAndTransferModeAndIsActiveTrue(
            transferType, currency, mode))
        .thenReturn(Optional.of(fee));
    if ("DAILY".equals(period)) {
      when(client.getId()).thenReturn(CLIENT_ID);
      when(transferAuditRepository.getDailySinpeMovilTotal(eq(CLIENT_ID), any()))
          .thenReturn(new BigDecimal("80"));
    }

    assertQuoteAndDebit(transferType, currency, mode, amount, expectedFee, false);
  }

  @ParameterizedTest
  @CsvSource({
    "USD, CRC, 3, 520, 1560",
    "USD, CRC, 3, 520.125, 1560.38",
    "CRC, USD, 1560, 520, 3",
    "CRC, CRC, 3, , 3",
    "USD, USD, 3, , 3"
  })
  void collectFee_matchesQuoteForFixedFeeConversion(
      String feeCurrency,
      String transferCurrency,
      BigDecimal feeAmount,
      BigDecimal sellRate,
      BigDecimal expectedFee) {
    configureFixedPinFee(feeCurrency, transferCurrency, feeAmount, sellRate != null);
    if (sellRate != null) {
      when(exchangeRateService.getLatestRate()).thenReturn(Optional.of(exchangeRate));
      when(exchangeRate.getSellRate()).thenReturn(sellRate);
    }

    assertQuoteAndDebit(
        "PIN",
        transferCurrency,
        "INMEDIATA",
        new BigDecimal("10000"),
        expectedFee,
        sellRate != null);
    if (sellRate == null) {
      verifyNoInteractions(exchangeRateService);
    } else {
      verify(exchangeRateService, times(2)).getLatestRate();
    }
  }

  @ParameterizedTest
  @CsvSource({", Exchange Rate not found", "0, BCCR sell rate must be positive"})
  void invalidRatePreventsAQuoteAndCollectionRequiresAValidatedFee(
      BigDecimal sellRate, String message) {
    configureFixedPinFee("USD", "CRC", new BigDecimal("3"), true);
    if (sellRate == null) {
      when(exchangeRateService.getLatestRate()).thenReturn(Optional.empty());
    } else {
      when(exchangeRateService.getLatestRate()).thenReturn(Optional.of(exchangeRate));
      when(exchangeRate.getSellRate()).thenReturn(sellRate);
    }

    BigDecimal amount = new BigDecimal("10000");
    var quoteRequest = new AccountTransferPrepareRequest();
    quoteRequest.setTransferType("PIN");
    quoteRequest.setCurrencyCode("CRC");
    quoteRequest.setTransferMode("INMEDIATA");
    quoteRequest.setTransferAmount(amount);
    var quoteService =
        new AccountTransferQuoteService(
            feeRepository,
            exchangeRateService,
            transferAuditRepository,
            externalServicePropertiesRepository);
    assertEquals(
        message,
        assertThrows(
                IllegalArgumentException.class,
                () -> quoteService.calculateFee(quoteRequest, client))
            .getMessage());

    var collectionRequest =
        FeeCollectionRequest.builder()
            .transferType("PIN")
            .currencyCode("CRC")
            .transferMode("INMEDIATA")
            .transferAmount(amount)
            .clientId(CLIENT_ID)
            .clientFeeAmount(new BigDecimal("3"))
            .build();
    RuntimeException error =
        assertThrows(RuntimeException.class, () -> service.collectFee(collectionRequest));
    assertEquals(
        "A converted fee must be validated before collection", error.getCause().getMessage());
    verify(exchangeRateService).getLatestRate();
    verifyNoInteractions(accountTransfersWritePlatformService);
  }

  private void configureFixedPinFee(
      String feeCurrency,
      String transferCurrency,
      BigDecimal feeAmount,
      boolean exchangeRateRequired) {
    when(externalServicePropertiesRepository.getProperties("SELF_SERVICE_FEE_CONFIG"))
        .thenReturn(Map.of("transfer_fee_enabled", "true"));
    SelfServiceTransferFee fee = new SelfServiceTransferFee();
    fee.setFeeType("FIXED");
    fee.setFeeCurrency(feeCurrency);
    fee.setFeeValue(feeAmount);
    fee.setExchangeRateRequired(exchangeRateRequired);
    when(feeRepository.findByTransferTypeAndCurrencyCodeAndTransferModeAndIsActiveTrue(
            "PIN", transferCurrency, "INMEDIATA"))
        .thenReturn(Optional.of(fee));
  }

  private void assertQuoteAndDebit(
      String transferType,
      String currency,
      String mode,
      BigDecimal amount,
      BigDecimal expectedFee,
      boolean confirmConvertedFee) {
    // These stubs are used only if the collector attempts a debit.
    lenient()
        .when(externalServicePropertiesRepository.getProperties("INSTITUTION_ACCOUNT_FOR_FEES"))
        .thenReturn(
            Map.of(
                "to_office_id", "1",
                "to_client_id", "2",
                "to_account_type", "2",
                "to_account_id_crc", "3",
                "to_account_id_usd", "4"));
    lenient().when(savingsAccountAssembler.assembleFrom(10L, false)).thenReturn(savingsAccount);
    lenient().when(savingsAccount.getId()).thenReturn(10L);
    lenient()
        .when(accountTransfersWritePlatformService.create(any(JsonCommand.class)))
        .thenReturn(new CommandProcessingResultBuilder().withEntityId(11L).build());

    AccountTransferPrepareRequest quoteRequest = new AccountTransferPrepareRequest();
    quoteRequest.setTransferAmount(amount);
    quoteRequest.setTransferType(transferType);
    quoteRequest.setCurrencyCode(currency);
    quoteRequest.setTransferMode(mode);
    var quoteService =
        new AccountTransferQuoteService(
            feeRepository,
            exchangeRateService,
            transferAuditRepository,
            externalServicePropertiesRepository);
    var quote = quoteService.calculateFee(quoteRequest, client);
    AccountTransferQuoteResponse confirmedFee = null;
    if (confirmConvertedFee) {
      confirmedFee =
          quoteService.calculateConvertedFeeForConfirmation(quoteRequest, client).orElseThrow();
      lenient().when(exchangeRate.getSellRate()).thenReturn(new BigDecimal("999"));
    }
    assertEquals(
        expectedFee.stripTrailingZeros(), quote.getFeeAmount().stripTrailingZeros(), "Quoted fee");

    FeeCollectionResult result =
        service.collectFee(
            FeeCollectionRequest.builder()
                .transferAmount(amount)
                .transferType(transferType)
                .currencyCode(currency)
                .transferMode(mode)
                .clientId(CLIENT_ID)
                .fromOfficeId(1L)
                .fromAccount("10")
                .fromAccountType(2)
                .transferDateForFineract("2026-11-30")
                .dateFormat("yyyy-MM-dd")
                .locale("en")
                .confirmedConvertedFee(confirmedFee == null ? null : confirmedFee.getFeeAmount())
                .confirmedConvertedFeeDescription(
                    confirmedFee == null ? null : confirmedFee.getFeeDescription())
                .build());
    assertEquals(
        expectedFee.stripTrailingZeros(),
        result.getFeeAmount().stripTrailingZeros(),
        "Collector fee");

    if (expectedFee.signum() == 0) {
      assertEquals(FeeCollectionResult.Status.SKIPPED, result.getStatus());
      verify(accountTransfersWritePlatformService, never()).create(any(JsonCommand.class));
    } else {
      assertEquals(FeeCollectionResult.Status.COMPLETED, result.getStatus());
      ArgumentCaptor<JsonCommand> debit = ArgumentCaptor.forClass(JsonCommand.class);
      verify(accountTransfersWritePlatformService).create(debit.capture());
      BigDecimal debitAmount =
          JsonParser.parseString(debit.getValue().json())
              .getAsJsonObject()
              .get("transferAmount")
              .getAsBigDecimal();
      assertEquals(
          expectedFee.stripTrailingZeros(),
          debitAmount.stripTrailingZeros(),
          "Amount sent to Fineract");
    }

    ArgumentCaptor<SelfServiceTransferAudit> audit =
        ArgumentCaptor.forClass(SelfServiceTransferAudit.class);
    verify(transferAuditRepository).saveAndFlush(audit.capture());
    assertEquals(
        expectedFee.stripTrailingZeros(),
        audit.getValue().getFeeAmount().stripTrailingZeros(),
        "Audited fee");
  }
}
