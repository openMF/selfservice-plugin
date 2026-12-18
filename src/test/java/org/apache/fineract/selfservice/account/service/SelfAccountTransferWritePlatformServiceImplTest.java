/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.apache.fineract.infrastructure.configuration.domain.ConfigurationDomainService;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResultBuilder;
import org.apache.fineract.infrastructure.core.domain.ExternalId;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.exception.GeneralPlatformDomainRuleException;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.infrastructure.core.service.ExternalIdFactory;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.infrastructure.core.service.TransactionDateManagementService;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.organisation.monetary.domain.MonetaryCurrency;
import org.apache.fineract.organisation.office.domain.Office;
import org.apache.fineract.organisation.office.service.OfficeReadPlatformService;
import org.apache.fineract.portfolio.account.service.AccountTransfersReadPlatformService;
import org.apache.fineract.portfolio.account.service.AccountTransfersWritePlatformService;
import org.apache.fineract.portfolio.client.data.ClientData;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.portfolio.client.domain.LegalForm;
import org.apache.fineract.portfolio.client.service.ClientReadPlatformService;
import org.apache.fineract.portfolio.loanaccount.service.LoanAssembler;
import org.apache.fineract.portfolio.savings.domain.SavingsAccount;
import org.apache.fineract.portfolio.savings.domain.SavingsAccountAssembler;
import org.apache.fineract.portfolio.savings.domain.SavingsAccountRepositoryWrapper;
import org.apache.fineract.portfolio.savings.domain.SavingsAccountTransactionRepository;
import org.apache.fineract.portfolio.savings.exception.SavingsAccountNotFoundException;
import org.apache.fineract.portfolio.savings.service.SavingsAccountReadPlatformService;
import org.apache.fineract.selfservice.account.data.AccountTransferConfirmRequest;
import org.apache.fineract.selfservice.account.data.AccountTransferConfirmResponse;
import org.apache.fineract.selfservice.account.data.AccountTransferPrepareRequest;
import org.apache.fineract.selfservice.account.data.AccountTransferQuoteResponse;
import org.apache.fineract.selfservice.account.data.FeeCollectionRequest;
import org.apache.fineract.selfservice.account.data.FeeCollectionResult;
import org.apache.fineract.selfservice.account.data.PaymentDetailUpdateRequest;
import org.apache.fineract.selfservice.account.data.ResendOtpRequest;
import org.apache.fineract.selfservice.account.data.SelfAccountTemplateData;
import org.apache.fineract.selfservice.account.data.SelfAccountTransferDataValidator;
import org.apache.fineract.selfservice.account.data.SinpeTransferRequest;
import org.apache.fineract.selfservice.account.domain.SelfServiceAccountForFeesRepository;
import org.apache.fineract.selfservice.account.domain.SelfServiceAccountTransferRepository;
import org.apache.fineract.selfservice.account.domain.SelfServiceSameBankTransferAuditRepository;
import org.apache.fineract.selfservice.account.domain.SelfServiceSinpeTransfer;
import org.apache.fineract.selfservice.account.domain.SelfServiceSinpeTransferRepository;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferApproval;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferApprovalRepository;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferAudit;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferAuditRepository;
import org.apache.fineract.selfservice.account.exception.BeneficiaryTransferLimitExceededException;
import org.apache.fineract.selfservice.account.exception.DailyTPTTransactionAmountLimitExceededException;
import org.apache.fineract.selfservice.account.exception.SinpeGatewayRejectedException;
import org.apache.fineract.selfservice.account.exception.SinpeGatewayUncertainOutcomeException;
import org.apache.fineract.selfservice.notification.NotificationCooldownCache;
import org.apache.fineract.selfservice.notification.SelfServiceNotificationEvent;
import org.apache.fineract.selfservice.notification.util.NotificationDeliveryModeUtil;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRegistration;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRegistrationRepository;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRequestType;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;
import org.apache.fineract.selfservice.stepup.exception.StepUpException;
import org.apache.fineract.selfservice.stepup.service.StepUpGuard;
import org.apache.fineract.selfservice.stepup.service.StepUpPayloadHasher;
import org.apache.fineract.selfservice.stepup.service.StepUpTransferPayloads;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserClientMapping;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.env.Environment;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SelfAccountTransferWritePlatformServiceImplTest {

  private static final Long USER_ID = 99L;
  private static final Long OWN_CLIENT_ID = 101L;
  private static final Long SECOND_CLIENT_ID = 202L;
  private static final Long FOREIGN_CLIENT_ID = 303L;
  private static final Long SAVINGS_ID = 11L;
  private static final String OTP = "123456";
  private static final String IBAN = "CR05015202001026284066";
  private static final LocalDateTime TEST_NOW = LocalDateTime.of(2026, 1, 2, 10, 0, 0);
  private static final String TEST_FINERACT_DATE = "02 January 2026";

  @Mock private PlatformSelfServiceSecurityContext context;
  @Mock private AccountTransferQuoteService quoteService;
  @Mock private SinpeExternalApiClient sinpeExternalApiClient;
  @Mock private SelfServiceRegistrationRepository registrationRepository;
  @Mock private ApplicationEventPublisher applicationEventPublisher;
  @Mock private Environment env;
  @Mock private FromJsonHelper fromApiJsonHelper;
  @Mock private NotificationCooldownCache notificationCooldownCache;
  @Mock private AccountTransfersWritePlatformService accountTransfersWritePlatformService;
  @Mock private ExternalIdFactory externalIdFactory;
  @Mock private SelfAccountTransferDataValidator dataValidator;
  @Mock private SelfBeneficiariesTPTReadPlatformService tptBeneficiaryReadPlatformService;
  @Mock private ConfigurationDomainService configurationDomainService;
  @Mock private AccountTransfersReadPlatformService accountTransfersReadPlatformService;
  @Mock private ClientReadPlatformService clientReadPlatformService;
  @Mock private OfficeReadPlatformService officeReadPlatformService;
  @Mock private PinExternalTransferService pinExternalTransferService;
  @Mock private SelfServiceAccountForFeesRepository externalServicePropertiesRepository;
  @Mock private JdbcTemplate jdbcTemplate;
  @Mock private SavingsAccountAssembler savingsAccountAssembler;
  @Mock private LoanAssembler loanAssembler;
  @Mock private SavingsAccountRepositoryWrapper savingsAccountRepositoryWrapper;
  @Mock private SelfServiceSameBankTransferAuditRepository sameBankTransferAuditRepository;
  @Mock private SavingsAccountTransactionRepository savingsAccountTransactionRepository;
  @Mock private SelfServiceAccountTransferRepository selfServiceAccountTransferRepository;
  @Mock private SelfServiceTransferAuditRepository transferAuditRepository;
  @Mock private SelfServiceSinpeTransferRepository sinpeTransferRepository;
  @Mock private SelfServiceFeeCollectionService feeCollectionService;
  @Mock private TransactionDateUtil transactionDateUtil;
  @Mock private TransactionDateManagementService transactionDateManagementService;
  @Mock private HttpServletRequest httpRequest;
  @Mock private NotificationDeliveryModeUtil notificationDeliveryModeUtil;
  @Mock private StepUpGuard stepUpGuard;
  @Mock private SelfServiceTransferApprovalRepository transferApprovalRepository;
  @Mock private AppSelfServiceUserRepository appSelfServiceUserRepository;
  @Mock private TransactionTemplate transactionTemplate;
  @Mock private PlatformTransactionManager transactionManager;
  @Mock private SavingsAccountReadPlatformService savingsAccountReadPlatformService;
  @Mock private PaymentDetailService paymentDetailService;

  @InjectMocks private SelfAccountTransferWritePlatformServiceImpl service;

  private AppSelfServiceUser user;
  private Client ownClient;
  private Client secondClient;
  private Client foreignClient;

  @BeforeEach
  void setUp() {
    user = mock(AppSelfServiceUser.class);
    ownClient = client(OWN_CLIENT_ID);
    secondClient = client(SECOND_CLIENT_ID);
    foreignClient = client(FOREIGN_CLIENT_ID);

    lenient().when(context.authenticatedSelfServiceUser()).thenReturn(user);
    lenient().when(user.getId()).thenReturn(USER_ID);
    lenient().when(user.getUsername()).thenReturn("selfuser");
    lenient().when(user.getEmail()).thenReturn("self@example.test");
    lenient().when(user.getFirstname()).thenReturn("Self");
    lenient().when(user.getLastname()).thenReturn("User");
    Set<AppSelfServiceUserClientMapping> defaultMappings = mappings(ownClient);
    lenient().when(user.getAppUserClientMappings()).thenReturn(defaultMappings);
    lenient().when(httpRequest.getRemoteAddr()).thenReturn("127.0.0.1");
    lenient().when(transactionDateUtil.getCurrentTenantLocalDateTime()).thenReturn(TEST_NOW);
    lenient()
        .when(transactionDateUtil.getCurrentDateForFineract(anyString(), anyString()))
        .thenReturn(TEST_FINERACT_DATE);
    lenient().when(notificationDeliveryModeUtil.determineMode(any(), any())).thenReturn(true);
    lenient().when(transactionTemplate.getTransactionManager()).thenReturn(transactionManager);
    lenient()
        .when(sinpeTransferRepository.transitionStatus(any(), any(), any(), any()))
        .thenReturn(1);
    ThreadLocalContextUtil.setTenant(
        new FineractPlatformTenant(1L, "default", "Default", "UTC", null));
  }

  @AfterEach
  void tearDown() {
    ThreadLocalContextUtil.reset();
  }

  @Test
  void prepareTransfer_acceptsOwnedSourceAccount() throws Exception {
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, ownSavings);
    when(quoteService.calculateFee(any(), any(Client.class)))
        .thenReturn(
            new AccountTransferQuoteResponse(BigDecimal.ZERO, BigDecimal.TEN, "CRC", "fee"));

    assertDoesNotThrow(() -> service.prepareTransfer(prepareRequest(String.valueOf(SAVINGS_ID))));

    verify(quoteService).calculateFee(any(AccountTransferPrepareRequest.class), eq(ownClient));
    verify(ownSavings).getWithdrawableBalance();
  }

  @Test
  void prepareTransfer_rejectsForeignSourceBeforeSideEffects() throws Exception {
    SavingsAccount foreignSavings =
        savingsAccount(SAVINGS_ID, foreignClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, foreignSavings);

    assertThrows(
        PlatformApiDataValidationException.class,
        () -> service.prepareTransfer(prepareRequest(String.valueOf(SAVINGS_ID))));

    verify(foreignSavings, never()).getWithdrawableBalance();
    verifyNoInteractions(
        quoteService,
        pinExternalTransferService,
        sinpeExternalApiClient,
        registrationRepository,
        feeCollectionService,
        accountTransfersWritePlatformService,
        applicationEventPublisher);
  }

  @Test
  void prepareTransfer_rejectsMissingSourceBeforeAccountResolutionOrSideEffects() throws Exception {
    AccountTransferPrepareRequest request = prepareRequest(null);

    PlatformApiDataValidationException exception =
        assertThrows(
            PlatformApiDataValidationException.class, () -> service.prepareTransfer(request));

    assertEquals(
        "validation.msg.accounttransfer.fromAccount.cannot.be.blank", errorCodes(exception));
    verifyNoInteractions(
        savingsAccountAssembler,
        savingsAccountRepositoryWrapper,
        quoteService,
        registrationRepository,
        accountTransfersWritePlatformService,
        applicationEventPublisher);
  }

  @Test
  void prepareTransfer_rejectsMissingZeroOrNegativeAmountBeforeAccountResolution() {
    PlatformApiDataValidationException missing =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.prepareTransfer(requestWithAmount(null)));
    PlatformApiDataValidationException zero =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.prepareTransfer(requestWithAmount(BigDecimal.ZERO)));
    PlatformApiDataValidationException negative =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.prepareTransfer(requestWithAmount(new BigDecimal("-5"))));

    assertEquals(
        "validation.msg.accounttransfer.transferAmount.cannot.be.blank", errorCodes(missing));
    assertEquals(
        "validation.msg.accounttransfer.transferAmount.not.greater.than.zero", errorCodes(zero));
    assertEquals(
        "validation.msg.accounttransfer.transferAmount.not.greater.than.zero",
        errorCodes(negative));
    verifyNoInteractions(savingsAccountAssembler, savingsAccountRepositoryWrapper, quoteService);
  }

  @Test
  void prepareTransfer_rejectsBlankDestinationBeforeAccountResolution() {
    AccountTransferPrepareRequest request = prepareRequest(String.valueOf(SAVINGS_ID));
    request.setToAccount("   ");

    PlatformApiDataValidationException exception =
        assertThrows(
            PlatformApiDataValidationException.class, () -> service.prepareTransfer(request));

    assertEquals("validation.msg.accounttransfer.toAccount.cannot.be.blank", errorCodes(exception));
    verifyNoInteractions(savingsAccountAssembler, savingsAccountRepositoryWrapper, quoteService);
  }

  @Test
  void prepareAndQuote_rejectALoanAsTheSameBankDestinationBeforeAccountResolution() {
    AccountTransferPrepareRequest request = prepareRequest(String.valueOf(SAVINGS_ID));
    request.setToAccountType(1);

    PlatformApiDataValidationException prepare =
        assertThrows(
            PlatformApiDataValidationException.class, () -> service.prepareTransfer(request));
    PlatformApiDataValidationException quote =
        assertThrows(
            PlatformApiDataValidationException.class, () -> service.quoteTransfer(request));

    assertEquals("validation.msg.accounttransfer.toAccountType.not.supported", errorCodes(prepare));
    assertEquals("validation.msg.accounttransfer.toAccountType.not.supported", errorCodes(quote));
    verifyNoInteractions(
        savingsAccountAssembler, savingsAccountRepositoryWrapper, loanAssembler, quoteService);
  }

  @Test
  void prepareTransfer_stillAcceptsASameBankRequestWithoutADestinationType() throws Exception {
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, ownSavings);
    AccountTransferPrepareRequest request = prepareRequest(String.valueOf(SAVINGS_ID));
    request.setToAccountType(null);

    assertDoesNotThrow(() -> service.prepareTransfer(request));
  }

  @Test
  void prepareTransfer_reportsEveryInvalidFieldAtOnce() {
    AccountTransferPrepareRequest request = prepareRequest(null);
    request.setToAccount(null);
    request.setTransferAmount(null);

    PlatformApiDataValidationException exception =
        assertThrows(
            PlatformApiDataValidationException.class, () -> service.prepareTransfer(request));

    assertEquals(
        "validation.msg.accounttransfer.transferAmount.cannot.be.blank,"
            + "validation.msg.accounttransfer.toAccount.cannot.be.blank,"
            + "validation.msg.accounttransfer.fromAccount.cannot.be.blank",
        errorCodes(exception));
  }

  @Test
  void prepareTransfer_reportsEveryBlankFieldAtOnce() {
    AccountTransferPrepareRequest request = prepareRequest(" ");
    request.setToAccount("");
    request.setTransferAmount(BigDecimal.ZERO);

    PlatformApiDataValidationException exception =
        assertThrows(
            PlatformApiDataValidationException.class, () -> service.prepareTransfer(request));

    assertEquals(
        "validation.msg.accounttransfer.transferAmount.not.greater.than.zero,"
            + "validation.msg.accounttransfer.toAccount.cannot.be.blank,"
            + "validation.msg.accounttransfer.fromAccount.cannot.be.blank",
        errorCodes(exception));
    verifyNoInteractions(savingsAccountAssembler, savingsAccountRepositoryWrapper, quoteService);
  }

  @Test
  void prepareTransfer_acceptsAnAmountBeyondTheDoubleRange() {
    // DataValidatorBuilder.positiveAmount() would throw a NumberFormatException for this amount.
    AccountTransferPrepareRequest request = requestWithAmount(new BigDecimal("1E+400"));
    request.setToAccount(null);

    PlatformApiDataValidationException exception =
        assertThrows(
            PlatformApiDataValidationException.class, () -> service.prepareTransfer(request));

    assertEquals("validation.msg.accounttransfer.toAccount.cannot.be.blank", errorCodes(exception));
  }

  @Test
  @SuppressWarnings("unchecked")
  void prepareTransfer_sinpeMovilWithToPhoneNumberAndNullToAccount_succeeds() {
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, ownSavings);
    when(quoteService.calculateFee(any(), any(Client.class)))
        .thenReturn(
            new AccountTransferQuoteResponse(BigDecimal.ZERO, BigDecimal.TEN, "CRC", "fee"));

    AccountTransferPrepareRequest request = prepareRequest(String.valueOf(SAVINGS_ID));
    request.setTransferType("SINPE_MOVIL");
    request.setToAccount(null);
    request.setToPhoneNumber("88887777");

    Object result = service.prepareTransfer(request);

    Map<String, Object> response = (Map<String, Object>) result;
    assertEquals("PREPARED", response.get("status"));
    assertEquals("88887777", response.get("toAccount"));
    assertEquals("88887777", response.get("toPhoneNumber"));
    verify(tptBeneficiaryReadPlatformService).isBeneficiaryRegistered(USER_ID, "88887777");
  }

  @Test
  void prepareTransfer_sinpeMovilWithBothDestinationFieldsBlank_throwsValidationException() {
    AccountTransferPrepareRequest request = prepareRequest(String.valueOf(SAVINGS_ID));
    request.setTransferType("SINPE_MOVIL");
    request.setToAccount("   ");
    request.setToPhoneNumber("");

    PlatformApiDataValidationException exception =
        assertThrows(
            PlatformApiDataValidationException.class, () -> service.prepareTransfer(request));

    assertEquals(
        "validation.msg.accounttransfer.toPhoneNumber.cannot.be.blank", errorCodes(exception));
    verifyNoInteractions(savingsAccountAssembler, savingsAccountRepositoryWrapper, quoteService);
  }

  @Test
  void quoteTransfer_rejectsMissingZeroOrNegativeAmountBeforeFeeCalculation() {
    PlatformApiDataValidationException missing =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.quoteTransfer(requestWithAmount(null)));
    PlatformApiDataValidationException zero =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.quoteTransfer(requestWithAmount(BigDecimal.ZERO)));
    PlatformApiDataValidationException negative =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.quoteTransfer(requestWithAmount(new BigDecimal("-5"))));

    assertEquals(
        "validation.msg.accounttransfer.transferAmount.cannot.be.blank", errorCodes(missing));
    assertEquals(
        "validation.msg.accounttransfer.transferAmount.not.greater.than.zero", errorCodes(zero));
    assertEquals(
        "validation.msg.accounttransfer.transferAmount.not.greater.than.zero",
        errorCodes(negative));
    verifyNoInteractions(savingsAccountAssembler, savingsAccountRepositoryWrapper, quoteService);
  }

  @Test
  void quoteTransfer_doesNotRequireToAccount() {
    // SINPE Movil quotes send the destination in toPhoneNumber, so toAccount stays optional.
    AccountTransferPrepareRequest request = requestWithAmount(new BigDecimal("-5"));
    request.setToAccount(null);

    PlatformApiDataValidationException exception =
        assertThrows(
            PlatformApiDataValidationException.class, () -> service.quoteTransfer(request));

    assertEquals(
        "validation.msg.accounttransfer.transferAmount.not.greater.than.zero",
        errorCodes(exception));
  }

  @Test
  void quoteTransfer_sinpeMovilWithBothDestinationFieldsBlank_rejectsBeforeFeeCalculationOrOtp() {
    AccountTransferPrepareRequest request = prepareRequest(String.valueOf(SAVINGS_ID));
    request.setTransferType("SINPE_MOVIL");
    request.setToAccount("   ");
    request.setToPhoneNumber("");

    PlatformApiDataValidationException exception =
        assertThrows(
            PlatformApiDataValidationException.class, () -> service.quoteTransfer(request));

    assertEquals(
        "validation.msg.accounttransfer.toPhoneNumber.cannot.be.blank", errorCodes(exception));
    verifyNoInteractions(
        savingsAccountAssembler,
        savingsAccountRepositoryWrapper,
        quoteService,
        registrationRepository,
        applicationEventPublisher);
  }

  @Test
  void quoteTransfer_sinpeMovil_usesToPhoneNumberAndFallsBackToToAccount() {
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, ownSavings);
    when(quoteService.calculateFee(any(), any(Client.class)))
        .thenReturn(
            new AccountTransferQuoteResponse(BigDecimal.ZERO, BigDecimal.TEN, "CRC", "fee"));
    when(registrationRepository.markOldOtpsAsConsumed(
            eq(OWN_CLIENT_ID),
            eq("selfuser"),
            eq(SelfServiceRequestType.ACCOUNT_TRANSFER),
            any(LocalDateTime.class)))
        .thenReturn(0);

    AccountTransferPrepareRequest withPhone = prepareRequest(String.valueOf(SAVINGS_ID));
    withPhone.setTransferType("SINPE_MOVIL");
    withPhone.setToAccount(null);
    withPhone.setToPhoneNumber("88887777");
    service.quoteTransfer(withPhone);

    AccountTransferPrepareRequest legacyWithToAccount = prepareRequest(String.valueOf(SAVINGS_ID));
    legacyWithToAccount.setTransferType("SINPE_MOVIL");
    legacyWithToAccount.setToPhoneNumber(null);
    legacyWithToAccount.setToAccount("77776666");
    service.quoteTransfer(legacyWithToAccount);

    ArgumentCaptor<SelfServiceRegistration> registrationCaptor =
        ArgumentCaptor.forClass(SelfServiceRegistration.class);
    verify(registrationRepository, times(2)).saveAndFlush(registrationCaptor.capture());
    List<SelfServiceRegistration> saved = registrationCaptor.getAllValues();
    assertEquals("88887777", saved.get(0).getMobileNumber());
    assertEquals("77776666", saved.get(1).getMobileNumber());
  }

  @Test
  void quoteTransfer_acceptsExternalIdSourceAccount() throws Exception {
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    externalSourceAccount("SRC-EXT", ownSavings);
    when(quoteService.calculateFee(any(), any(Client.class)))
        .thenReturn(
            new AccountTransferQuoteResponse(BigDecimal.ZERO, BigDecimal.TEN, "CRC", "fee"));
    when(registrationRepository.markOldOtpsAsConsumed(
            eq(OWN_CLIENT_ID),
            eq("selfuser"),
            eq(SelfServiceRequestType.ACCOUNT_TRANSFER),
            any(LocalDateTime.class)))
        .thenReturn(0);

    Object response = assertDoesNotThrow(() -> service.quoteTransfer(prepareRequest("SRC-EXT")));

    verify(quoteService).calculateFee(any(AccountTransferPrepareRequest.class), eq(ownClient));
    verify(registrationRepository).saveAndFlush(any(SelfServiceRegistration.class));
    verify(applicationEventPublisher).publishEvent(any());
    assertFalse(response.toString().toLowerCase().contains("otp"));
  }

  @Test
  void quoteTransfer_acceptsSourceMappedToSecondClientAndUsesSecondClientForOtp() throws Exception {
    useClientMappings(ownClient, secondClient);
    when(ownClient.getMobileNo()).thenReturn("11111111");
    when(secondClient.getMobileNo()).thenReturn("22222222");
    SavingsAccount secondClientSavings =
        savingsAccount(SAVINGS_ID, secondClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, secondClientSavings);
    when(quoteService.calculateFee(any(), any(Client.class)))
        .thenReturn(
            new AccountTransferQuoteResponse(BigDecimal.ZERO, BigDecimal.TEN, "CRC", "fee"));
    when(registrationRepository.markOldOtpsAsConsumed(
            eq(SECOND_CLIENT_ID),
            eq("selfuser"),
            eq(SelfServiceRequestType.ACCOUNT_TRANSFER),
            any(LocalDateTime.class)))
        .thenReturn(0);

    assertDoesNotThrow(() -> service.quoteTransfer(prepareRequest(String.valueOf(SAVINGS_ID))));

    verify(quoteService).calculateFee(any(AccountTransferPrepareRequest.class), eq(secondClient));
    verify(registrationRepository)
        .markOldOtpsAsConsumed(
            eq(SECOND_CLIENT_ID),
            eq("selfuser"),
            eq(SelfServiceRequestType.ACCOUNT_TRANSFER),
            any(LocalDateTime.class));
    verify(registrationRepository, never())
        .markOldOtpsAsConsumed(
            eq(OWN_CLIENT_ID),
            eq("selfuser"),
            eq(SelfServiceRequestType.ACCOUNT_TRANSFER),
            any(LocalDateTime.class));
    ArgumentCaptor<SelfServiceRegistration> registrationCaptor =
        ArgumentCaptor.forClass(SelfServiceRegistration.class);
    verify(registrationRepository).saveAndFlush(registrationCaptor.capture());
    assertEquals(SECOND_CLIENT_ID, registrationCaptor.getValue().getClient().getId());
    ArgumentCaptor<SelfServiceNotificationEvent> eventCaptor =
        ArgumentCaptor.forClass(SelfServiceNotificationEvent.class);
    verify(applicationEventPublisher).publishEvent(eventCaptor.capture());
    SelfServiceNotificationEvent event = eventCaptor.getValue();
    assertEquals("22222222", event.getMobileNumber());
  }

  @Test
  void quoteTransfer_rejectsForeignSourceBeforeOtpGeneration() throws Exception {
    SavingsAccount foreignSavings =
        savingsAccount(SAVINGS_ID, foreignClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, foreignSavings);

    assertThrows(
        PlatformApiDataValidationException.class,
        () -> service.quoteTransfer(prepareRequest(String.valueOf(SAVINGS_ID))));

    verify(foreignSavings, never()).getWithdrawableBalance();
    verifyNoInteractions(quoteService, registrationRepository, applicationEventPublisher);
  }

  @Test
  void quoteTransfer_rejectsForeignExternalIdBeforeOtpGeneration() throws Exception {
    SavingsAccount foreignSavings =
        savingsAccount(SAVINGS_ID, foreignClient, new BigDecimal("100.00"));
    externalSourceAccount("FOREIGN-EXT", foreignSavings);

    assertThrows(
        PlatformApiDataValidationException.class,
        () -> service.quoteTransfer(prepareRequest("FOREIGN-EXT")));

    verify(foreignSavings, never()).getWithdrawableBalance();
    verifyNoInteractions(quoteService, registrationRepository, applicationEventPublisher);
  }

  @Test
  void resolveAccountId_unknownSavingsExternalId_isNotFound() {
    ExternalId externalId = ExternalIdFactory.produce("NO-SUCH-ACCT");
    when(externalIdFactory.create("NO-SUCH-ACCT")).thenReturn(externalId);
    when(savingsAccountRepositoryWrapper.findIdByExternalId(externalId)).thenReturn(null);

    assertThrows(
        SavingsAccountNotFoundException.class,
        () -> ReflectionTestUtils.invokeMethod(service, "resolveAccountId", "NO-SUCH-ACCT", 2));

    verify(savingsAccountRepositoryWrapper, never()).findOneWithNotFoundDetection(any(Long.class));
  }

  @Test
  void quoteTransfer_rejectsInvalidIdentifierWithSafeSourceErrorBeforeOtpGeneration()
      throws Exception {
    when(externalIdFactory.create("%%%"))
        .thenThrow(new PlatformApiDataValidationException(List.of()));

    PlatformApiDataValidationException exception =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.quoteTransfer(prepareRequest("%%%")));

    assertEquals(
        "validation.msg.accounttransfer.fromAccount.invalid.source.account",
        exception.getErrors().get(0).getUserMessageGlobalisationCode());
    assertEquals("fromAccount", exception.getErrors().get(0).getParameterName());
    verifyNoInteractions(quoteService, registrationRepository, applicationEventPublisher);
  }

  @Test
  void quoteTransfer_acceptsIbanSourceMappedToSecondClient() throws Exception {
    useClientMappings(ownClient, secondClient);
    SavingsAccount secondClientSavings =
        savingsAccount(SAVINGS_ID, secondClient, new BigDecimal("100.00"));
    externalSourceAccount(IBAN, secondClientSavings);
    when(quoteService.calculateFee(any(), any(Client.class)))
        .thenReturn(
            new AccountTransferQuoteResponse(BigDecimal.ZERO, BigDecimal.TEN, "CRC", "fee"));
    when(registrationRepository.markOldOtpsAsConsumed(
            eq(SECOND_CLIENT_ID),
            eq("selfuser"),
            eq(SelfServiceRequestType.ACCOUNT_TRANSFER),
            any(LocalDateTime.class)))
        .thenReturn(0);

    assertDoesNotThrow(() -> service.quoteTransfer(prepareRequest(IBAN)));

    verify(quoteService).calculateFee(any(AccountTransferPrepareRequest.class), eq(secondClient));
    ArgumentCaptor<SelfServiceRegistration> registrationCaptor =
        ArgumentCaptor.forClass(SelfServiceRegistration.class);
    verify(registrationRepository).saveAndFlush(registrationCaptor.capture());
    assertEquals(SECOND_CLIENT_ID, registrationCaptor.getValue().getClient().getId());
  }

  @Test
  void confirmTransfer_acceptsOwnedSourceAndContinuesToPinProvider() throws Exception {
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, ownSavings);
    SelfServiceRegistration registration = validOtpRegistration();
    when(registrationRepository.findUserOtps(
            OWN_CLIENT_ID, "selfuser", SelfServiceRequestType.ACCOUNT_TRANSFER, OTP))
        .thenReturn(List.of(registration));
    when(quoteService.calculateFee(any(), any(Client.class)))
        .thenReturn(
            new AccountTransferQuoteResponse(BigDecimal.ZERO, BigDecimal.TEN, "CRC", "fee"));
    when(pinExternalTransferService.getAccountInfo("DEST-IBAN"))
        .thenReturn(
            "{\"holder\":\"Receiver\",\"holderId\":\"1\",\"holderIdType\":1,\"currencyCode\":\"CRC\"}");
    when(pinExternalTransferService.executePinTransfer(any()))
        .thenReturn(
            "{\"operationId\":\"op-1\",\"amount\":10,\"currency\":\"CRC\",\"stateCode\":32}");
    when(feeCollectionService.collectFee(any()))
        .thenReturn(
            FeeCollectionResult.builder()
                .successful(true)
                .status(FeeCollectionResult.Status.SKIPPED)
                .feeAmount(BigDecimal.ZERO)
                .currency("CRC")
                .build());

    assertDoesNotThrow(() -> service.confirmTransfer(confirmRequest("PIN"), httpRequest));

    verify(registration).markConsumed();
    verify(registrationRepository).saveAndFlush(registration);
    verify(pinExternalTransferService).executePinTransfer(any());
    verify(feeCollectionService).collectFee(any());
    verify(applicationEventPublisher).publishEvent(any());
  }

  @Test
  void confirmTransfer_requiresAFreshQuoteBeforeAnyDebitWhenTheConvertedFeeChanges() {
    numericSourceAccount(SAVINGS_ID, savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("3000")));
    AccountTransferConfirmRequest request = confirmRequest("PIN");
    request.setFeeAmount(new BigDecimal("1560"));
    when(quoteService.calculateConvertedFeeForConfirmation(request, ownClient))
        .thenReturn(
            Optional.of(
                new AccountTransferQuoteResponse(
                    new BigDecimal("1590"), new BigDecimal("1600"), "CRC", "converted fee")));

    var error =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.confirmTransfer(request, httpRequest));

    assertEquals("feeAmount", error.getErrors().getFirst().getParameterName());
    assertEquals(
        "validation.msg.accounttransfer.feeAmount.fee.reconfirmation.required",
        error.getErrors().getFirst().getUserMessageGlobalisationCode());
    verifyNoInteractions(
        stepUpGuard,
        registrationRepository,
        pinExternalTransferService,
        accountTransfersWritePlatformService,
        feeCollectionService);
  }

  @Test
  void confirmTransfer_passesTheServerValidatedConvertedFeeToCollection() throws Exception {
    numericSourceAccount(SAVINGS_ID, savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("3000")));
    SelfServiceRegistration registration = validOtpRegistration();
    when(registrationRepository.findUserOtps(
            OWN_CLIENT_ID, "selfuser", SelfServiceRequestType.ACCOUNT_TRANSFER, OTP))
        .thenReturn(List.of(registration));
    AccountTransferConfirmRequest request = confirmRequest("PIN");
    request.setFeeAmount(new BigDecimal("1590.0"));
    BigDecimal convertedFee = new BigDecimal("1590.00");
    when(quoteService.calculateConvertedFeeForConfirmation(request, ownClient))
        .thenReturn(
            Optional.of(
                new AccountTransferQuoteResponse(
                    convertedFee, new BigDecimal("1600"), "CRC", "converted fee")));
    when(pinExternalTransferService.getAccountInfo("DEST-IBAN"))
        .thenReturn(
            """
            {"holder":"Receiver","holderId":"1","holderIdType":1,"currencyCode":"CRC"}
            """);
    when(pinExternalTransferService.executePinTransfer(any()))
        .thenReturn(
            """
            {"operationId":"op-1","amount":10,"currency":"CRC","stateCode":32}
            """);
    when(feeCollectionService.collectFee(any()))
        .thenReturn(
            FeeCollectionResult.builder()
                .successful(true)
                .status(FeeCollectionResult.Status.COMPLETED)
                .feeAmount(convertedFee)
                .currency("CRC")
                .build());

    service.confirmTransfer(request, httpRequest);

    ArgumentCaptor<FeeCollectionRequest> debit =
        ArgumentCaptor.forClass(FeeCollectionRequest.class);
    verify(feeCollectionService).collectFee(debit.capture());
    assertEquals(convertedFee, debit.getValue().getConfirmedConvertedFee());
    assertEquals("converted fee", debit.getValue().getConfirmedConvertedFeeDescription());
  }

  /**
   * MX-503: once the gateway accepted the transfer, an answer that is not JSON must not fail the
   * confirm, or the rollback would free the consumed OTP for a second send.
   */
  @Test
  void confirmTransfer_pinGatewayAcceptsWithNonJsonAnswer_completesAndKeepsTheOtpConsumed()
      throws Exception {
    SelfServiceRegistration registration = ownSourceWithValidOtp();
    when(pinExternalTransferService.getAccountInfo("DEST-IBAN"))
        .thenReturn(
            "{\"holder\":\"Receiver\",\"holderId\":\"1\",\"holderIdType\":1,\"currencyCode\":\"CRC\"}");
    when(pinExternalTransferService.executePinTransfer(any())).thenReturn("OK");

    Object result = service.confirmTransfer(confirmRequest("PIN"), httpRequest);

    assertEquals("PIN", ((Map<?, ?>) result).get("transferType"));
    Map<?, ?> data = (Map<?, ?>) ((Map<?, ?>) result).get("data");
    assertEquals(0, BigDecimal.TEN.compareTo((BigDecimal) data.get("debitedAmount")));
    verify(registration).markConsumed();
    verify(pinExternalTransferService).executePinTransfer(any());
    verify(applicationEventPublisher).publishEvent(any());
  }

  @Test
  void confirmTransfer_sinpeGatewayAcceptsWithNonJsonAnswer_completesAndKeepsTheOtpConsumed()
      throws Exception {
    SelfServiceRegistration registration = ownSourceWithValidOtp();
    when(sinpeExternalApiClient.transferToPhone(any())).thenReturn("<html>OK</html>");

    Object result = service.confirmTransfer(confirmRequest("SINPE_MOVIL"), httpRequest);

    assertEquals("SINPE_MOVIL", ((Map<?, ?>) result).get("transferType"));
    verify(registration).markConsumed();
    verify(sinpeExternalApiClient).transferToPhone(any());
    verify(applicationEventPublisher).publishEvent(any());
  }

  /**
   * MX-503: a null answer still means the gateway accepted the transfer. Treating it as a failure
   * would roll back the confirm with the consumed OTP and let the same transfer be sent again.
   */
  @Test
  void confirmTransfer_sinpeGatewayAcceptsNullAnswer_completesAndKeepsTheOtpConsumed()
      throws Exception {
    SelfServiceRegistration registration = ownSourceWithValidOtp();
    when(sinpeExternalApiClient.transferToPhone(any())).thenReturn(null);

    Object result = service.confirmTransfer(confirmRequest("SINPE_MOVIL"), httpRequest);

    assertEquals("SINPE_MOVIL", ((Map<?, ?>) result).get("transferType"));
    verify(registration).markConsumed();
    verify(sinpeExternalApiClient).transferToPhone(any());
    verify(feeCollectionService).collectFee(any());
    verify(applicationEventPublisher).publishEvent(any());
  }

  /** MX-503: an empty answer is accepted too, and the response falls back to the request data. */
  @Test
  void confirmTransfer_sinpeGatewayAcceptsEmptyAnswer_completesAndKeepsTheOtpConsumed()
      throws Exception {
    SelfServiceRegistration registration = ownSourceWithValidOtp();
    when(sinpeExternalApiClient.transferToPhone(any())).thenReturn("");

    Object result = service.confirmTransfer(confirmRequest("SINPE_MOVIL"), httpRequest);

    assertEquals("SINPE_MOVIL", ((Map<?, ?>) result).get("transferType"));
    Map<?, ?> data = (Map<?, ?>) ((Map<?, ?>) result).get("data");
    assertEquals(0, BigDecimal.TEN.compareTo((BigDecimal) data.get("debitedAmount")));
    verify(registration).markConsumed();
    verify(sinpeExternalApiClient).transferToPhone(any());
    verify(feeCollectionService).collectFee(any());
    verify(applicationEventPublisher).publishEvent(any());
  }

  @Test
  void confirmTransfer_sinpeGatewayAcceptsJsonAnswer_returnsGatewayData() throws Exception {
    SelfServiceRegistration registration = ownSourceWithValidOtp();
    when(sinpeExternalApiClient.transferToPhone(any()))
        .thenReturn("{\"operationId\":\"SINPE-OP-1\",\"debitedAmount\":10,\"currency\":\"CRC\"}");

    Object result = service.confirmTransfer(confirmRequest("SINPE_MOVIL"), httpRequest);

    assertEquals("SINPE_MOVIL", ((Map<?, ?>) result).get("transferType"));
    Map<?, ?> data = (Map<?, ?>) ((Map<?, ?>) result).get("data");
    assertEquals("SINPE-OP-1", data.get("operationId"));
    assertEquals(0, BigDecimal.TEN.compareTo((BigDecimal) data.get("debitedAmount")));
    verify(registration).markConsumed();
    verify(sinpeExternalApiClient).transferToPhone(any());
    verify(feeCollectionService).collectFee(any());
    verify(applicationEventPublisher).publishEvent(any());
  }

  /**
   * MX-742: a disabled SINPE service is rejected before dispatch, so no fee, OTP or notification
   * happens. The client throws the 403 domain exception before it calls the gateway.
   */
  @Test
  void confirmTransfer_sinpeDisabled_isRejectedBeforeFeeOtpOrNotification() {
    stepUpProtectsConfirmation(true);
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, ownSavings);
    when(sinpeExternalApiClient.transferToPhone(any()))
        .thenThrow(
            new GeneralPlatformDomainRuleException(
                "error.msg.sinpe.service.disabled", "SinpeService is disabled in configuration"));

    GeneralPlatformDomainRuleException error =
        assertThrows(
            GeneralPlatformDomainRuleException.class,
            () -> service.confirmTransfer(confirmRequest("SINPE_MOVIL"), httpRequest));

    assertEquals("error.msg.sinpe.service.disabled", error.getGlobalisationMessageCode());
    verify(sinpeExternalApiClient).transferToPhone(any());
    verify(feeCollectionService, never()).collectFee(any());
    verify(applicationEventPublisher, never()).publishEvent(any());
    verify(registrationRepository, never()).saveAndFlush(any());
  }

  @Test
  void
      confirmTransfer_sinpeMovilWithToPhoneNumber_sendsDestinationPhoneAndPublishesNotificationMetadata() {
    SelfServiceRegistration registration = ownSourceWithValidOtp();
    when(sinpeExternalApiClient.transferToPhone(any()))
        .thenReturn("{\"operationId\":\"SINPE-OP-2\",\"debitedAmount\":10,\"currency\":\"CRC\"}");
    when(sinpeExternalApiClient.getPhoneInfo("88887777"))
        .thenReturn("{\"holder\":\"Maria Perez\"}");

    AccountTransferConfirmRequest request = confirmRequest("SINPE_MOVIL");
    request.setToAccount(null);
    request.setToPhoneNumber("88887777");

    Object result = service.confirmTransfer(request, httpRequest);

    assertEquals("SINPE_MOVIL", ((Map<?, ?>) result).get("transferType"));
    verify(registration).markConsumed();

    ArgumentCaptor<SinpeTransferRequest> sinpeCaptor =
        ArgumentCaptor.forClass(SinpeTransferRequest.class);
    verify(sinpeExternalApiClient).transferToPhone(sinpeCaptor.capture());
    assertEquals("88887777", sinpeCaptor.getValue().getDestinationPhone());

    verify(sinpeExternalApiClient).getPhoneInfo("88887777");
    ArgumentCaptor<SelfServiceNotificationEvent> eventCaptor =
        ArgumentCaptor.forClass(SelfServiceNotificationEvent.class);
    verify(applicationEventPublisher).publishEvent(eventCaptor.capture());
    Map<String, Object> contextData = eventCaptor.getValue().getContextData();
    assertEquals("88887777", contextData.get("toAccountNumber"));
    assertEquals("Maria Perez", contextData.get("toClientName"));
  }

  @Test
  void confirmTransfer_sinpeMovilWithLegacyToAccount_fallsBackForGatewayAndNotificationMetadata() {
    SelfServiceRegistration registration = ownSourceWithValidOtp();
    when(sinpeExternalApiClient.transferToPhone(any()))
        .thenReturn("{\"operationId\":\"SINPE-OP-3\",\"debitedAmount\":10,\"currency\":\"CRC\"}");
    when(sinpeExternalApiClient.getPhoneInfo("77776666"))
        .thenReturn("{\"holder\":\"Carlos Ruiz\"}");

    AccountTransferConfirmRequest request = confirmRequest("SINPE_MOVIL");
    request.setToPhoneNumber("   ");
    request.setToAccount("77776666");

    Object result = service.confirmTransfer(request, httpRequest);

    assertEquals("SINPE_MOVIL", ((Map<?, ?>) result).get("transferType"));
    verify(registration).markConsumed();

    ArgumentCaptor<SinpeTransferRequest> sinpeCaptor =
        ArgumentCaptor.forClass(SinpeTransferRequest.class);
    verify(sinpeExternalApiClient).transferToPhone(sinpeCaptor.capture());
    assertEquals("77776666", sinpeCaptor.getValue().getDestinationPhone());

    verify(sinpeExternalApiClient).getPhoneInfo("77776666");
    ArgumentCaptor<SelfServiceNotificationEvent> eventCaptor =
        ArgumentCaptor.forClass(SelfServiceNotificationEvent.class);
    verify(applicationEventPublisher).publishEvent(eventCaptor.capture());
    Map<String, Object> contextData = eventCaptor.getValue().getContextData();
    assertEquals("77776666", contextData.get("toAccountNumber"));
    assertEquals("Carlos Ruiz", contextData.get("toClientName"));
  }

  @Test
  void confirmTransfer_sinpeMovilWithMissingDestination_rejectsBeforeGatewayOrFeeOrOtp() {
    SelfServiceRegistration registration = ownSourceWithValidOtp();
    AccountTransferConfirmRequest request = confirmRequest("SINPE_MOVIL");
    request.setToAccount(null);
    request.setToPhoneNumber("  ");

    PlatformApiDataValidationException exception =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.confirmTransfer(request, httpRequest));

    assertEquals(
        "validation.msg.accounttransfer.toPhoneNumber.cannot.be.blank", errorCodes(exception));
    verify(registration, never()).markConsumed();
    verifyNoInteractions(sinpeExternalApiClient, feeCollectionService, applicationEventPublisher);
  }

  @Test
  void confirmTransfer_sinpeMovilWhenPhoneInfoFails_completesTransferWithNaHolderName() {
    SelfServiceRegistration registration = ownSourceWithValidOtp();
    when(sinpeExternalApiClient.transferToPhone(any()))
        .thenReturn("{\"operationId\":\"SINPE-OP-4\",\"debitedAmount\":10,\"currency\":\"CRC\"}");
    when(sinpeExternalApiClient.getPhoneInfo("88887777"))
        .thenThrow(new RuntimeException("Failed to fetch SINPE phone details: Read timed out"));

    AccountTransferConfirmRequest request = confirmRequest("SINPE_MOVIL");
    request.setToAccount(null);
    request.setToPhoneNumber("88887777");

    Object result = service.confirmTransfer(request, httpRequest);

    assertEquals("SINPE_MOVIL", ((Map<?, ?>) result).get("transferType"));
    verify(registration).markConsumed();
    verify(feeCollectionService).collectFee(any());
    verify(sinpeExternalApiClient).getPhoneInfo("88887777");

    ArgumentCaptor<SelfServiceNotificationEvent> eventCaptor =
        ArgumentCaptor.forClass(SelfServiceNotificationEvent.class);
    verify(applicationEventPublisher).publishEvent(eventCaptor.capture());
    Map<String, Object> contextData = eventCaptor.getValue().getContextData();
    assertEquals("88887777", contextData.get("toAccountNumber"));
    assertEquals("N/A", contextData.get("toClientName"));
  }

  @Test
  void confirmTransfer_sameBankToALoan_isRefusedBeforeTheOtpIsUsedAndNoMoneyMoves() {
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, ownSavings);
    AccountTransferConfirmRequest request = confirmRequest("SAME_BANK");
    request.setToAccount("1");
    request.setToAccountType(1);

    PlatformApiDataValidationException exception =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.confirmTransfer(request, httpRequest));

    assertEquals(
        "validation.msg.accounttransfer.toAccountType.not.supported", errorCodes(exception));
    verifyNoInteractions(
        loanAssembler,
        registrationRepository,
        quoteService,
        feeCollectionService,
        accountTransfersWritePlatformService,
        sameBankTransferAuditRepository,
        selfServiceAccountTransferRepository,
        applicationEventPublisher);
  }

  @Test
  void confirmTransfer_pinAndSinpeDoNotDependOnTheDestinationAccountType() throws Exception {
    // PIN and SINPE Movil send the money outside, so toAccountType is not used for them.
    SelfServiceRegistration registration = ownSourceWithValidOtp();
    when(sinpeExternalApiClient.transferToPhone(any())).thenReturn("<html>OK</html>");
    AccountTransferConfirmRequest request = confirmRequest("SINPE_MOVIL");
    request.setToAccountType(1);

    service.confirmTransfer(request, httpRequest);

    verify(registration).markConsumed();
    verify(sinpeExternalApiClient).transferToPhone(any());

    AccountTransferPrepareRequest pinRequest = prepareRequest(String.valueOf(SAVINGS_ID));
    pinRequest.setTransferType("PIN");
    pinRequest.setToAccountType(1);
    when(pinExternalTransferService.getAccountInfo("DEST-IBAN"))
        .thenThrow(new IllegalStateException("pin check reached"));

    assertThrows(RuntimeException.class, () -> service.prepareTransfer(pinRequest));

    verify(pinExternalTransferService).getAccountInfo("DEST-IBAN");
  }

  /** The caller owns the source account, the legacy OTP is valid and no fee is charged. */
  private SelfServiceRegistration ownSourceWithValidOtp() {
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, ownSavings);
    SelfServiceRegistration registration = validOtpRegistration();
    when(registrationRepository.findUserOtps(
            OWN_CLIENT_ID, "selfuser", SelfServiceRequestType.ACCOUNT_TRANSFER, OTP))
        .thenReturn(List.of(registration));
    when(quoteService.calculateFee(any(), any(Client.class)))
        .thenReturn(
            new AccountTransferQuoteResponse(BigDecimal.ZERO, BigDecimal.TEN, "CRC", "fee"));
    when(feeCollectionService.collectFee(any()))
        .thenReturn(
            FeeCollectionResult.builder()
                .successful(true)
                .status(FeeCollectionResult.Status.SKIPPED)
                .feeAmount(BigDecimal.ZERO)
                .currency("CRC")
                .build());
    return registration;
  }

  @Test
  void confirmTransfer_acceptsSourceMappedToSecondClientAndUsesSecondClientDownstream()
      throws Exception {
    useClientMappings(ownClient, secondClient);
    SavingsAccount secondClientSavings =
        savingsAccount(SAVINGS_ID, secondClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, secondClientSavings);
    SelfServiceRegistration registration = validOtpRegistration();
    when(registrationRepository.findUserOtps(
            SECOND_CLIENT_ID, "selfuser", SelfServiceRequestType.ACCOUNT_TRANSFER, OTP))
        .thenReturn(List.of(registration));
    when(quoteService.calculateFee(any(), any(Client.class)))
        .thenReturn(
            new AccountTransferQuoteResponse(BigDecimal.ZERO, BigDecimal.TEN, "CRC", "fee"));
    when(pinExternalTransferService.getAccountInfo("DEST-IBAN"))
        .thenReturn(
            "{\"holder\":\"Receiver\",\"holderId\":\"1\",\"holderIdType\":1,\"currencyCode\":\"CRC\"}");
    when(pinExternalTransferService.executePinTransfer(any()))
        .thenReturn(
            "{\"operationId\":\"op-1\",\"amount\":10,\"currency\":\"CRC\",\"stateCode\":32}");
    when(feeCollectionService.collectFee(any()))
        .thenReturn(
            FeeCollectionResult.builder()
                .successful(true)
                .status(FeeCollectionResult.Status.SKIPPED)
                .feeAmount(BigDecimal.ZERO)
                .currency("CRC")
                .build());

    assertDoesNotThrow(() -> service.confirmTransfer(confirmRequest("PIN"), httpRequest));

    verify(quoteService).calculateFee(any(AccountTransferPrepareRequest.class), eq(secondClient));
    verify(registrationRepository)
        .findUserOtps(SECOND_CLIENT_ID, "selfuser", SelfServiceRequestType.ACCOUNT_TRANSFER, OTP);
    verify(registrationRepository, never())
        .findUserOtps(OWN_CLIENT_ID, "selfuser", SelfServiceRequestType.ACCOUNT_TRANSFER, OTP);
    verify(registration).markConsumed();
    verify(registrationRepository).saveAndFlush(registration);
    verify(secondClientSavings).getWithdrawableBalance();
    verify(pinExternalTransferService).executePinTransfer(any());
    ArgumentCaptor<FeeCollectionRequest> feeRequestCaptor =
        ArgumentCaptor.forClass(FeeCollectionRequest.class);
    verify(feeCollectionService).collectFee(feeRequestCaptor.capture());
    assertEquals(SECOND_CLIENT_ID, feeRequestCaptor.getValue().getClientId());
    assertEquals(SECOND_CLIENT_ID + 1000, feeRequestCaptor.getValue().getFromOfficeId());
    verify(applicationEventPublisher).publishEvent(any());
  }

  @Test
  void confirmTransfer_rejectsForeignSourceBeforeOtpAndFinancialSideEffects() throws Exception {
    SavingsAccount foreignSavings =
        savingsAccount(SAVINGS_ID, foreignClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, foreignSavings);

    assertThrows(
        PlatformApiDataValidationException.class,
        () -> service.confirmTransfer(confirmRequest("PIN"), httpRequest));

    verify(foreignSavings, never()).getWithdrawableBalance();
    verifyNoInteractions(
        registrationRepository,
        quoteService,
        pinExternalTransferService,
        sinpeExternalApiClient,
        feeCollectionService,
        accountTransfersWritePlatformService,
        sameBankTransferAuditRepository,
        selfServiceAccountTransferRepository,
        transferAuditRepository,
        applicationEventPublisher);
  }

  @Test
  void confirmTransfer_rejectsForeignExternalIdBeforeOtpValidation() throws Exception {
    SavingsAccount foreignSavings =
        savingsAccount(SAVINGS_ID, foreignClient, new BigDecimal("100.00"));
    externalSourceAccount("FOREIGN-EXT", foreignSavings);
    AccountTransferConfirmRequest request = confirmRequest("PIN");
    request.setFromAccount("FOREIGN-EXT");

    assertThrows(
        PlatformApiDataValidationException.class,
        () -> service.confirmTransfer(request, httpRequest));

    verifyNoInteractions(
        registrationRepository,
        quoteService,
        pinExternalTransferService,
        sinpeExternalApiClient,
        feeCollectionService,
        accountTransfersWritePlatformService,
        sameBankTransferAuditRepository,
        selfServiceAccountTransferRepository,
        transferAuditRepository,
        applicationEventPublisher);
  }

  @Test
  void confirmTransfer_rejectsUnsupportedSourceTypeBeforeLoanResolutionOrOtpValidation()
      throws Exception {
    AccountTransferConfirmRequest request = confirmRequest("PIN");
    request.setFromAccountType(1);

    assertThrows(
        PlatformApiDataValidationException.class,
        () -> service.confirmTransfer(request, httpRequest));

    verifyNoInteractions(
        loanAssembler,
        registrationRepository,
        quoteService,
        pinExternalTransferService,
        sinpeExternalApiClient,
        feeCollectionService,
        accountTransfersWritePlatformService,
        applicationEventPublisher);
  }

  @Test
  void resendTransferOtp_acceptsOwnedSourceBeforeOtpLookup() throws Exception {
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, ownSavings);
    IllegalStateException otpLookupReached = new IllegalStateException("otp lookup reached");
    when(registrationRepository
            .findByClient_IdAndUsernameAndRequestTypeAndConsumedFalseOrderByIdDesc(
                OWN_CLIENT_ID, "selfuser", SelfServiceRequestType.ACCOUNT_TRANSFER))
        .thenThrow(otpLookupReached);

    assertThrows(
        IllegalStateException.class, () -> service.resendTransferOtp(resendRequest(), httpRequest));

    verify(registrationRepository)
        .findByClient_IdAndUsernameAndRequestTypeAndConsumedFalseOrderByIdDesc(
            OWN_CLIENT_ID, "selfuser", SelfServiceRequestType.ACCOUNT_TRANSFER);
    verifyNoInteractions(applicationEventPublisher);
  }

  @Test
  void resendTransferOtp_acceptsSourceMappedToSecondClientAndUsesSecondClientForOtp()
      throws Exception {
    useClientMappings(ownClient, secondClient);
    SavingsAccount secondClientSavings =
        savingsAccount(SAVINGS_ID, secondClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, secondClientSavings);
    when(registrationRepository
            .findByClient_IdAndUsernameAndRequestTypeAndConsumedFalseOrderByIdDesc(
                SECOND_CLIENT_ID, "selfuser", SelfServiceRequestType.ACCOUNT_TRANSFER))
        .thenReturn(List.of());

    assertDoesNotThrow(() -> service.resendTransferOtp(resendRequest(), httpRequest));

    verify(registrationRepository)
        .findByClient_IdAndUsernameAndRequestTypeAndConsumedFalseOrderByIdDesc(
            SECOND_CLIENT_ID, "selfuser", SelfServiceRequestType.ACCOUNT_TRANSFER);
    verify(registrationRepository, never())
        .findByClient_IdAndUsernameAndRequestTypeAndConsumedFalseOrderByIdDesc(
            OWN_CLIENT_ID, "selfuser", SelfServiceRequestType.ACCOUNT_TRANSFER);
    ArgumentCaptor<SelfServiceRegistration> registrationCaptor =
        ArgumentCaptor.forClass(SelfServiceRegistration.class);
    verify(registrationRepository, times(2)).saveAndFlush(registrationCaptor.capture());
    assertEquals(SECOND_CLIENT_ID, registrationCaptor.getAllValues().get(0).getClient().getId());
    assertEquals(SECOND_CLIENT_ID, registrationCaptor.getAllValues().get(1).getClient().getId());
    verify(applicationEventPublisher).publishEvent(any());
  }

  @Test
  void resendTransferOtp_rejectsForeignSourceBeforeOtpInvalidationOrGeneration() throws Exception {
    SavingsAccount foreignSavings =
        savingsAccount(SAVINGS_ID, foreignClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, foreignSavings);

    assertThrows(
        PlatformApiDataValidationException.class,
        () -> service.resendTransferOtp(resendRequest(), httpRequest));

    verifyNoInteractions(
        registrationRepository, notificationCooldownCache, applicationEventPublisher);
  }

  @Test
  void createTransfer_rejectsValidatorFailureBeforeTransferExecutionOrNotifications()
      throws Exception {
    when(dataValidator.validateCreate(eq("tpt"), eq("{}")))
        .thenThrow(new PlatformApiDataValidationException(List.of()));

    assertThrows(
        PlatformApiDataValidationException.class,
        () -> service.createTransfer("tpt", "{}", httpRequest));

    verify(dataValidator).validateCreate(eq("tpt"), eq("{}"));
    verifyNoInteractions(
        accountTransfersWritePlatformService,
        accountTransfersReadPlatformService,
        tptBeneficiaryReadPlatformService,
        applicationEventPublisher);
  }

  @Test
  void prepareTransfer_acceptsSourceMappedToSecondClient() throws Exception {
    Set<AppSelfServiceUserClientMapping> clientMappings = mappings(ownClient, secondClient);
    when(user.getAppUserClientMappings()).thenReturn(clientMappings);
    SavingsAccount secondClientSavings =
        savingsAccount(SAVINGS_ID, secondClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, secondClientSavings);
    when(quoteService.calculateFee(any(), any(Client.class)))
        .thenReturn(
            new AccountTransferQuoteResponse(BigDecimal.ZERO, BigDecimal.TEN, "CRC", "fee"));

    assertDoesNotThrow(() -> service.prepareTransfer(prepareRequest(String.valueOf(SAVINGS_ID))));

    verify(quoteService).calculateFee(any(AccountTransferPrepareRequest.class), eq(secondClient));
    verify(secondClientSavings).getWithdrawableBalance();
  }

  @Test
  void prepareTransfer_rejectsSourceOutsideAllMappedClients() throws Exception {
    Set<AppSelfServiceUserClientMapping> clientMappings = mappings(ownClient, secondClient);
    when(user.getAppUserClientMappings()).thenReturn(clientMappings);
    SavingsAccount foreignSavings =
        savingsAccount(SAVINGS_ID, foreignClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, foreignSavings);

    assertThrows(
        PlatformApiDataValidationException.class,
        () -> service.prepareTransfer(prepareRequest(String.valueOf(SAVINGS_ID))));

    verifyNoInteractions(quoteService, registrationRepository, applicationEventPublisher);
  }

  @Test
  void prepareTransfer_returnsSameValidationPatternForMissingAndUnauthorizedSource()
      throws Exception {
    when(savingsAccountAssembler.assembleFrom(SAVINGS_ID, false))
        .thenThrow(new SavingsAccountNotFoundException(SAVINGS_ID));

    PlatformApiDataValidationException missingSource =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.prepareTransfer(prepareRequest(String.valueOf(SAVINGS_ID))));

    SavingsAccount foreignSavings =
        savingsAccount(SAVINGS_ID + 1, foreignClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID + 1, foreignSavings);

    PlatformApiDataValidationException unauthorizedSource =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.prepareTransfer(prepareRequest(String.valueOf(SAVINGS_ID + 1))));

    assertEquals(
        missingSource.getErrors().get(0).getUserMessageGlobalisationCode(),
        unauthorizedSource.getErrors().get(0).getUserMessageGlobalisationCode());
    assertEquals(
        missingSource.getErrors().get(0).getDefaultUserMessage(),
        unauthorizedSource.getErrors().get(0).getDefaultUserMessage());
    assertEquals("fromAccount", missingSource.getErrors().get(0).getParameterName());
    assertEquals("fromAccount", unauthorizedSource.getErrors().get(0).getParameterName());
    verify(foreignSavings, never()).getWithdrawableBalance();
    verifyNoInteractions(quoteService, registrationRepository, applicationEventPublisher);
  }

  @Test
  void buildTransferDescription_padsGeneratedDescriptionToFastPaymentMinimumLength() {
    AccountTransferPrepareRequest request = new AccountTransferPrepareRequest();

    String description =
        ReflectionTestUtils.invokeMethod(service, "buildTransferDescription", request);

    assertEquals(15, description.length());
    assertTrue(description.startsWith("Transfer via "));
  }

  @Test
  void buildTransferDescription_padsShortDescriptionToFastPaymentMinimumLength() {
    AccountTransferPrepareRequest request = new AccountTransferPrepareRequest();
    request.setTransferDescription("Short");
    request.setTransferMode("PIN");

    String description =
        ReflectionTestUtils.invokeMethod(service, "buildTransferDescription", request);

    assertEquals(15, description.length());
    assertTrue(description.startsWith("Short via PIN"));
    assertRightPaddedOnly(description, "Short via PIN");
  }

  @Test
  void buildTransferDescription_keepsExactlyMinimumLengthDescriptionUnchanged() {
    AccountTransferPrepareRequest request = new AccountTransferPrepareRequest();
    request.setTransferDescription("123456789012345");
    request.setTransferMode("PIN");

    String description =
        ReflectionTestUtils.invokeMethod(service, "buildTransferDescription", request);

    assertEquals("123456789012345", description);
  }

  @Test
  void buildTransferDescription_keepsSupportedOriginalDescriptionWhenAlreadyLongEnough() {
    AccountTransferPrepareRequest request = new AccountTransferPrepareRequest();
    request.setTransferDescription("Original long transfer");
    request.setTransferMode("PIN");

    String description =
        ReflectionTestUtils.invokeMethod(service, "buildTransferDescription", request);

    assertEquals("Original long transfer", description);
  }

  @Test
  void buildTransferDescription_handlesEmptyModeWithOnlyRequiredRightPadding() {
    AccountTransferPrepareRequest request = new AccountTransferPrepareRequest();
    request.setTransferMode("");

    String description =
        ReflectionTestUtils.invokeMethod(service, "buildTransferDescription", request);

    assertEquals(15, description.length());
    assertTrue(description.startsWith("Transfer via "));
    assertRightPaddedOnly(description, "Transfer via ");
  }

  private void assertRightPaddedOnly(String paddedValue, String expectedPrefix) {
    assertTrue(paddedValue.startsWith(expectedPrefix));
    for (int i = expectedPrefix.length(); i < paddedValue.length(); i++) {
      assertEquals(' ', paddedValue.charAt(i));
    }
  }

  // ===================================================================================
  // MX-488: step-up (OTP) enforcement
  // ===================================================================================

  private void stepUpProtectsConfirmation(boolean protectedByStepUp) {
    lenient()
        .when(stepUpGuard.isProtected(StepUpAction.CONFIRM_TRANSFER))
        .thenReturn(protectedByStepUp);
  }

  @Test
  void quoteTransfer_withStepUpProtectingConfirm_doesNotSendTheLegacyOtp() throws Exception {
    stepUpProtectsConfirmation(true);
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, ownSavings);
    when(quoteService.calculateFee(any(), any(Client.class)))
        .thenReturn(
            new AccountTransferQuoteResponse(BigDecimal.ZERO, BigDecimal.TEN, "CRC", "fee"));

    Object response =
        assertDoesNotThrow(() -> service.quoteTransfer(prepareRequest(String.valueOf(SAVINGS_ID))));

    verify(quoteService).calculateFee(any(AccountTransferPrepareRequest.class), eq(ownClient));
    assertTrue(response.toString().contains("feeAmount"));
    verifyNoInteractions(registrationRepository, applicationEventPublisher);
  }

  @Test
  void quoteTransfer_withoutStepUp_stillSendsTheLegacyOtp() throws Exception {
    stepUpProtectsConfirmation(false);
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, ownSavings);
    when(quoteService.calculateFee(any(), any(Client.class)))
        .thenReturn(
            new AccountTransferQuoteResponse(BigDecimal.ZERO, BigDecimal.TEN, "CRC", "fee"));

    assertDoesNotThrow(() -> service.quoteTransfer(prepareRequest(String.valueOf(SAVINGS_ID))));

    verify(registrationRepository).saveAndFlush(any(SelfServiceRegistration.class));
    verify(applicationEventPublisher).publishEvent(any());
  }

  @Test
  void confirmTransfer_withStepUp_rejectsAMissingTokenBeforeAnyMoneyMovesOrOtpIsChecked()
      throws Exception {
    stepUpProtectsConfirmation(true);
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, ownSavings);
    org.mockito.Mockito.doThrow(StepUpException.required(StepUpAction.CONFIRM_TRANSFER))
        .when(stepUpGuard)
        .requireIfProtected(eq(StepUpAction.CONFIRM_TRANSFER), any(), any());

    StepUpException ex =
        assertThrows(
            StepUpException.class,
            () -> service.confirmTransfer(confirmRequest("PIN"), httpRequest));

    assertEquals("error.msg.selfservice.stepup.required", ex.getErrorCode());
    verifyNoInteractions(
        registrationRepository,
        pinExternalTransferService,
        sinpeExternalApiClient,
        feeCollectionService,
        accountTransfersWritePlatformService,
        applicationEventPublisher);
  }

  @Test
  @SuppressWarnings("unchecked")
  void confirmTransfer_withStepUp_bindsTheTokenToTheExactTransferBeingConfirmed() throws Exception {
    stepUpProtectsConfirmation(true);
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, ownSavings);
    org.mockito.Mockito.doThrow(StepUpException.invalid())
        .when(stepUpGuard)
        .requireIfProtected(any(), any(), any());

    assertThrows(
        StepUpException.class, () -> service.confirmTransfer(confirmRequest("PIN"), httpRequest));

    ArgumentCaptor<Supplier<String>> hash = ArgumentCaptor.forClass(Supplier.class);
    verify(stepUpGuard)
        .requireIfProtected(eq(StepUpAction.CONFIRM_TRANSFER), eq(httpRequest), hash.capture());
    assertEquals(
        StepUpPayloadHasher.hash(
            StepUpAction.CONFIRM_TRANSFER,
            StepUpTransferPayloads.forConfirm(
                String.valueOf(SAVINGS_ID), 2, "DEST-IBAN", 2, null, "PIN", "CRC", BigDecimal.TEN)),
        hash.getValue().get());
  }

  @Test
  void confirmTransfer_withStepUp_afterTheGuardPasses_executesWithoutTheLegacyOtp()
      throws Exception {
    stepUpProtectsConfirmation(true);
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, ownSavings);
    when(quoteService.calculateFee(any(), any(Client.class)))
        .thenReturn(
            new AccountTransferQuoteResponse(BigDecimal.ZERO, BigDecimal.TEN, "CRC", "fee"));
    when(pinExternalTransferService.getAccountInfo("DEST-IBAN"))
        .thenReturn(
            "{\"holder\":\"Receiver\",\"holderId\":\"1\",\"holderIdType\":1,\"currencyCode\":\"CRC\"}");
    when(pinExternalTransferService.executePinTransfer(any()))
        .thenReturn(
            "{\"operationId\":\"op-1\",\"amount\":10,\"currency\":\"CRC\",\"stateCode\":32}");
    when(feeCollectionService.collectFee(any()))
        .thenReturn(
            FeeCollectionResult.builder()
                .successful(true)
                .status(FeeCollectionResult.Status.SKIPPED)
                .feeAmount(BigDecimal.ZERO)
                .currency("CRC")
                .build());

    assertDoesNotThrow(() -> service.confirmTransfer(confirmRequest("PIN"), httpRequest));

    verify(stepUpGuard).requireIfProtected(eq(StepUpAction.CONFIRM_TRANSFER), any(), any());
    verify(pinExternalTransferService).executePinTransfer(any());
    // the legacy in-line OTP is not consulted at all
    verifyNoInteractions(registrationRepository);
  }

  @Test
  void resendTransferOtp_withStepUp_isReplacedByTheStepUpEndpoint() {
    stepUpProtectsConfirmation(true);

    StepUpException ex =
        assertThrows(
            StepUpException.class,
            () -> service.resendTransferOtp(new ResendOtpRequest(), httpRequest));

    assertEquals("error.msg.selfservice.stepup.legacy.otp.disabled", ex.getErrorCode());
    verifyNoInteractions(registrationRepository, applicationEventPublisher);
  }

  @Test
  void generateAndSendOtp_verifiesClientMobileNumberPassedToRegistration() {
    stepUpProtectsConfirmation(false);
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, ownSavings);
    when(ownClient.getMobileNo()).thenReturn("88887777");

    service.resendTransferOtp(resendRequest(), httpRequest);

    ArgumentCaptor<SelfServiceRegistration> registrationCaptor =
        ArgumentCaptor.forClass(SelfServiceRegistration.class);
    verify(registrationRepository, times(2)).saveAndFlush(registrationCaptor.capture());
    assertEquals("88887777", registrationCaptor.getValue().getMobileNumber());
  }

  @Test
  void generateAndSendOtp_usesNaFallbackWhenClientMobileNumberIsNull() {
    stepUpProtectsConfirmation(false);
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, ownSavings);
    when(ownClient.getMobileNo()).thenReturn(null);

    service.resendTransferOtp(resendRequest(), httpRequest);

    ArgumentCaptor<SelfServiceRegistration> registrationCaptor =
        ArgumentCaptor.forClass(SelfServiceRegistration.class);
    verify(registrationRepository, times(2)).saveAndFlush(registrationCaptor.capture());
    assertEquals("N/A", registrationCaptor.getValue().getMobileNumber());
  }

  private Map<String, Object> transferParams(Long fromId, Long toId, String amount) {
    Map<String, Object> params = new HashMap<>();
    params.put("fromAccount", new SelfAccountTemplateData(fromId, 2, 5L, 1L));
    params.put("toAccount", new SelfAccountTemplateData(toId, 2, 6L, 1L));
    params.put("transactionAmount", new BigDecimal(amount));
    return params;
  }

  @Test
  @SuppressWarnings("unchecked")
  void createTransfer_tpt_requiresStepUpBoundToTheValidatedTransfer_beforeCreatingIt() {
    when(dataValidator.validateCreate(eq("tpt"), anyString()))
        .thenReturn(transferParams(1L, 2L, "100.00"));
    numericSourceAccount(1L, savingsAccount(1L, ownClient, BigDecimal.TEN));
    org.mockito.Mockito.doThrow(StepUpException.required(StepUpAction.TPT_TRANSFER))
        .when(stepUpGuard)
        .requireIfProtected(any(), any(), any());

    assertThrows(StepUpException.class, () -> service.createTransfer("tpt", "{}", httpRequest));

    ArgumentCaptor<Supplier<String>> hash = ArgumentCaptor.forClass(Supplier.class);
    verify(stepUpGuard)
        .requireIfProtected(eq(StepUpAction.TPT_TRANSFER), eq(httpRequest), hash.capture());
    assertEquals(
        StepUpPayloadHasher.hash(
            StepUpAction.TPT_TRANSFER,
            StepUpTransferPayloads.forTransfer(1L, 2, 2L, 2, new BigDecimal("100"))),
        hash.getValue().get());
    verifyNoInteractions(accountTransfersWritePlatformService, applicationEventPublisher);
  }

  @Test
  void createTransfer_betweenOwnAccounts_usesTheOwnTransferAction() {
    when(dataValidator.validateCreate(eq(""), anyString())).thenReturn(transferParams(1L, 3L, "5"));
    numericSourceAccount(1L, savingsAccount(1L, ownClient, BigDecimal.TEN));
    org.mockito.Mockito.doThrow(StepUpException.invalid())
        .when(stepUpGuard)
        .requireIfProtected(any(), any(), any());

    assertThrows(StepUpException.class, () -> service.createTransfer("", "{}", httpRequest));

    verify(stepUpGuard).requireIfProtected(eq(StepUpAction.OWN_TRANSFER), any(), any());
    verifyNoInteractions(accountTransfersWritePlatformService);
  }

  @Test
  void createTransfer_notificationCarriesAccountNumbersClientNamesAndDescription() {
    when(dataValidator.validateCreate(eq(""), anyString()))
        .thenReturn(transferParams(1L, 2L, "100.00"));
    numericSourceAccount(1L, savingsAccount(1L, ownClient, BigDecimal.TEN));
    when(fromApiJsonHelper.extractStringNamed(eq("transferDescription"), any())).thenReturn("Rent");
    CommandProcessingResult result = mock(CommandProcessingResult.class);
    when(result.getResourceId()).thenReturn(77L);
    when(accountTransfersWritePlatformService.create(any())).thenReturn(result);
    when(jdbcTemplate.queryForList(anyString(), eq(String.class), eq(1L)))
        .thenReturn(List.of("000000001"));
    when(jdbcTemplate.queryForList(anyString(), eq(String.class), eq(2L)))
        .thenReturn(List.of("000000002"));
    when(clientReadPlatformService.retrieveOne(5L))
        .thenReturn(ClientData.lookup(5L, "Ana Mora", null, null));
    when(clientReadPlatformService.retrieveOne(6L))
        .thenReturn(ClientData.lookup(6L, "Luis Vega", null, null));

    service.createTransfer("", "{\"transferDescription\":\"Rent\"}", httpRequest);

    ArgumentCaptor<SelfServiceNotificationEvent> eventCaptor =
        ArgumentCaptor.forClass(SelfServiceNotificationEvent.class);
    verify(applicationEventPublisher).publishEvent(eventCaptor.capture());
    Map<String, Object> contextData = eventCaptor.getValue().getContextData();
    assertEquals("000000001", contextData.get("fromAccountNumber"));
    assertEquals("000000002", contextData.get("toAccountNumber"));
    assertEquals("Ana Mora", contextData.get("fromClientName"));
    assertEquals("Luis Vega", contextData.get("toClientName"));
    assertEquals("Rent", contextData.get("transferDescription"));
    assertEquals("77", contextData.get("transferId"));
  }

  @Test
  void createTransfer_unresolvedAccountNumber_showsNaNotInternalId() {
    when(dataValidator.validateCreate(eq(""), anyString()))
        .thenReturn(transferParams(1L, 2L, "100.00"));
    numericSourceAccount(1L, savingsAccount(1L, ownClient, BigDecimal.TEN));
    when(accountTransfersWritePlatformService.create(any()))
        .thenReturn(mock(CommandProcessingResult.class));
    when(jdbcTemplate.queryForList(anyString(), eq(String.class), any())).thenReturn(List.of());

    service.createTransfer("", "{}", httpRequest);

    ArgumentCaptor<SelfServiceNotificationEvent> eventCaptor =
        ArgumentCaptor.forClass(SelfServiceNotificationEvent.class);
    verify(applicationEventPublisher).publishEvent(eventCaptor.capture());
    Map<String, Object> contextData = eventCaptor.getValue().getContextData();
    assertEquals("N/A", contextData.get("fromAccountNumber"));
    assertEquals("N/A", contextData.get("toAccountNumber"));
  }

  private AccountTransferPrepareRequest prepareRequest(String fromAccount) {
    AccountTransferPrepareRequest request = new AccountTransferPrepareRequest();
    request.setFromAccount(fromAccount);
    request.setFromAccountType(2);
    request.setToAccount("DEST-IBAN");
    request.setToAccountType(2);
    request.setTransferAmount(BigDecimal.TEN);
    request.setTransferType("SAME_BANK");
    request.setCurrencyCode("CRC");
    return request;
  }

  private AccountTransferPrepareRequest requestWithAmount(BigDecimal transferAmount) {
    AccountTransferPrepareRequest request = prepareRequest(String.valueOf(SAVINGS_ID));
    request.setTransferAmount(transferAmount);
    return request;
  }

  private AccountTransferConfirmRequest confirmRequest(String transferType) {
    AccountTransferConfirmRequest request = new AccountTransferConfirmRequest();
    request.setFromAccount(String.valueOf(SAVINGS_ID));
    request.setFromAccountType(2);
    request.setToAccount("DEST-IBAN");
    request.setToAccountType(2);
    request.setTransferAmount(BigDecimal.TEN);
    request.setTransferType(transferType);
    request.setCurrencyCode("CRC");
    request.setOtp(OTP);
    return request;
  }

  private ResendOtpRequest resendRequest() {
    ResendOtpRequest request = new ResendOtpRequest();
    request.setFromAccount(String.valueOf(SAVINGS_ID));
    request.setToAccount("DEST-IBAN");
    request.setTransferType("SAME_BANK");
    return request;
  }

  private void useClientMappings(Client... clients) {
    Set<AppSelfServiceUserClientMapping> clientMappings = mappings(clients);
    when(user.getAppUserClientMappings()).thenReturn(clientMappings);
  }

  private Client client(Long clientId) {
    Client client = mock(Client.class);
    Office office = mock(Office.class);
    lenient().when(client.getId()).thenReturn(clientId);
    lenient().when(client.getOffice()).thenReturn(office);
    lenient().when(client.getDisplayName()).thenReturn("Client " + clientId);
    lenient().when(client.getAccountNumber()).thenReturn("C" + clientId);
    lenient().when(client.getMobileNo()).thenReturn("88888888");
    lenient().when(office.getId()).thenReturn(clientId + 1000);
    return client;
  }

  private SavingsAccount savingsAccount(
      Long accountId, Client client, BigDecimal withdrawableBalance) {
    SavingsAccount savingsAccount = mock(SavingsAccount.class);
    lenient().when(savingsAccount.getId()).thenReturn(accountId);
    lenient().when(savingsAccount.getClient()).thenReturn(client);
    lenient().when(savingsAccount.getWithdrawableBalance()).thenReturn(withdrawableBalance);
    return savingsAccount;
  }

  private void numericSourceAccount(Long accountId, SavingsAccount savingsAccount) {
    when(savingsAccountAssembler.assembleFrom(accountId, false)).thenReturn(savingsAccount);
    when(savingsAccountRepositoryWrapper.findOneWithNotFoundDetection(accountId))
        .thenReturn(savingsAccount);
  }

  private void externalSourceAccount(String identifier, SavingsAccount savingsAccount) {
    ExternalId externalId = ExternalIdFactory.produce(identifier);
    Long accountId = savingsAccount.getId();
    when(externalIdFactory.create(identifier)).thenReturn(externalId);
    when(savingsAccountRepositoryWrapper.findIdByExternalId(externalId)).thenReturn(accountId);
    when(savingsAccountRepositoryWrapper.findOneWithNotFoundDetection(accountId))
        .thenReturn(savingsAccount);
  }

  private SelfServiceRegistration validOtpRegistration() {
    SelfServiceRegistration registration = mock(SelfServiceRegistration.class);
    when(registration.isConsumed()).thenReturn(false);
    when(registration.isExpired(any(LocalDateTime.class))).thenReturn(false);
    return registration;
  }

  private Set<AppSelfServiceUserClientMapping> mappings(Client... clients) {
    return java.util.Arrays.stream(clients)
        .map(
            client -> {
              AppSelfServiceUserClientMapping mapping = mock(AppSelfServiceUserClientMapping.class);
              when(mapping.getClient()).thenReturn(client);
              return mapping;
            })
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  // ===================================================================================
  // MX-489: user-scoped legacy OTPs
  // ===================================================================================

  @Test
  void confirmTransfer_legacyOtp_isLookedUpForTheCallerOnly_soAnotherUsersOtpIsRejected()
      throws Exception {
    stepUpProtectsConfirmation(false);
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, ownSavings);
    // An OTP for the same client issued to "otheruser" is invisible to "selfuser".
    SelfServiceRegistration othersOtp = validOtpRegistration();
    when(registrationRepository.findUserOtps(
            OWN_CLIENT_ID, "otheruser", SelfServiceRequestType.ACCOUNT_TRANSFER, OTP))
        .thenReturn(List.of(othersOtp));

    assertThrows(
        PlatformApiDataValidationException.class,
        () -> service.confirmTransfer(confirmRequest("PIN"), httpRequest));

    verify(registrationRepository)
        .findUserOtps(OWN_CLIENT_ID, "selfuser", SelfServiceRequestType.ACCOUNT_TRANSFER, OTP);
    verifyNoInteractions(pinExternalTransferService, transferApprovalRepository);
  }

  @Test
  void confirmTransfer_legacyOtp_rejectsExpiredAndAlreadyUsedOtps() throws Exception {
    stepUpProtectsConfirmation(false);
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, ownSavings);
    SelfServiceRegistration expired = mock(SelfServiceRegistration.class);
    when(expired.isExpired(any(LocalDateTime.class))).thenReturn(true);
    SelfServiceRegistration used = mock(SelfServiceRegistration.class);
    when(used.isConsumed()).thenReturn(true);

    for (SelfServiceRegistration otp : List.of(expired, used)) {
      when(registrationRepository.findUserOtps(
              OWN_CLIENT_ID, "selfuser", SelfServiceRequestType.ACCOUNT_TRANSFER, OTP))
          .thenReturn(List.of(otp));
      assertThrows(
          PlatformApiDataValidationException.class,
          () -> service.confirmTransfer(confirmRequest("PIN"), httpRequest));
      verify(otp, never()).markConsumed();
    }
    verifyNoInteractions(pinExternalTransferService);
  }

  @Test
  void resendTransferOtp_expiresOnlyTheCallersOtps() throws Exception {
    stepUpProtectsConfirmation(false);
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, ownSavings);
    SelfServiceRegistration mine = mock(SelfServiceRegistration.class);
    when(registrationRepository
            .findByClient_IdAndUsernameAndRequestTypeAndConsumedFalseOrderByIdDesc(
                OWN_CLIENT_ID, "selfuser", SelfServiceRequestType.ACCOUNT_TRANSFER))
        .thenReturn(List.of(mine));

    assertDoesNotThrow(() -> service.resendTransferOtp(resendRequest(), httpRequest));

    verify(mine).markConsumed();
    verify(registrationRepository, never())
        .findByClient_IdAndUsernameAndRequestTypeAndConsumedFalseOrderByIdDesc(
            eq(OWN_CLIENT_ID), eq("otheruser"), any());
  }

  // ===================================================================================
  // MX-489: client-level threshold and holding the transfer
  // ===================================================================================

  private static final Long APPROVAL_ID = 5L;
  private static final Long INITIATOR_ID = 77L;

  /** Makes the own client an ENTITY whose CRC account has the given threshold (null = none). */
  private SavingsAccount entitySourceAccount(String threshold) {
    when(ownClient.getLegalForm()).thenReturn(LegalForm.ENTITY.getValue());
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("1000.00"));
    MonetaryCurrency crc = mock(MonetaryCurrency.class);
    lenient().when(crc.getCode()).thenReturn("CRC");
    lenient().when(ownSavings.getCurrency()).thenReturn(crc);
    numericSourceAccount(SAVINGS_ID, ownSavings);
    lenient()
        .when(
            jdbcTemplate.queryForList(
                contains("m_selfservice_client_approval_threshold"),
                eq(BigDecimal.class),
                eq(OWN_CLIENT_ID),
                eq("CRC")))
        .thenReturn(threshold == null ? List.of() : List.of(new BigDecimal(threshold)));
    tenantDualApproval(List.of("true"));
    otherActiveSignatories(1L);
    return ownSavings;
  }

  /** Active signatories of the own client other than the initiator. */
  private void otherActiveSignatories(Long count) {
    lenient()
        .when(
            jdbcTemplate.queryForObject(
                contains("m_selfservice_entity_signatory"),
                eq(Long.class),
                eq(OWN_CLIENT_ID),
                eq(USER_ID),
                eq(true)))
        .thenReturn(count);
  }

  /** Values of the tenant's SELF_SERVICE_DUAL_APPROVAL.enabled property (empty = no row). */
  private void tenantDualApproval(List<String> enabledValues) {
    lenient()
        .when(jdbcTemplate.queryForList(contains("SELF_SERVICE_DUAL_APPROVAL"), eq(String.class)))
        .thenReturn(enabledValues);
  }

  private void approverOtpProtected(boolean isProtected) {
    lenient()
        .when(stepUpGuard.isProtected(StepUpAction.APPROVE_SECOND_SIGNATURE))
        .thenReturn(isProtected);
  }

  /**
   * The PIN channel's first external call; the PIN path rewraps its failure, so tests assert that
   * execution was reached by verifying this call rather than by the exception type.
   */
  private void verifyExecutionReached() throws Exception {
    verify(pinExternalTransferService).getAccountInfo("DEST-IBAN");
  }

  private void validLegacyOtp() {
    stepUpProtectsConfirmation(false);
    SelfServiceRegistration otp = validOtpRegistration();
    when(registrationRepository.findUserOtps(
            OWN_CLIENT_ID, "selfuser", SelfServiceRequestType.ACCOUNT_TRANSFER, OTP))
        .thenReturn(List.of(otp));
  }

  @Test
  void confirmTransfer_entityBelowThreshold_executesImmediately() throws Exception {
    validLegacyOtp();
    approverOtpProtected(true);
    entitySourceAccount("10.01");

    assertThrows(
        RuntimeException.class, () -> service.confirmTransfer(confirmRequest("PIN"), httpRequest));

    verifyExecutionReached();
    verifyNoInteractions(transferApprovalRepository);
  }

  @Test
  void confirmTransfer_entityWithoutThresholdForTheCurrency_executesImmediately() throws Exception {
    validLegacyOtp();
    entitySourceAccount(null);

    assertThrows(
        RuntimeException.class, () -> service.confirmTransfer(confirmRequest("PIN"), httpRequest));

    verifyExecutionReached();
    verifyNoInteractions(transferApprovalRepository);
  }

  @Test
  void confirmTransfer_entityAtThreshold_tenantSwitchOff_executesImmediately() throws Exception {
    validLegacyOtp();
    approverOtpProtected(true);
    entitySourceAccount("10.00");
    tenantDualApproval(List.of("false"));

    assertThrows(
        RuntimeException.class, () -> service.confirmTransfer(confirmRequest("PIN"), httpRequest));

    verifyExecutionReached();
    verify(jdbcTemplate, never())
        .queryForList(contains("approval_threshold"), eq(BigDecimal.class), any(), any());
    verifyNoInteractions(transferApprovalRepository);
  }

  @Test
  void confirmTransfer_entityAtThreshold_tenantSwitchMissing_executesImmediately()
      throws Exception {
    validLegacyOtp();
    approverOtpProtected(true);
    entitySourceAccount("10.00");
    tenantDualApproval(List.of());

    assertThrows(
        RuntimeException.class, () -> service.confirmTransfer(confirmRequest("PIN"), httpRequest));

    verifyExecutionReached();
    verifyNoInteractions(transferApprovalRepository);
  }

  @Test
  void confirmTransfer_personClient_neverReadsThresholds() throws Exception {
    validLegacyOtp();
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, ownSavings);

    assertThrows(
        RuntimeException.class, () -> service.confirmTransfer(confirmRequest("PIN"), httpRequest));

    verifyExecutionReached();
    verify(jdbcTemplate, never())
        .queryForList(contains("approval_threshold"), eq(BigDecimal.class), any(), any());
    verifyNoInteractions(transferApprovalRepository);
  }

  @Test
  void confirmTransfer_entityAtThreshold_isHeldWithoutMovingMoney() throws Exception {
    validLegacyOtp();
    approverOtpProtected(true);
    entitySourceAccount("10.00");
    when(transferApprovalRepository.saveAndFlush(any()))
        .thenAnswer(invocation -> invocation.getArgument(0));

    Object response = service.confirmTransfer(confirmRequest("PIN"), httpRequest);

    assertTrue(response.toString().contains("PENDING_APPROVAL"));
    ArgumentCaptor<SelfServiceTransferApproval> held =
        ArgumentCaptor.forClass(SelfServiceTransferApproval.class);
    verify(transferApprovalRepository).saveAndFlush(held.capture());
    assertEquals(OWN_CLIENT_ID, held.getValue().getClientId());
    assertEquals(USER_ID, held.getValue().getRequestedBy());
    assertEquals(SelfServiceTransferApproval.Status.PENDING, held.getValue().getStatus());
    assertEquals(0, BigDecimal.TEN.compareTo(held.getValue().getTransferAmount()));
    assertEquals("CRC", held.getValue().getCurrencyCode());
    assertFalse(held.getValue().getRequestJson().contains(OTP), "the OTP must not be stored");
    verifyNoInteractions(
        pinExternalTransferService,
        sinpeExternalApiClient,
        feeCollectionService,
        accountTransfersWritePlatformService);
  }

  @Test
  void confirmTransfer_entityAtThresholdWithoutFee_isRefusedWhenTheQuotedFeeExceedsTheBalance() {
    validLegacyOtp();
    approverOtpProtected(true);
    entitySourceAccount("10.00");
    when(quoteService.calculateFee(any(), any(Client.class)))
        .thenReturn(
            new AccountTransferQuoteResponse(
                new BigDecimal("995.00"), new BigDecimal("1005.00"), "CRC", "fee"));

    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.confirmTransfer(confirmRequest("PIN"), httpRequest));

    assertTrue(errorCodes(ex).contains("insufficient.account.balance"));
    verify(transferApprovalRepository, never()).saveAndFlush(any());
    verifyNoInteractions(pinExternalTransferService);
  }

  @Test
  void confirmTransfer_thresholdUsesTheAccountCurrency_notTheRequestedOne() throws Exception {
    validLegacyOtp();
    approverOtpProtected(true);
    entitySourceAccount("10.00");
    when(transferApprovalRepository.saveAndFlush(any()))
        .thenAnswer(invocation -> invocation.getArgument(0));
    AccountTransferConfirmRequest request = confirmRequest("PIN");
    request.setCurrencyCode("USD");

    Object response = service.confirmTransfer(request, httpRequest);

    assertTrue(response.toString().contains("PENDING_APPROVAL"));
  }

  @Test
  void confirmTransfer_heldTransfer_failsClosedWhenTheApproverOtpIsNotConfigured()
      throws Exception {
    validLegacyOtp();
    approverOtpProtected(false);
    entitySourceAccount("10.00");

    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.confirmTransfer(confirmRequest("PIN"), httpRequest));

    assertTrue(errorCodes(ex).contains("otp.not.configured"));
    verifyNoInteractions(transferApprovalRepository, pinExternalTransferService);
  }

  @Test
  void confirmTransfer_heldTransfer_failsClosedWhenNoOtherSignatoryCanDecide() throws Exception {
    validLegacyOtp();
    approverOtpProtected(true);
    entitySourceAccount("10.00");
    otherActiveSignatories(0L);

    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.confirmTransfer(confirmRequest("PIN"), httpRequest));

    assertTrue(errorCodes(ex).contains("no.other.signatory"));
    verifyNoInteractions(transferApprovalRepository, pinExternalTransferService);
  }

  @Test
  void createTransfer_legacyPath_refusesATransferThatNeedsASecondSignature() {
    entitySourceAccount("50");
    when(dataValidator.validateCreate(eq(""), anyString()))
        .thenReturn(transferParams(SAVINGS_ID, 3L, "50"));

    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.createTransfer("", "{}", httpRequest));

    assertTrue(errorCodes(ex).contains("dual.approval.required"));
    verifyNoInteractions(accountTransfersWritePlatformService, stepUpGuard);
  }

  // ===================================================================================
  // MX-489: second signature
  // ===================================================================================

  private SelfServiceTransferApproval pendingApproval(Long requestedBy) {
    return approval(requestedBy, SelfServiceTransferApproval.Status.PENDING);
  }

  private SelfServiceTransferApproval approval(
      Long requestedBy, SelfServiceTransferApproval.Status status) {
    return approval(requestedBy, status, confirmRequest("PIN"));
  }

  private SelfServiceTransferApproval approval(
      Long requestedBy,
      SelfServiceTransferApproval.Status status,
      AccountTransferConfirmRequest request) {
    request.setOtp(null);
    return SelfServiceTransferApproval.builder()
        .id(APPROVAL_ID)
        .clientId(OWN_CLIENT_ID)
        .requestedBy(requestedBy)
        .status(status)
        .transferAmount(BigDecimal.TEN)
        .currencyCode("CRC")
        .requestJson(new com.google.gson.Gson().toJson(request))
        .createdAt(TEST_NOW)
        .build();
  }

  private void approvalExists(SelfServiceTransferApproval approval) {
    when(transferApprovalRepository.findById(approval.getId())).thenReturn(Optional.of(approval));
  }

  private void callerIsActiveSignatory(boolean isSignatory) {
    lenient()
        .when(
            jdbcTemplate.queryForObject(
                contains("m_selfservice_entity_signatory"),
                eq(Integer.class),
                eq(OWN_CLIENT_ID),
                eq(USER_ID),
                eq(true)))
        .thenReturn(isSignatory ? 1 : 0);
  }

  private AppSelfServiceUser initiator(boolean enabled) {
    AppSelfServiceUser initiator = mock(AppSelfServiceUser.class);
    lenient().when(initiator.getId()).thenReturn(INITIATOR_ID);
    lenient().when(initiator.isEnabled()).thenReturn(enabled);
    Set<AppSelfServiceUserClientMapping> initiatorMappings = mappings(ownClient);
    lenient().when(initiator.getAppUserClientMappings()).thenReturn(initiatorMappings);
    when(appSelfServiceUserRepository.findById(INITIATOR_ID)).thenReturn(Optional.of(initiator));
    return initiator;
  }

  /** The initiator is active and still owns the source account. */
  private void initiatorCanStillTransfer() {
    initiator(true);
    numericSourceAccount(
        SAVINGS_ID, savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00")));
  }

  private void decisionWins(boolean wins) {
    lenient()
        .when(transferApprovalRepository.decide(eq(APPROVAL_ID), any(), any(), any(), any()))
        .thenReturn(wins ? 1 : 0);
  }

  @Test
  @SuppressWarnings("unchecked")
  void approveTransfer_bySignatory_consumesAnOtpBoundToThisApproval_andExecutesAsTheInitiator()
      throws Exception {
    approverOtpProtected(true);
    approvalExists(pendingApproval(INITIATOR_ID));
    callerIsActiveSignatory(true);
    decisionWins(true);
    AppSelfServiceUser initiator = initiator(true);
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, ownSavings);

    assertThrows(RuntimeException.class, () -> service.approveTransfer(APPROVAL_ID, httpRequest));

    verifyExecutionReached();

    ArgumentCaptor<Supplier<String>> hash = ArgumentCaptor.forClass(Supplier.class);
    verify(stepUpGuard)
        .requireIfProtected(
            eq(StepUpAction.APPROVE_SECOND_SIGNATURE), eq(httpRequest), hash.capture());
    assertEquals(
        StepUpPayloadHasher.hash(StepUpAction.APPROVE_SECOND_SIGNATURE, Map.of("approvalId", "5")),
        hash.getValue().get());
    assertFalse(
        StepUpPayloadHasher.hash(StepUpAction.APPROVE_SECOND_SIGNATURE, Map.of("approvalId", "6"))
            .equals(hash.getValue().get()),
        "an OTP verified for another approval must not match");
    verify(transferApprovalRepository)
        .decide(
            eq(APPROVAL_ID),
            eq(SelfServiceTransferApproval.Status.PENDING),
            eq(SelfServiceTransferApproval.Status.APPROVED),
            eq(USER_ID),
            any());
    // Checked before the claim and again when the transfer executes.
    verify(initiator, times(2)).validateHasCreatePermission("ACCOUNTTRANSFER");
  }

  @Test
  void approveTransfer_withAnInvalidOrForeignOtp_neverDecidesOrMovesMoney() {
    approverOtpProtected(true);
    approvalExists(pendingApproval(INITIATOR_ID));
    callerIsActiveSignatory(true);
    initiatorCanStillTransfer();
    org.mockito.Mockito.doThrow(StepUpException.invalid())
        .when(stepUpGuard)
        .requireIfProtected(eq(StepUpAction.APPROVE_SECOND_SIGNATURE), any(), any());

    assertThrows(StepUpException.class, () -> service.approveTransfer(APPROVAL_ID, httpRequest));

    verify(transferApprovalRepository, never()).decide(any(), any(), any(), any(), any());
    verifyNoInteractions(pinExternalTransferService);
  }

  @Test
  void approveTransfer_byNonOrInactiveSignatory_looksLikeAMissingApproval() {
    approverOtpProtected(true);
    approvalExists(pendingApproval(INITIATOR_ID));
    callerIsActiveSignatory(false);

    PlatformApiDataValidationException foreign =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.approveTransfer(APPROVAL_ID, httpRequest));
    PlatformApiDataValidationException missing =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.approveTransfer(999L, httpRequest));

    assertEquals(errorCodes(missing), errorCodes(foreign));
    assertTrue(errorCodes(foreign).contains("not.found"));
    verifyNoInteractions(stepUpGuard, pinExternalTransferService);
    verify(transferApprovalRepository, never()).decide(any(), any(), any(), any(), any());
  }

  @Test
  void approveTransfer_byTheInitiator_isRefusedEvenIfTheyAreASignatory() {
    approverOtpProtected(true);
    approvalExists(pendingApproval(USER_ID));
    callerIsActiveSignatory(true);

    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.approveTransfer(APPROVAL_ID, httpRequest));

    assertTrue(errorCodes(ex).contains("initiator.cannot.decide"));
    verifyNoInteractions(stepUpGuard, pinExternalTransferService);
  }

  @Test
  void approveTransfer_alreadyDecided_isRefused() {
    approverOtpProtected(true);
    approvalExists(approval(INITIATOR_ID, SelfServiceTransferApproval.Status.APPROVED));
    callerIsActiveSignatory(true);

    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.approveTransfer(APPROVAL_ID, httpRequest));

    assertTrue(errorCodes(ex).contains("already.decided"));
    verifyNoInteractions(stepUpGuard, pinExternalTransferService);
  }

  @Test
  void approveTransfer_losingAConcurrentDecision_neverExecutes() {
    approverOtpProtected(true);
    approvalExists(pendingApproval(INITIATOR_ID));
    callerIsActiveSignatory(true);
    initiatorCanStillTransfer();
    decisionWins(false);

    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.approveTransfer(APPROVAL_ID, httpRequest));

    assertTrue(errorCodes(ex).contains("already.decided"));
    verifyNoInteractions(pinExternalTransferService);
    verify(transferApprovalRepository, never())
        .decide(any(), any(), eq(SelfServiceTransferApproval.Status.FAILED), any(), any());
  }

  @Test
  void approveTransfer_failsClosedWhenTheApproverOtpIsNotConfigured() {
    approverOtpProtected(false);
    approvalExists(pendingApproval(INITIATOR_ID));
    callerIsActiveSignatory(true);

    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.approveTransfer(APPROVAL_ID, httpRequest));

    assertTrue(errorCodes(ex).contains("otp.not.configured"));
    verify(transferApprovalRepository, never()).decide(any(), any(), any(), any(), any());
  }

  @Test
  void approveTransfer_whenTheInitiatorIsDisabled_isRefusedBeforeTheApprovalOrOtpIsUsed() {
    approverOtpProtected(true);
    approvalExists(pendingApproval(INITIATOR_ID));
    callerIsActiveSignatory(true);
    decisionWins(true);
    initiator(false);

    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.approveTransfer(APPROVAL_ID, httpRequest));

    assertTrue(errorCodes(ex).contains("initiator.inactive"));
    verifyNoInteractions(pinExternalTransferService);
    verify(stepUpGuard, never()).requireIfProtected(any(), any(), any());
    verify(transferApprovalRepository, never()).decide(any(), any(), any(), any(), any());
  }

  @Test
  void approveTransfer_sameBankToALoan_isRefusedBeforeTheApprovalOrOtpIsUsed() {
    approverOtpProtected(true);
    AccountTransferConfirmRequest request = confirmRequest("SAME_BANK");
    request.setToAccountType(1);
    approvalExists(approval(INITIATOR_ID, SelfServiceTransferApproval.Status.PENDING, request));
    callerIsActiveSignatory(true);
    initiatorCanStillTransfer();

    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.approveTransfer(APPROVAL_ID, httpRequest));

    assertEquals("validation.msg.accounttransfer.toAccountType.not.supported", errorCodes(ex));
    verify(stepUpGuard, never()).requireIfProtected(any(), any(), any());
    verify(transferApprovalRepository, never()).decide(any(), any(), any(), any(), any());
    verifyNoInteractions(accountTransfersWritePlatformService);
  }

  @Test
  void approveTransfer_leavesTheApprovalPendingIfTheConvertedFeeChanged() {
    approverOtpProtected(true);
    AccountTransferConfirmRequest request = confirmRequest("PIN");
    request.setFeeAmount(new BigDecimal("1560"));
    approvalExists(approval(INITIATOR_ID, SelfServiceTransferApproval.Status.PENDING, request));
    callerIsActiveSignatory(true);
    initiatorCanStillTransfer();
    when(quoteService.calculateConvertedFeeForConfirmation(any(), eq(ownClient)))
        .thenReturn(
            Optional.of(
                new AccountTransferQuoteResponse(
                    new BigDecimal("1590"), new BigDecimal("1600"), "CRC", "converted fee")));

    var error =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.approveTransfer(APPROVAL_ID, httpRequest));

    assertTrue(errorCodes(error).contains("fee.reconfirmation.required"));
    verify(stepUpGuard, never()).requireIfProtected(any(), any(), any());
    verify(transferApprovalRepository, never()).decide(any(), any(), any(), any(), any());
    verifyNoInteractions(pinExternalTransferService, feeCollectionService);
  }

  @Test
  void approveTransfer_whenFundsDroppedSinceConfirm_isRefusedBeforeTheApprovalOrOtpIsUsed() {
    approverOtpProtected(true);
    approvalExists(pendingApproval(INITIATOR_ID));
    callerIsActiveSignatory(true);
    decisionWins(true);
    initiator(true);
    numericSourceAccount(SAVINGS_ID, savingsAccount(SAVINGS_ID, ownClient, BigDecimal.ONE));

    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.approveTransfer(APPROVAL_ID, httpRequest));

    assertTrue(errorCodes(ex).contains("insufficient.account.balance"));
    verifyNoInteractions(pinExternalTransferService);
    verify(stepUpGuard, never()).requireIfProtected(any(), any(), any());
    verify(transferApprovalRepository, never()).decide(any(), any(), any(), any(), any());
  }

  @Test
  void approveTransfer_commitsTheApprovalBeforeMoneyMoves_andAFailedExecutionEndsAsFailed()
      throws Exception {
    approverOtpProtected(true);
    approvalExists(pendingApproval(INITIATOR_ID));
    callerIsActiveSignatory(true);
    decisionWins(true);
    initiatorCanStillTransfer();
    when(transferApprovalRepository.decide(
            eq(APPROVAL_ID),
            eq(SelfServiceTransferApproval.Status.APPROVED),
            eq(SelfServiceTransferApproval.Status.FAILED),
            any(),
            any()))
        .thenReturn(1);
    when(pinExternalTransferService.getAccountInfo("DEST-IBAN"))
        .thenThrow(new IllegalStateException("gateway timeout"));

    assertThrows(RuntimeException.class, () -> service.approveTransfer(APPROVAL_ID, httpRequest));

    org.mockito.InOrder order =
        org.mockito.Mockito.inOrder(
            transferApprovalRepository, transactionManager, pinExternalTransferService);
    order
        .verify(transferApprovalRepository)
        .decide(
            eq(APPROVAL_ID),
            eq(SelfServiceTransferApproval.Status.PENDING),
            eq(SelfServiceTransferApproval.Status.APPROVED),
            eq(USER_ID),
            any());
    order.verify(transactionManager).commit(any());
    order.verify(pinExternalTransferService).getAccountInfo("DEST-IBAN");
    order
        .verify(transferApprovalRepository)
        .decide(
            eq(APPROVAL_ID),
            eq(SelfServiceTransferApproval.Status.APPROVED),
            eq(SelfServiceTransferApproval.Status.FAILED),
            eq(USER_ID),
            any());
    verify(transferApprovalRepository, never())
        .decide(any(), any(), eq(SelfServiceTransferApproval.Status.PENDING), any(), any());
  }

  @Test
  void approveTransfer_ofAFailedApproval_isRefused_soItCanNeverBeSentTwice() {
    approverOtpProtected(true);
    approvalExists(approval(INITIATOR_ID, SelfServiceTransferApproval.Status.FAILED));
    callerIsActiveSignatory(true);

    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.approveTransfer(APPROVAL_ID, httpRequest));

    assertTrue(errorCodes(ex).contains("already.decided"));
    verifyNoInteractions(stepUpGuard, pinExternalTransferService);
  }

  @Test
  void rejectTransfer_bySignatory_closesItWithoutMovingMoney() {
    approvalExists(pendingApproval(INITIATOR_ID));
    callerIsActiveSignatory(true);
    decisionWins(true);

    Object response = service.rejectTransfer(APPROVAL_ID);

    assertTrue(response.toString().contains("REJECTED"));
    verify(transferApprovalRepository)
        .decide(
            eq(APPROVAL_ID),
            eq(SelfServiceTransferApproval.Status.PENDING),
            eq(SelfServiceTransferApproval.Status.REJECTED),
            eq(USER_ID),
            any());
    verifyNoInteractions(pinExternalTransferService, accountTransfersWritePlatformService);
  }

  @Test
  void rejectTransfer_byTheInitiator_isRefused() {
    approvalExists(pendingApproval(USER_ID));
    callerIsActiveSignatory(true);

    assertThrows(
        PlatformApiDataValidationException.class, () -> service.rejectTransfer(APPROVAL_ID));
    verify(transferApprovalRepository, never()).decide(any(), any(), any(), any(), any());
  }

  @Test
  void retrievePendingApprovals_showsOnlyTheCallersSignatoryClients() {
    when(jdbcTemplate.queryForList(
            contains("m_selfservice_entity_signatory"), eq(Long.class), eq(USER_ID), eq(true)))
        .thenReturn(List.of(OWN_CLIENT_ID));
    when(transferApprovalRepository.findByClientIdInAndStatusOrderByIdAsc(
            List.of(OWN_CLIENT_ID), SelfServiceTransferApproval.Status.PENDING))
        .thenReturn(List.of(pendingApproval(INITIATOR_ID), pendingApproval(USER_ID)));

    String json = (String) service.retrievePendingApprovals();

    assertTrue(json.contains("\"canDecide\":true"));
    assertTrue(json.contains("\"canDecide\":false"));
    assertFalse(json.contains(OTP));
  }

  @Test
  void retrievePendingApprovals_forANonSignatory_isEmpty() {
    assertEquals("[]", service.retrievePendingApprovals());
    verifyNoInteractions(transferApprovalRepository);
  }

  // --- Transfer limits on the confirmed and approved paths ---

  private static final Long DESTINATION_ID = 88L;

  /** A SAME_BANK transfer of 10 from the user's savings to account 88 of the given client. */
  private AccountTransferConfirmRequest sameBankTransferTo(Client destinationOwner) {
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, ownSavings);
    numericSourceAccount(
        DESTINATION_ID, savingsAccount(DESTINATION_ID, destinationOwner, BigDecimal.ZERO));
    AccountTransferConfirmRequest request = confirmRequest("SAME_BANK");
    request.setToAccount(String.valueOf(DESTINATION_ID));
    return request;
  }

  private void beneficiaryLimit(Long limit) {
    when(tptBeneficiaryReadPlatformService.getTransferLimit(USER_ID, DESTINATION_ID, 2))
        .thenReturn(limit);
  }

  private void dailyTptLimit(long limit, String transferredToday) {
    when(configurationDomainService.isDailyTPTLimitEnabled()).thenReturn(true);
    when(configurationDomainService.getDailyTPTLimit()).thenReturn(limit);
    when(accountTransfersReadPlatformService.getTotalTransactionAmount(
            SAVINGS_ID, 2, TEST_NOW.toLocalDate()))
        .thenReturn(new BigDecimal(transferredToday));
  }

  @Test
  void confirmTransfer_overTheBeneficiaryLimit_isRefusedBeforeTheOtpIsUsed() {
    stepUpProtectsConfirmation(false);
    AccountTransferConfirmRequest request = sameBankTransferTo(foreignClient);
    beneficiaryLimit(5L);

    assertThrows(
        BeneficiaryTransferLimitExceededException.class,
        () -> service.confirmTransfer(request, httpRequest));

    verifyNoInteractions(registrationRepository, accountTransfersWritePlatformService);
  }

  @Test
  void confirmTransfer_overTheDailyTptLimit_isRefusedBeforeTheOtpIsUsed() {
    stepUpProtectsConfirmation(false);
    AccountTransferConfirmRequest request = sameBankTransferTo(foreignClient);
    beneficiaryLimit(null);
    dailyTptLimit(100L, "95");

    assertThrows(
        DailyTPTTransactionAmountLimitExceededException.class,
        () -> service.confirmTransfer(request, httpRequest));

    verifyNoInteractions(registrationRepository, accountTransfersWritePlatformService);
  }

  @Test
  void confirmTransfer_withinTheLimits_goesOnToTheOtp() {
    stepUpProtectsConfirmation(false);
    AccountTransferConfirmRequest request = sameBankTransferTo(foreignClient);
    beneficiaryLimit(10L);
    dailyTptLimit(100L, "90");

    // No OTP was issued, so the confirmation stops there
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> service.confirmTransfer(request, httpRequest));

    verify(registrationRepository)
        .findUserOtps(OWN_CLIENT_ID, "selfuser", SelfServiceRequestType.ACCOUNT_TRANSFER, OTP);
  }

  @Test
  void confirmTransfer_toTheUsersOwnAccount_hasNoThirdPartyLimits() {
    stepUpProtectsConfirmation(false);
    AccountTransferConfirmRequest request = sameBankTransferTo(ownClient);

    assertThrows(
        PlatformApiDataValidationException.class,
        () -> service.confirmTransfer(request, httpRequest));

    verify(registrationRepository)
        .findUserOtps(OWN_CLIENT_ID, "selfuser", SelfServiceRequestType.ACCOUNT_TRANSFER, OTP);
    verifyNoInteractions(tptBeneficiaryReadPlatformService, accountTransfersReadPlatformService);
  }

  @Test
  void confirmTransfer_pinChannel_keepsItsOwnRules() {
    stepUpProtectsConfirmation(false);
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    numericSourceAccount(SAVINGS_ID, ownSavings);

    assertThrows(
        PlatformApiDataValidationException.class,
        () -> service.confirmTransfer(confirmRequest("PIN"), httpRequest));

    verifyNoInteractions(tptBeneficiaryReadPlatformService, accountTransfersReadPlatformService);
  }

  @Test
  void approveTransfer_overTheBeneficiaryLimit_isRefusedBeforeTheApprovalOrOtpIsUsed() {
    approverOtpProtected(true);
    callerIsActiveSignatory(true);
    decisionWins(true);
    initiator(true);
    AccountTransferConfirmRequest held = sameBankTransferTo(foreignClient);
    held.setOtp(null);
    approvalExists(
        SelfServiceTransferApproval.builder()
            .id(APPROVAL_ID)
            .clientId(OWN_CLIENT_ID)
            .requestedBy(INITIATOR_ID)
            .status(SelfServiceTransferApproval.Status.PENDING)
            .transferAmount(BigDecimal.TEN)
            .currencyCode("CRC")
            .requestJson(new com.google.gson.Gson().toJson(held))
            .createdAt(TEST_NOW)
            .build());
    when(tptBeneficiaryReadPlatformService.getTransferLimit(INITIATOR_ID, DESTINATION_ID, 2))
        .thenReturn(5L);

    assertThrows(
        BeneficiaryTransferLimitExceededException.class,
        () -> service.approveTransfer(APPROVAL_ID, httpRequest));

    verify(stepUpGuard, never()).requireIfProtected(any(), any(), any());
    verify(transferApprovalRepository, never()).decide(any(), any(), any(), any(), any());
    verifyNoInteractions(accountTransfersWritePlatformService);
  }

  // --- MX-685: SAME_BANK transfer reads its own transactions ---

  private static final Long TRANSFER_DETAILS_ID = 7L;
  private static final Long FROM_SAVINGS_TXN_ID = 40L;

  /** Fineract answers a transfer with the transfer details id as resourceId. */
  private void sameBankTransferIsCreated() {
    validLegacyOtp();
    CommandProcessingResult result =
        new CommandProcessingResultBuilder().withEntityId(TRANSFER_DETAILS_ID).build();
    when(accountTransfersWritePlatformService.create(any())).thenReturn(result);
  }

  @Test
  void confirmTransfer_sameBank_readsTheDateFromTheTransfersOwnTransaction() {
    AccountTransferConfirmRequest request = sameBankTransferTo(ownClient);
    sameBankTransferIsCreated();
    when(jdbcTemplate.queryForMap(contains("account_transfer_details_id"), eq(TRANSFER_DETAILS_ID)))
        .thenReturn(Map.of("from_savings_transaction_id", FROM_SAVINGS_TXN_ID));
    OffsetDateTime createdOn = OffsetDateTime.parse("2026-01-02T09:30:00Z");
    when(selfServiceAccountTransferRepository.findCreatedOnUtcByTransferId(FROM_SAVINGS_TXN_ID))
        .thenReturn(createdOn);

    AccountTransferConfirmResponse response =
        (AccountTransferConfirmResponse) service.confirmTransfer(request, httpRequest);
    Map<?, ?> data = (Map<?, ?>) response.getData();

    assertEquals(createdOn.toString(), data.get("processingDate"));
    verify(savingsAccountTransactionRepository, atLeastOnce()).findById(FROM_SAVINGS_TXN_ID);
    verify(savingsAccountTransactionRepository, never()).findById(TRANSFER_DETAILS_ID);
    verify(selfServiceAccountTransferRepository, never())
        .findCreatedOnUtcByTransferId(TRANSFER_DETAILS_ID);
  }

  @Test
  void confirmTransfer_sameBank_savesTheRoutingCodeOnTheTransfersOwnPaymentDetail() {
    AccountTransferConfirmRequest request = sameBankTransferTo(ownClient);
    sameBankTransferIsCreated();
    when(jdbcTemplate.queryForMap(contains("account_transfer_details_id"), eq(TRANSFER_DETAILS_ID)))
        .thenReturn(Map.of("from_savings_transaction_id", FROM_SAVINGS_TXN_ID));
    when(jdbcTemplate.queryForObject(
            contains("payment_detail_id"), eq(Long.class), eq(FROM_SAVINGS_TXN_ID)))
        .thenReturn(900L);

    AccountTransferConfirmResponse response =
        (AccountTransferConfirmResponse) service.confirmTransfer(request, httpRequest);
    Map<?, ?> data = (Map<?, ?>) response.getData();

    ArgumentCaptor<PaymentDetailUpdateRequest> captor =
        ArgumentCaptor.forClass(PaymentDetailUpdateRequest.class);
    verify(paymentDetailService).updateRoutingCode(captor.capture());
    assertEquals(900L, captor.getValue().getPaymentDetailId());
    assertEquals(data.get("internalRefNumber"), captor.getValue().getRoutingCode());
  }

  @Test
  void confirmTransfer_sameBank_withoutATransferTransactionRow_stillCompletes() {
    AccountTransferConfirmRequest request = sameBankTransferTo(ownClient);
    sameBankTransferIsCreated();
    when(jdbcTemplate.queryForMap(contains("account_transfer_details_id"), eq(TRANSFER_DETAILS_ID)))
        .thenThrow(new EmptyResultDataAccessException(1));

    assertDoesNotThrow(() -> service.confirmTransfer(request, httpRequest));

    verify(savingsAccountTransactionRepository, never()).findById(TRANSFER_DETAILS_ID);
  }

  // --- Finding 1: Dual approval destination semantics & versioning ---

  @Test
  void approveTransfer_legacyPendingSinpeWithConflictingDestinations_invalidatesAndRefuses() {
    approverOtpProtected(true);
    AccountTransferConfirmRequest legacyReq = confirmRequest("SINPE_MOVIL");
    legacyReq.setToAccount("77776666");
    legacyReq.setToPhoneNumber("88887777");
    SelfServiceTransferApproval legacyApproval =
        SelfServiceTransferApproval.builder()
            .id(APPROVAL_ID)
            .clientId(OWN_CLIENT_ID)
            .requestedBy(INITIATOR_ID)
            .status(SelfServiceTransferApproval.Status.PENDING)
            .transferAmount(BigDecimal.TEN)
            .currencyCode("CRC")
            .requestJson(new com.google.gson.Gson().toJson(legacyReq))
            .destinationVersion(SelfServiceTransferApproval.LEGACY_DESTINATION_VERSION)
            .createdAt(TEST_NOW)
            .build();
    approvalExists(legacyApproval);
    callerIsActiveSignatory(true);
    initiatorCanStillTransfer();

    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.approveTransfer(APPROVAL_ID, httpRequest));

    assertTrue(errorCodes(ex).contains("destination.reconfirmation.required"));
    verify(transferApprovalRepository)
        .decide(
            eq(APPROVAL_ID),
            eq(SelfServiceTransferApproval.Status.PENDING),
            eq(SelfServiceTransferApproval.Status.INVALIDATED),
            eq(USER_ID),
            any());
    verify(stepUpGuard, never()).requireIfProtected(any(), any(), any());
    verifyNoInteractions(sinpeExternalApiClient, feeCollectionService);
  }

  @Test
  void approveTransfer_invalidatedLegacyApproval_cannotExecuteEvenWithDualApprovalDisabled() {
    approverOtpProtected(true);
    tenantDualApproval(List.of("false"));
    AccountTransferConfirmRequest legacyReq = confirmRequest("SINPE_MOVIL");
    legacyReq.setToAccount("77776666");
    legacyReq.setToPhoneNumber("88887777");
    SelfServiceTransferApproval invalidated =
        SelfServiceTransferApproval.builder()
            .id(APPROVAL_ID)
            .clientId(OWN_CLIENT_ID)
            .requestedBy(INITIATOR_ID)
            .status(SelfServiceTransferApproval.Status.INVALIDATED)
            .transferAmount(BigDecimal.TEN)
            .currencyCode("CRC")
            .requestJson(new com.google.gson.Gson().toJson(legacyReq))
            .destinationVersion(SelfServiceTransferApproval.LEGACY_DESTINATION_VERSION)
            .createdAt(TEST_NOW)
            .build();
    approvalExists(invalidated);
    callerIsActiveSignatory(true);

    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.approveTransfer(APPROVAL_ID, httpRequest));

    assertTrue(errorCodes(ex).contains("destination.reconfirmation.required"));
    verifyNoInteractions(stepUpGuard, sinpeExternalApiClient, feeCollectionService);
    verify(transferApprovalRepository, never()).decide(any(), any(), any(), any(), any());
  }

  @Test
  void confirmAndApprove_newSinpeTransfer_persistsVersion2PhoneFirstAndExecutesToPhoneNumber() {
    validLegacyOtp();
    approverOtpProtected(true);
    entitySourceAccount("10.00");
    when(transferApprovalRepository.saveAndFlush(any()))
        .thenAnswer(invocation -> invocation.getArgument(0));

    AccountTransferConfirmRequest req = confirmRequest("SINPE_MOVIL");
    req.setToAccount("77776666");
    req.setToPhoneNumber("88887777");

    Object holdResult = service.confirmTransfer(req, httpRequest);
    assertTrue(holdResult.toString().contains("PENDING_APPROVAL"));

    ArgumentCaptor<SelfServiceTransferApproval> heldCaptor =
        ArgumentCaptor.forClass(SelfServiceTransferApproval.class);
    verify(transferApprovalRepository).saveAndFlush(heldCaptor.capture());
    SelfServiceTransferApproval held = heldCaptor.getValue();
    assertEquals(
        SelfServiceTransferApproval.PHONE_FIRST_DESTINATION_VERSION, held.getDestinationVersion());
    assertEquals("88887777", held.getResolvedDestination());

    // Simulate disabling dual approval before execution; v2 approval still executes phone-first
    tenantDualApproval(List.of("false"));
    SelfServiceTransferApproval stored =
        SelfServiceTransferApproval.builder()
            .id(APPROVAL_ID)
            .clientId(OWN_CLIENT_ID)
            .requestedBy(INITIATOR_ID)
            .status(SelfServiceTransferApproval.Status.PENDING)
            .transferAmount(BigDecimal.TEN)
            .currencyCode("CRC")
            .requestJson(held.getRequestJson())
            .destinationVersion(held.getDestinationVersion())
            .resolvedDestination(held.getResolvedDestination())
            .createdAt(TEST_NOW)
            .build();
    approvalExists(stored);
    callerIsActiveSignatory(true);
    decisionWins(true);
    initiatorCanStillTransfer();
    when(sinpeExternalApiClient.transferToPhone(any()))
        .thenReturn("{\"operationId\":\"SINPE-V2-OP\",\"debitedAmount\":10,\"currency\":\"CRC\"}");

    service.approveTransfer(APPROVAL_ID, httpRequest);

    ArgumentCaptor<SinpeTransferRequest> sinpeCaptor =
        ArgumentCaptor.forClass(SinpeTransferRequest.class);
    verify(sinpeExternalApiClient).transferToPhone(sinpeCaptor.capture());
    assertEquals("88887777", sinpeCaptor.getValue().getDestinationPhone());
  }

  @Test
  void approveTransfer_legacyNonConflictingSinpeApproval_retainsExactDestinationAfterMigration() {
    approverOtpProtected(true);
    AccountTransferConfirmRequest legacyReq = confirmRequest("SINPE_MOVIL");
    legacyReq.setToAccount("77776666");
    legacyReq.setToPhoneNumber(null);
    SelfServiceTransferApproval legacyApproval =
        SelfServiceTransferApproval.builder()
            .id(APPROVAL_ID)
            .clientId(OWN_CLIENT_ID)
            .requestedBy(INITIATOR_ID)
            .status(SelfServiceTransferApproval.Status.PENDING)
            .transferAmount(BigDecimal.TEN)
            .currencyCode("CRC")
            .requestJson(new com.google.gson.Gson().toJson(legacyReq))
            .destinationVersion(SelfServiceTransferApproval.LEGACY_DESTINATION_VERSION)
            .createdAt(TEST_NOW)
            .build();
    approvalExists(legacyApproval);
    callerIsActiveSignatory(true);
    decisionWins(true);
    initiatorCanStillTransfer();
    when(sinpeExternalApiClient.transferToPhone(any()))
        .thenReturn("{\"operationId\":\"SINPE-LEG-OP\",\"debitedAmount\":10,\"currency\":\"CRC\"}");

    service.approveTransfer(APPROVAL_ID, httpRequest);

    ArgumentCaptor<SinpeTransferRequest> sinpeCaptor =
        ArgumentCaptor.forClass(SinpeTransferRequest.class);
    verify(sinpeExternalApiClient).transferToPhone(sinpeCaptor.capture());
    assertEquals("77776666", sinpeCaptor.getValue().getDestinationPhone());
  }

  // --- Finding 2: SINPE gateway timeouts, duplicate prevention, and reconciliation ---

  @Test
  @SuppressWarnings("unchecked")
  void confirmTransfer_sinpeReadTimeout_preservesPendingWithoutFeeOrNotificationAndConsumesOtp() {
    SelfServiceRegistration registration = ownSourceWithValidOtp();
    when(sinpeExternalApiClient.transferToPhone(any()))
        .thenThrow(
            new SinpeGatewayUncertainOutcomeException(
                "transferToPhone", "gateway_read_timeout", null));
    when(transferAuditRepository.saveAndFlush(any()))
        .thenAnswer(
            invocation -> {
              SelfServiceTransferAudit audit = invocation.getArgument(0);
              audit.setId(55L);
              return audit;
            });
    when(sinpeTransferRepository.saveAndFlush(any()))
        .thenAnswer(invocation -> invocation.getArgument(0));

    AccountTransferConfirmRequest request = confirmRequest("SINPE_MOVIL");
    request.setToAccount(null);
    request.setToPhoneNumber("88887777");
    request.setTransferId("REQ-TIMEOUT-1");

    Map<String, Object> result =
        (Map<String, Object>) service.confirmTransfer(request, httpRequest);

    assertEquals("SINPE_MOVIL", result.get("transferType"));
    assertEquals("PENDING_RECONCILIATION", result.get("status"));
    assertEquals(Boolean.TRUE, result.get("uncertainOutcome"));
    assertNotNull(result.get("clientReference"));
    Map<String, Object> data = (Map<String, Object>) result.get("data");
    assertEquals(256, data.get("stateCode"));
    assertEquals("Pending", data.get("stateDescription"));
    assertEquals(Boolean.FALSE, data.get("successful"));

    verify(registration).markConsumed();
    verify(feeCollectionService, never()).collectFee(any());
    verify(applicationEventPublisher, never()).publishEvent(any());

    ArgumentCaptor<SelfServiceSinpeTransfer> savedCaptor =
        ArgumentCaptor.forClass(SelfServiceSinpeTransfer.class);
    verify(sinpeTransferRepository, times(2)).saveAndFlush(savedCaptor.capture());
    SelfServiceSinpeTransfer saved = savedCaptor.getValue();
    assertEquals(SelfServiceSinpeTransfer.Status.PENDING_RECONCILIATION, saved.getStatus());
    assertEquals("TXN:REQ-TIMEOUT-1", saved.getRequestKey());
    assertFalse(saved.isFeeCollected());
    assertFalse(saved.isNotificationSent());
    assertEquals(55L, saved.getTransferAuditId());
  }

  @Test
  @SuppressWarnings("unchecked")
  void confirmTransfer_retryingUncertainTransfer_doesNotCreateDuplicateGatewayTransfer() {
    ownSourceWithValidOtp();
    SelfServiceSinpeTransfer existingPending =
        SelfServiceSinpeTransfer.builder()
            .id(1L)
            .clientReference("CLIENT-REF-1")
            .requestKey("TXN:REQ-RETRY-1")
            .appSelfServiceUserId(USER_ID)
            .clientId(OWN_CLIENT_ID)
            .savingsAccountId(SAVINGS_ID)
            .fromAccount(String.valueOf(SAVINGS_ID))
            .destinationPhone("88887777")
            .transferAmount(BigDecimal.TEN)
            .currencyCode("CRC")
            .status(SelfServiceSinpeTransfer.Status.PENDING_RECONCILIATION)
            .build();

    // Case 1: retry with same transferId returns existing pending state without calling gateway
    when(sinpeTransferRepository.findByRequestKey("TXN:REQ-RETRY-1"))
        .thenReturn(Optional.of(existingPending));
    AccountTransferConfirmRequest replayById = confirmRequest("SINPE_MOVIL");
    replayById.setToAccount(null);
    replayById.setToPhoneNumber("88887777");
    replayById.setTransferId("REQ-RETRY-1");

    Map<String, Object> replayResult =
        (Map<String, Object>) service.confirmTransfer(replayById, httpRequest);
    assertEquals("PENDING_RECONCILIATION", replayResult.get("status"));
    assertEquals("CLIENT-REF-1", replayResult.get("clientReference"));
    verifyNoInteractions(sinpeExternalApiClient, feeCollectionService, applicationEventPublisher);

    // Case 2: fresh request without transferId while pending reconciliation blocks duplicate
    when(sinpeTransferRepository
            .findFirstByClientIdAndFromAccountAndDestinationPhoneAndTransferAmountAndStatusInOrderByIdDesc(
                eq(OWN_CLIENT_ID),
                eq(String.valueOf(SAVINGS_ID)),
                eq("88887777"),
                eq(BigDecimal.TEN),
                any()))
        .thenReturn(Optional.of(existingPending));
    AccountTransferConfirmRequest freshDuplicate = confirmRequest("SINPE_MOVIL");
    freshDuplicate.setToAccount(null);
    freshDuplicate.setToPhoneNumber("88887777");
    freshDuplicate.setTransferId(null);

    GeneralPlatformDomainRuleException blocked =
        assertThrows(
            GeneralPlatformDomainRuleException.class,
            () -> service.confirmTransfer(freshDuplicate, httpRequest));
    assertEquals(
        "error.msg.sinpe.transfer.pending.reconciliation", blocked.getGlobalisationMessageCode());
    verifyNoInteractions(sinpeExternalApiClient);
  }

  @Test
  @SuppressWarnings("unchecked")
  void reconcileSinpeTransfer_whenGatewayConfirmsSuccess_updatesFeeNotificationAuditAndStatus() {
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    when(savingsAccountRepositoryWrapper.findOneWithNotFoundDetection(SAVINGS_ID))
        .thenReturn(ownSavings);
    when(appSelfServiceUserRepository.findById(USER_ID)).thenReturn(Optional.of(user));
    when(feeCollectionService.collectFee(any()))
        .thenReturn(
            FeeCollectionResult.builder()
                .successful(true)
                .status(FeeCollectionResult.Status.COMPLETED)
                .transactionId(888L)
                .feeAmount(new BigDecimal("700.00"))
                .currency("CRC")
                .build());
    SelfServiceTransferAudit pendingAudit =
        SelfServiceTransferAudit.builder()
            .id(55L)
            .clientId(OWN_CLIENT_ID)
            .transferType("SINPE_MOVIL")
            .currencyCode("CRC")
            .transferAmount(BigDecimal.TEN)
            .status("PENDING_RECONCILIATION")
            .build();
    when(transferAuditRepository.findById(55L)).thenReturn(Optional.of(pendingAudit));

    SelfServiceSinpeTransfer pending =
        SelfServiceSinpeTransfer.builder()
            .id(10L)
            .clientReference("CLIENT-REF-REC-1")
            .appSelfServiceUserId(USER_ID)
            .clientId(OWN_CLIENT_ID)
            .savingsAccountId(SAVINGS_ID)
            .fromAccount(String.valueOf(SAVINGS_ID))
            .destinationPhone("88887777")
            .transferAmount(BigDecimal.TEN)
            .currencyCode("CRC")
            .status(SelfServiceSinpeTransfer.Status.PENDING_RECONCILIATION)
            .feeCollected(false)
            .notificationSent(false)
            .transferAuditId(55L)
            .createdAt(TEST_NOW)
            .updatedAt(TEST_NOW)
            .build();
    when(sinpeTransferRepository.findByClientReference("CLIENT-REF-REC-1"))
        .thenReturn(Optional.of(pending));
    when(sinpeExternalApiClient.getTransactionDetail("SINPE-REF-100"))
        .thenReturn(
            "{\"successful\":true,\"stateCode\":32,\"channelRefNumber\":\"SINPE-REF-100\"}");
    when(sinpeExternalApiClient.getPhoneInfo("88887777"))
        .thenReturn("{\"holder\":\"Maria Perez\"}");

    Map<String, Object> result =
        (Map<String, Object>) service.reconcileSinpeTransfer("CLIENT-REF-REC-1", "SINPE-REF-100");

    assertEquals("COMPLETED", result.get("status"));
    assertEquals(SelfServiceSinpeTransfer.Status.COMPLETED, pending.getStatus());
    assertEquals("SINPE-REF-100", pending.getGatewayReference());
    assertTrue(pending.isFeeCollected());
    assertEquals(888L, pending.getFeeTransactionId());
    assertTrue(pending.isNotificationSent());
    verify(feeCollectionService).collectFee(any());
    verify(transferAuditRepository).delete(pendingAudit);
    verify(applicationEventPublisher).publishEvent(any(SelfServiceNotificationEvent.class));

    // Reconciling again is idempotent: no duplicate fee or notification
    service.reconcileSinpeTransfer("CLIENT-REF-REC-1", "SINPE-REF-100");
    verify(feeCollectionService, times(1)).collectFee(any());
    verify(applicationEventPublisher, times(1))
        .publishEvent(any(SelfServiceNotificationEvent.class));
  }

  @Test
  @SuppressWarnings("unchecked")
  void reconcileSinpeTransfer_whenGatewayConfirmsRejection_marksFailedWithoutFeeOrNotification() {
    SelfServiceTransferAudit pendingAudit =
        SelfServiceTransferAudit.builder()
            .id(56L)
            .clientId(OWN_CLIENT_ID)
            .transferType("SINPE_MOVIL")
            .currencyCode("CRC")
            .transferAmount(BigDecimal.TEN)
            .status("PENDING_RECONCILIATION")
            .build();
    when(transferAuditRepository.findById(56L)).thenReturn(Optional.of(pendingAudit));
    SelfServiceSinpeTransfer pending =
        SelfServiceSinpeTransfer.builder()
            .id(11L)
            .clientReference("CLIENT-REF-REC-2")
            .approvalId(APPROVAL_ID)
            .appSelfServiceUserId(USER_ID)
            .clientId(OWN_CLIENT_ID)
            .savingsAccountId(SAVINGS_ID)
            .fromAccount(String.valueOf(SAVINGS_ID))
            .destinationPhone("88887777")
            .transferAmount(BigDecimal.TEN)
            .currencyCode("CRC")
            .status(SelfServiceSinpeTransfer.Status.PENDING_RECONCILIATION)
            .transferAuditId(56L)
            .createdAt(TEST_NOW)
            .updatedAt(TEST_NOW)
            .build();
    when(sinpeTransferRepository.findByClientReference("CLIENT-REF-REC-2"))
        .thenReturn(Optional.of(pending));
    when(sinpeExternalApiClient.getTransactionDetail("SINPE-REF-ERR"))
        .thenReturn("{\"successful\":false,\"error\":\"Rejected\"}");

    Map<String, Object> result =
        (Map<String, Object>) service.reconcileSinpeTransfer("CLIENT-REF-REC-2", "SINPE-REF-ERR");

    assertEquals("FAILED", result.get("status"));
    assertEquals(SelfServiceSinpeTransfer.Status.FAILED, pending.getStatus());
    assertEquals("FAILED", pendingAudit.getStatus());
    verify(transferApprovalRepository)
        .decide(
            eq(APPROVAL_ID),
            eq(SelfServiceTransferApproval.Status.APPROVED),
            eq(SelfServiceTransferApproval.Status.FAILED),
            eq(USER_ID),
            any());
    verifyNoInteractions(feeCollectionService, applicationEventPublisher);
  }

  @Test
  void confirmTransfer_sinpeDefinitiveGatewayRejection_marksFailedAndClearsRequestKeyWithoutFee() {
    ownSourceWithValidOtp();
    when(sinpeTransferRepository.saveAndFlush(any()))
        .thenAnswer(invocation -> invocation.getArgument(0));
    when(sinpeExternalApiClient.transferToPhone(any()))
        .thenThrow(
            new SinpeGatewayRejectedException("transferToPhone", "gateway_client_error", 400));

    AccountTransferConfirmRequest request = confirmRequest("SINPE_MOVIL");
    request.setToAccount(null);
    request.setToPhoneNumber("88887777");
    request.setTransferId("REQ-REJ-1");

    assertThrows(
        SinpeGatewayRejectedException.class, () -> service.confirmTransfer(request, httpRequest));

    ArgumentCaptor<SelfServiceSinpeTransfer> savedCaptor =
        ArgumentCaptor.forClass(SelfServiceSinpeTransfer.class);
    verify(sinpeTransferRepository, times(2)).saveAndFlush(savedCaptor.capture());
    SelfServiceSinpeTransfer finalSaved = savedCaptor.getValue();
    assertEquals(SelfServiceSinpeTransfer.Status.FAILED, finalSaved.getStatus());
    assertNull(finalSaved.getRequestKey());
    assertEquals("gateway_client_error", finalSaved.getErrorReason());
    verifyNoInteractions(feeCollectionService, applicationEventPublisher);
  }

  @Test
  void confirmTransfer_whenSinpeTransferIsInDispatchingState_blocksDuplicateRetry() {
    ownSourceWithValidOtp();
    SelfServiceSinpeTransfer inFlight =
        SelfServiceSinpeTransfer.builder()
            .id(12L)
            .clientReference("CLIENT-REF-INFLIGHT")
            .appSelfServiceUserId(USER_ID)
            .clientId(OWN_CLIENT_ID)
            .savingsAccountId(SAVINGS_ID)
            .fromAccount(String.valueOf(SAVINGS_ID))
            .destinationPhone("88887777")
            .transferAmount(BigDecimal.TEN)
            .currencyCode("CRC")
            .status(SelfServiceSinpeTransfer.Status.DISPATCHING)
            .build();
    when(sinpeTransferRepository
            .findFirstByClientIdAndFromAccountAndDestinationPhoneAndTransferAmountAndStatusInOrderByIdDesc(
                eq(OWN_CLIENT_ID),
                eq(String.valueOf(SAVINGS_ID)),
                eq("88887777"),
                eq(BigDecimal.TEN),
                any()))
        .thenReturn(Optional.of(inFlight));

    AccountTransferConfirmRequest duplicateReq = confirmRequest("SINPE_MOVIL");
    duplicateReq.setToAccount(null);
    duplicateReq.setToPhoneNumber("88887777");
    duplicateReq.setTransferId(null);

    GeneralPlatformDomainRuleException ex =
        assertThrows(
            GeneralPlatformDomainRuleException.class,
            () -> service.confirmTransfer(duplicateReq, httpRequest));
    assertEquals(
        "error.msg.sinpe.transfer.pending.reconciliation", ex.getGlobalisationMessageCode());
    verifyNoInteractions(sinpeExternalApiClient, feeCollectionService);
  }

  @Test
  void reconcileSinpeTransfer_whenAlreadyBeingReconciled_throwsInProgressError() {
    SelfServiceSinpeTransfer pending =
        SelfServiceSinpeTransfer.builder()
            .id(20L)
            .clientReference("CLIENT-REF-RACE")
            .appSelfServiceUserId(USER_ID)
            .clientId(OWN_CLIENT_ID)
            .savingsAccountId(SAVINGS_ID)
            .fromAccount(String.valueOf(SAVINGS_ID))
            .destinationPhone("88887777")
            .transferAmount(BigDecimal.TEN)
            .currencyCode("CRC")
            .status(SelfServiceSinpeTransfer.Status.PENDING_RECONCILIATION)
            .createdAt(TEST_NOW)
            .updatedAt(TEST_NOW)
            .build();
    when(sinpeTransferRepository.findByClientReference("CLIENT-REF-RACE"))
        .thenReturn(Optional.of(pending));
    when(sinpeTransferRepository.transitionStatus(any(), any(), any(), any())).thenReturn(0);

    GeneralPlatformDomainRuleException ex =
        assertThrows(
            GeneralPlatformDomainRuleException.class,
            () -> service.reconcileSinpeTransfer("CLIENT-REF-RACE", "SINPE-REF-RACE"));
    assertEquals("error.msg.sinpe.reconciliation.in.progress", ex.getGlobalisationMessageCode());
    verifyNoInteractions(sinpeExternalApiClient, feeCollectionService);
  }

  @Test
  void reconcileSinpeTransfer_whenGatewayDetailUnconfirmed_releasesClaimAndRejectsCompletion() {
    SelfServiceSinpeTransfer pending =
        SelfServiceSinpeTransfer.builder()
            .id(21L)
            .clientReference("CLIENT-REF-UNCONFIRMED")
            .appSelfServiceUserId(USER_ID)
            .clientId(OWN_CLIENT_ID)
            .savingsAccountId(SAVINGS_ID)
            .fromAccount(String.valueOf(SAVINGS_ID))
            .destinationPhone("88887777")
            .transferAmount(BigDecimal.TEN)
            .currencyCode("CRC")
            .status(SelfServiceSinpeTransfer.Status.PENDING_RECONCILIATION)
            .createdAt(TEST_NOW)
            .updatedAt(TEST_NOW)
            .build();
    when(sinpeTransferRepository.findByClientReference("CLIENT-REF-UNCONFIRMED"))
        .thenReturn(Optional.of(pending));
    when(sinpeExternalApiClient.getTransactionDetail("SINPE-REF-AMB"))
        .thenReturn("{\"message\":\"lookup recorded\"}");

    GeneralPlatformDomainRuleException ex =
        assertThrows(
            GeneralPlatformDomainRuleException.class,
            () -> service.reconcileSinpeTransfer("CLIENT-REF-UNCONFIRMED", "SINPE-REF-AMB"));
    assertEquals("error.msg.sinpe.reconciliation.unconfirmed", ex.getGlobalisationMessageCode());
    assertEquals(SelfServiceSinpeTransfer.Status.PENDING_RECONCILIATION, pending.getStatus());
    verifyNoInteractions(feeCollectionService, applicationEventPublisher);
  }

  @Test
  void reconcileSinpeTransfer_whenGatewayAmountMismatches_releasesClaimAndRejects() {
    SelfServiceSinpeTransfer pending =
        SelfServiceSinpeTransfer.builder()
            .id(22L)
            .clientReference("CLIENT-REF-MISMATCH")
            .appSelfServiceUserId(USER_ID)
            .clientId(OWN_CLIENT_ID)
            .savingsAccountId(SAVINGS_ID)
            .fromAccount(String.valueOf(SAVINGS_ID))
            .destinationPhone("88887777")
            .transferAmount(BigDecimal.TEN)
            .currencyCode("CRC")
            .status(SelfServiceSinpeTransfer.Status.PENDING_RECONCILIATION)
            .createdAt(TEST_NOW)
            .updatedAt(TEST_NOW)
            .build();
    when(sinpeTransferRepository.findByClientReference("CLIENT-REF-MISMATCH"))
        .thenReturn(Optional.of(pending));
    when(sinpeExternalApiClient.getTransactionDetail("SINPE-REF-MISMATCH"))
        .thenReturn(
            "{\"successful\":true,\"stateCode\":32,\"amount\":999,\"currency\":\"CRC\","
                + "\"phoneNumber\":\"88887777\"}");

    GeneralPlatformDomainRuleException ex =
        assertThrows(
            GeneralPlatformDomainRuleException.class,
            () -> service.reconcileSinpeTransfer("CLIENT-REF-MISMATCH", "SINPE-REF-MISMATCH"));
    assertEquals("error.msg.sinpe.reconciliation.mismatch", ex.getGlobalisationMessageCode());
    assertEquals(SelfServiceSinpeTransfer.Status.PENDING_RECONCILIATION, pending.getStatus());
    verifyNoInteractions(feeCollectionService, applicationEventPublisher);
  }

  @Test
  void reconcileSinpeTransfer_whenGatewayRefLinkedToOtherTransfer_rejectsDuplicateReference() {
    SelfServiceSinpeTransfer pending =
        SelfServiceSinpeTransfer.builder()
            .id(23L)
            .clientReference("CLIENT-REF-DUP1")
            .appSelfServiceUserId(USER_ID)
            .clientId(OWN_CLIENT_ID)
            .savingsAccountId(SAVINGS_ID)
            .fromAccount(String.valueOf(SAVINGS_ID))
            .destinationPhone("88887777")
            .transferAmount(BigDecimal.TEN)
            .currencyCode("CRC")
            .status(SelfServiceSinpeTransfer.Status.PENDING_RECONCILIATION)
            .createdAt(TEST_NOW)
            .updatedAt(TEST_NOW)
            .build();
    SelfServiceSinpeTransfer other =
        SelfServiceSinpeTransfer.builder()
            .id(24L)
            .clientReference("CLIENT-REF-OTHER")
            .gatewayReference("SINPE-REF-TAKEN")
            .build();
    when(sinpeTransferRepository.findByClientReference("CLIENT-REF-DUP1"))
        .thenReturn(Optional.of(pending));
    when(sinpeTransferRepository.findByGatewayReference("SINPE-REF-TAKEN"))
        .thenReturn(Optional.of(other));

    GeneralPlatformDomainRuleException ex =
        assertThrows(
            GeneralPlatformDomainRuleException.class,
            () -> service.reconcileSinpeTransfer("CLIENT-REF-DUP1", "SINPE-REF-TAKEN"));
    assertEquals(
        "error.msg.sinpe.reconciliation.duplicate.gateway.reference",
        ex.getGlobalisationMessageCode());
    assertEquals(SelfServiceSinpeTransfer.Status.PENDING_RECONCILIATION, pending.getStatus());
    verifyNoInteractions(sinpeExternalApiClient, feeCollectionService);
  }

  @Test
  @SuppressWarnings("unchecked")
  void reconcileSinpeTransfer_whenNotificationFailsAfterFeeCollected_retriesWithoutDuplicateFee() {
    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    when(savingsAccountRepositoryWrapper.findOneWithNotFoundDetection(SAVINGS_ID))
        .thenReturn(ownSavings);
    when(appSelfServiceUserRepository.findById(USER_ID)).thenReturn(Optional.of(user));
    when(feeCollectionService.collectFee(any()))
        .thenReturn(
            FeeCollectionResult.builder()
                .successful(true)
                .status(FeeCollectionResult.Status.COMPLETED)
                .transactionId(889L)
                .feeAmount(new BigDecimal("700.00"))
                .currency("CRC")
                .build());
    SelfServiceSinpeTransfer pending =
        SelfServiceSinpeTransfer.builder()
            .id(25L)
            .clientReference("CLIENT-REF-RETRY-FEE")
            .appSelfServiceUserId(USER_ID)
            .clientId(OWN_CLIENT_ID)
            .savingsAccountId(SAVINGS_ID)
            .fromAccount(String.valueOf(SAVINGS_ID))
            .destinationPhone("88887777")
            .transferAmount(BigDecimal.TEN)
            .currencyCode("CRC")
            .status(SelfServiceSinpeTransfer.Status.PENDING_RECONCILIATION)
            .feeCollected(false)
            .notificationSent(false)
            .createdAt(TEST_NOW)
            .updatedAt(TEST_NOW)
            .build();
    when(sinpeTransferRepository.findByClientReference("CLIENT-REF-RETRY-FEE"))
        .thenReturn(Optional.of(pending));
    when(sinpeExternalApiClient.getTransactionDetail("SINPE-REF-RETRY-FEE"))
        .thenReturn("{\"successful\":true,\"stateCode\":32}");
    java.util.concurrent.atomic.AtomicBoolean failFinalSaveOnce =
        new java.util.concurrent.atomic.AtomicBoolean(true);
    when(sinpeTransferRepository.saveAndFlush(any()))
        .thenAnswer(
            invocation -> {
              SelfServiceSinpeTransfer arg = invocation.getArgument(0);
              if (arg.getStatus() == SelfServiceSinpeTransfer.Status.COMPLETED
                  && failFinalSaveOnce.compareAndSet(true, false)) {
                arg.setStatus(SelfServiceSinpeTransfer.Status.RECONCILING);
                throw new RuntimeException("Transient DB error saving COMPLETED");
              }
              return arg;
            });

    assertThrows(
        RuntimeException.class,
        () -> service.reconcileSinpeTransfer("CLIENT-REF-RETRY-FEE", "SINPE-REF-RETRY-FEE"));
    assertTrue(pending.isFeeCollected());
    assertEquals(889L, pending.getFeeTransactionId());
    assertTrue(pending.isNotificationSent());
    assertEquals(SelfServiceSinpeTransfer.Status.PENDING_RECONCILIATION, pending.getStatus());

    Map<String, Object> retryResult =
        (Map<String, Object>)
            service.reconcileSinpeTransfer("CLIENT-REF-RETRY-FEE", "SINPE-REF-RETRY-FEE");
    assertEquals("COMPLETED", retryResult.get("status"));
    verify(feeCollectionService, times(1)).collectFee(any());
    verify(applicationEventPublisher, times(1))
        .publishEvent(any(SelfServiceNotificationEvent.class));
  }

  @Test
  @SuppressWarnings("unchecked")
  void reconcileSinpeTransferOutcome_validatesGatewayRefAndNotesAndCompletesWhenConfirmed() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            service.reconcileSinpeTransferOutcome(
                "CLIENT-REF-STAFF", true, " ", null, 77L, "Confirmed on bank portal"));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            service.reconcileSinpeTransferOutcome(
                "CLIENT-REF-STAFF", true, "GW-STAFF-1", null, 77L, " "));

    SavingsAccount ownSavings = savingsAccount(SAVINGS_ID, ownClient, new BigDecimal("100.00"));
    when(savingsAccountRepositoryWrapper.findOneWithNotFoundDetection(SAVINGS_ID))
        .thenReturn(ownSavings);
    when(appSelfServiceUserRepository.findById(USER_ID)).thenReturn(Optional.of(user));
    SelfServiceSinpeTransfer pending =
        SelfServiceSinpeTransfer.builder()
            .id(26L)
            .clientReference("CLIENT-REF-STAFF")
            .appSelfServiceUserId(USER_ID)
            .clientId(OWN_CLIENT_ID)
            .savingsAccountId(SAVINGS_ID)
            .fromAccount(String.valueOf(SAVINGS_ID))
            .destinationPhone("88887777")
            .transferAmount(BigDecimal.TEN)
            .currencyCode("CRC")
            .status(SelfServiceSinpeTransfer.Status.PENDING_RECONCILIATION)
            .createdAt(TEST_NOW)
            .updatedAt(TEST_NOW)
            .build();
    when(sinpeTransferRepository.findByClientReference("CLIENT-REF-STAFF"))
        .thenReturn(Optional.of(pending));

    Map<String, Object> result =
        (Map<String, Object>)
            service.reconcileSinpeTransferOutcome(
                "CLIENT-REF-STAFF", true, "GW-STAFF-1", null, 77L, "Verified in bank settlement");

    assertEquals("COMPLETED", result.get("status"));
    assertEquals("GW-STAFF-1", pending.getGatewayReference());
    assertEquals(77L, pending.getReconciledBy());
    assertEquals("Verified in bank settlement", pending.getReconciliationNotes());
  }

  @Test
  @SuppressWarnings("unchecked")
  void retrievePendingSinpeTransfersForReconciliation_returnsPendingWithLedgerCandidates() {
    SelfServiceSinpeTransfer pending =
        SelfServiceSinpeTransfer.builder()
            .id(27L)
            .clientReference("CLIENT-REF-LIST")
            .appSelfServiceUserId(USER_ID)
            .clientId(OWN_CLIENT_ID)
            .savingsAccountId(SAVINGS_ID)
            .fromAccount(String.valueOf(SAVINGS_ID))
            .destinationPhone("88887777")
            .transferAmount(BigDecimal.TEN)
            .currencyCode("CRC")
            .status(SelfServiceSinpeTransfer.Status.PENDING_RECONCILIATION)
            .errorReason("gateway_read_timeout")
            .createdAt(TEST_NOW)
            .updatedAt(TEST_NOW)
            .build();
    when(sinpeTransferRepository.findByStatusInOrderByIdAsc(any())).thenReturn(List.of(pending));
    when(jdbcTemplate.query(
            any(String.class),
            any(org.springframework.jdbc.core.RowMapper.class),
            any(),
            any(),
            any(),
            any()))
        .thenReturn(List.of(Map.of("transactionId", 501L, "receiptNumber", "GW-CAND-501")));

    List<Map<String, Object>> pendingList =
        service.retrievePendingSinpeTransfersForReconciliation();

    assertEquals(1, pendingList.size());
    assertEquals("CLIENT-REF-LIST", pendingList.get(0).get("clientReference"));
    List<Map<String, Object>> candidates =
        (List<Map<String, Object>>) pendingList.get(0).get("candidateLedgerReferences");
    assertEquals(1, candidates.size());
    assertEquals("GW-CAND-501", candidates.get(0).get("receiptNumber"));
  }

  // --- Finding 4: Remove recipient name from success logs ---

  @Test
  void confirmTransfer_successLogs_doNotContainRecipientName() {
    Logger logger =
        (Logger) LoggerFactory.getLogger(SelfAccountTransferWritePlatformServiceImpl.class);
    Level originalLevel = logger.getLevel();
    logger.setLevel(Level.DEBUG);
    ListAppender<ILoggingEvent> logAppender = new ListAppender<>();
    logAppender.start();
    logger.addAppender(logAppender);

    try {
      String sinpeRecipient = "Secret SINPE Recipient";
      String pinRecipient = "Secret PIN Recipient";

      ownSourceWithValidOtp();
      when(sinpeExternalApiClient.transferToPhone(any()))
          .thenReturn(
              "{\"operationId\":\"SINPE-LOG-1\",\"debitedAmount\":10,\"currency\":\"CRC\"}");
      when(sinpeExternalApiClient.getPhoneInfo("88887777"))
          .thenReturn("{\"holder\":\"" + sinpeRecipient + "\"}");
      AccountTransferConfirmRequest sinpeReq = confirmRequest("SINPE_MOVIL");
      sinpeReq.setToAccount(null);
      sinpeReq.setToPhoneNumber("88887777");
      service.confirmTransfer(sinpeReq, httpRequest);

      when(pinExternalTransferService.getAccountInfo("DEST-IBAN"))
          .thenReturn(
              "{\"holder\":\""
                  + pinRecipient
                  + "\",\"holderId\":\"1\",\"holderIdType\":1,\"currencyCode\":\"CRC\"}");
      when(pinExternalTransferService.executePinTransfer(any()))
          .thenReturn(
              "{\"operationId\":\"PIN-LOG-1\",\"amount\":10,\"currency\":\"CRC\",\"stateCode\":32}");
      service.confirmTransfer(confirmRequest("PIN"), httpRequest);

      List<String> messages =
          logAppender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
      assertFalse(
          messages.stream().anyMatch(m -> m.contains(sinpeRecipient)),
          "SINPE recipient name must not be logged");
      assertFalse(
          messages.stream().anyMatch(m -> m.contains(pinRecipient)),
          "PIN recipient name must not be logged");
      assertTrue(
          messages.stream().anyMatch(m -> m.contains("SINPE-LOG-1")),
          "Operational transaction ID should still be logged");
      assertTrue(
          messages.stream().anyMatch(m -> m.contains("PIN-LOG-1")),
          "Operational PIN transaction ID should still be logged");
    } finally {
      logger.detachAppender(logAppender);
      logger.setLevel(originalLevel);
      logAppender.stop();
    }
  }

  private static String errorCodes(PlatformApiDataValidationException ex) {
    return ex.getErrors().stream()
        .map(error -> error.getUserMessageGlobalisationCode())
        .collect(Collectors.joining(","));
  }
}
