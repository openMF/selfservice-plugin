/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.service;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.configuration.domain.ConfigurationDomainService;
import org.apache.fineract.infrastructure.core.api.JsonCommand;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
import org.apache.fineract.infrastructure.core.data.DataValidatorBuilder;
import org.apache.fineract.infrastructure.core.exception.AbstractPlatformResourceNotFoundException;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.infrastructure.core.service.ExternalIdFactory;
import org.apache.fineract.infrastructure.core.service.TransactionDateManagementService;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.organisation.office.service.OfficeReadPlatformService;
import org.apache.fineract.portfolio.account.PortfolioAccountType;
import org.apache.fineract.portfolio.account.service.AccountTransfersReadPlatformService;
import org.apache.fineract.portfolio.account.service.AccountTransfersWritePlatformService;
import org.apache.fineract.portfolio.client.data.ClientData;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.portfolio.client.domain.LegalForm;
import org.apache.fineract.portfolio.client.service.ClientReadPlatformService;
import org.apache.fineract.portfolio.loanaccount.service.LoanAssembler;
import org.apache.fineract.portfolio.savings.DepositAccountType;
import org.apache.fineract.portfolio.savings.data.SavingsAccountTransactionData;
import org.apache.fineract.portfolio.savings.domain.SavingsAccount;
import org.apache.fineract.portfolio.savings.domain.SavingsAccountAssembler;
import org.apache.fineract.portfolio.savings.domain.SavingsAccountRepositoryWrapper;
import org.apache.fineract.portfolio.savings.domain.SavingsAccountTransaction;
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
import org.apache.fineract.selfservice.account.data.SameBankTransferCustomData;
import org.apache.fineract.selfservice.account.data.SameBankTransferResponseData;
import org.apache.fineract.selfservice.account.data.SelfAccountTemplateData;
import org.apache.fineract.selfservice.account.data.SelfAccountTransferDataValidator;
import org.apache.fineract.selfservice.account.data.SinpeTransferRequest;
import org.apache.fineract.selfservice.account.domain.SelfServiceAccountTransferRepository;
import org.apache.fineract.selfservice.account.domain.SelfServiceSameBankTransferAudit;
import org.apache.fineract.selfservice.account.domain.SelfServiceSameBankTransferAuditRepository;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferApproval;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferApprovalRepository;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferAudit;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferAuditRepository;
import org.apache.fineract.selfservice.account.exception.BeneficiaryTransferLimitExceededException;
import org.apache.fineract.selfservice.account.exception.DailyTPTTransactionAmountLimitExceededException;
import org.apache.fineract.selfservice.api.data.TransactionDateRequest;
import org.apache.fineract.selfservice.dualapproval.service.DualApprovalSettingsService;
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
import org.apache.fineract.selfservice.transactionpin.service.TransactionAuthorizationGuard;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserClientMapping;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
@Slf4j
public class SelfAccountTransferWritePlatformServiceImpl
    implements SelfAccountTransferWritePlatformService {

  private final PlatformSelfServiceSecurityContext context;
  private final AccountTransferQuoteService quoteService;
  private final SinpeExternalApiClient sinpeExternalApiClient;
  private final SelfServiceRegistrationRepository registrationRepository;
  private final ApplicationEventPublisher applicationEventPublisher;
  private final Environment env;
  private final FromJsonHelper fromApiJsonHelper;
  private final NotificationCooldownCache notificationCooldownCache;

  private final AccountTransfersWritePlatformService accountTransfersWritePlatformService;
  private final ExternalIdFactory externalIdFactory;
  private final SelfAccountTransferDataValidator dataValidator;
  private final SelfBeneficiariesTPTReadPlatformService tptBeneficiaryReadPlatformService;
  private final ConfigurationDomainService configurationDomainService;
  private final AccountTransfersReadPlatformService accountTransfersReadPlatformService;
  private final ClientReadPlatformService clientReadPlatformService;
  private final OfficeReadPlatformService officeReadPlatformService;
  private final PinExternalTransferService pinExternalTransferService;
  private final JdbcTemplate jdbcTemplate;
  private final DualApprovalSettingsService dualApprovalSettingsService;
  private final Gson gson = new Gson();

  private final SavingsAccountAssembler savingsAccountAssembler;
  private final LoanAssembler loanAssembler;
  private final SavingsAccountRepositoryWrapper savingsAccountRepositoryWrapper;

  private final SelfServiceSameBankTransferAuditRepository sameBankTransferAuditRepository;

  /** MX-488: step-up (OTP) enforcement; a no-op unless enabled for the tenant. */
  private final StepUpGuard stepUpGuard;

  private final TransactionAuthorizationGuard authorizationGuard;

  /** MX-489: transfers held for a second signatory. */
  private final SelfServiceTransferApprovalRepository transferApprovalRepository;

  private final AppSelfServiceUserRepository appSelfServiceUserRepository;

  /** Lets an approval commit before the transfer executes (at most once). */
  private final TransactionTemplate transactionTemplate;

  private static final DateTimeFormatter REF_DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");

  private static final String FINERACT_TRANSFER_DATE_FORMAT = "dd MMMM yyyy";
  private static final String FINERACT_TRANSFER_LOCALE = "en";

  private final SavingsAccountTransactionRepository savingsAccountTransactionRepository;
  private final SelfServiceAccountTransferRepository selfServiceAccountTransferRepository;
  private final SelfServiceTransferAuditRepository transferAuditRepository;
  private final SelfServiceFeeCollectionService feeCollectionService;

  /** Centralized multi-tenant LocalDate / LocalDateTime / format helpers. */
  private final TransactionDateUtil transactionDateUtil;

  /**
   * Higher-level API date processing (validates + formats via {@link TransactionDateUtil}). Used so
   * any client-supplied transfer date is normalized tenant-safely before policy overrides it.
   */
  private final TransactionDateManagementService transactionDateManagementService;

  private final NotificationDeliveryModeUtil notificationDeliveryModeUtil;

  private final SavingsAccountReadPlatformService savingsAccountReadPlatformService;

  private final PaymentDetailService paymentDetailService;

  // =====================================================================
  //  PREPARE
  // =====================================================================
  @Override
  @Transactional
  public Object prepareTransfer(final AccountTransferPrepareRequest request) {
    log.info("PREPARE: Processing new incoming transfer request from DTO.");

    final AppSelfServiceUser currentUser = this.context.authenticatedSelfServiceUser();

    final String fromAccount = request.getFromAccount();
    final String toAccount = request.getToAccount();
    final BigDecimal transferAmount = request.getTransferAmount();
    final String transferType = request.getTransferType();
    final String currencyCode = request.getCurrencyCode();
    final String transferDescription = buildTransferDescription(request);
    final String reference = request.getReference();

    validatePrepareRequest(request);

    SavingsAccount sourceSavingsAccount =
        validateSourceAccountOwnership(currentUser, fromAccount, request.getFromAccountType());

    validateDestinationAccount(currentUser.getId(), toAccount, transferType);

    log.info("PREPARE: Validating status and funds of the local source account: {}", fromAccount);

    BigDecimal feeAmount = BigDecimal.ZERO;
    try {
      AccountTransferQuoteResponse quote =
          this.quoteService.calculateFee(request, sourceSavingsAccount.getClient());
      if (quote != null && quote.getFeeAmount() != null) {
        feeAmount = quote.getFeeAmount();
      }
    } catch (DataAccessException e) {
      throw e;
    } catch (Exception e) {
      log.warn("PREPARE: Could not calculate fee during prepare stage, defaulting to 0", e);
    }

    BigDecimal totalAmount = transferAmount.add(feeAmount);

    validateSufficientFunds(sourceSavingsAccount, transferAmount, feeAmount);

    Map<String, Object> prepareResponse = new HashMap<>();
    prepareResponse.put("status", "PREPARED");
    prepareResponse.put("fromAccount", fromAccount);
    prepareResponse.put("toAccount", toAccount);
    prepareResponse.put("transferAmount", transferAmount);
    prepareResponse.put("feeAmount", feeAmount);
    prepareResponse.put("totalAmount", totalAmount);
    prepareResponse.put("transferType", transferType);
    prepareResponse.put("currencyCode", currencyCode);
    prepareResponse.put(
        "message",
        "The destination account was verified and the status is suitable to proceed with the"
            + " quote.");

    log.info(
        "PREPARE: Transfer successfully validated and prepared for destination: {}", toAccount);
    return prepareResponse;
  }

  // =====================================================================
  //  QUOTE
  // =====================================================================
  @Override
  @Transactional
  public Object quoteTransfer(final AccountTransferPrepareRequest request) {
    log.info("QUOTE: Starting quote for channel: {}", request.getTransferType());

    validateQuoteRequest(request);

    final AppSelfServiceUser currentUser = this.context.authenticatedSelfServiceUser();
    SavingsAccount sourceSavingsAccount =
        validateSourceAccountOwnership(
            currentUser, request.getFromAccount(), request.getFromAccountType());

    Client sourceClient = sourceSavingsAccount.getClient();

    final AccountTransferQuoteResponse quote =
        this.quoteService.calculateFee(request, sourceClient);

    validateSufficientFunds(
        sourceSavingsAccount, request.getTransferAmount(), quote.getFeeAmount());

    log.info("QUOTE: Quote calculated. Triggering new security OTP dispatch.");

    String destinationTarget =
        "SINPE_MOVIL".equalsIgnoreCase(request.getTransferType())
            ? request.getToPhoneNumber()
            : request.getToAccount();

    // MX-488: when step-up protects the confirmation, the OTP is requested explicitly through
    // /v1/self/stepup/challenges (bound to this payload) instead of being sent as a side effect of
    // a quote.
    if (!isAuthorizationProtected(StepUpAction.CONFIRM_TRANSFER)) {
      cleanupOldOtpRegistrations(sourceClient, currentUser);
      releaseOtpCooldown(currentUser);

      generateAndSendOtpForQuote(
          currentUser, sourceClient, destinationTarget, request.getTransferAmount());
    }
    return this.gson.toJson(quote);
  }

  /** Consumes this user's transfer OTPs older than 10 minutes; other signatories' are untouched. */
  private void cleanupOldOtpRegistrations(Client client, AppSelfServiceUser user) {
    try {
      LocalDateTime cutoff = transactionDateUtil.getCurrentTenantLocalDateTime().minusMinutes(10);
      int updated =
          registrationRepository.markOldOtpsAsConsumed(
              client.getId(), user.getUsername(), SelfServiceRequestType.ACCOUNT_TRANSFER, cutoff);
      if (updated > 0) {
        log.info("QUOTE: Cleaned up {} stale OTP records for client {}", updated, client.getId());
      }
    } catch (Exception e) {
      log.warn("Failed to cleanup old OTPs (non-fatal)", e);
    }
  }

  private void releaseOtpCooldown(AppSelfServiceUser user) {
    try {
      String cacheKey =
          NotificationCooldownCache.keyFor(
              SelfServiceNotificationEvent.Type.TRANSFER_OTP, user.getId());
      notificationCooldownCache.release(cacheKey);
      log.info("QUOTE: Released OTP cooldown for user {}", user.getId());
    } catch (Exception e) {
      log.warn("Failed to release OTP cooldown (non-fatal)", e);
    }
  }

  private void releaseTransferSuccessCooldown(AppSelfServiceUser user) {
    try {
      String cacheKey =
          NotificationCooldownCache.keyFor(
              SelfServiceNotificationEvent.Type.TRANSFER_SUCCESS, user.getId());
      notificationCooldownCache.release(cacheKey);
      log.info(
          "CONFIRM: Released TRANSFER_SUCCESS cooldown key={} for user {}", cacheKey, user.getId());
    } catch (Exception e) {
      log.warn("Failed to release TRANSFER_SUCCESS cooldown (non-fatal)", e);
    }
  }

  // =====================================================================
  //  CONFIRM
  // =====================================================================
  @Override
  @Transactional
  public Object confirmTransfer(
      AccountTransferConfirmRequest request, HttpServletRequest httpRequest) {
    AppSelfServiceUser user = context.authenticatedSelfServiceUser();
    user.validateHasCreatePermission("ACCOUNTTRANSFER");

    SavingsAccount sourceSavingsAccount =
        validateSourceAccountOwnership(
            user, request.getFromAccount(), request.getFromAccountType());

    // Checked before the OTP, so a refused transfer doesn't use it up
    validateDestinationIsSavings(request);
    checkLimitsOfConfirmedTransfer(request, user, sourceSavingsAccount);

    Client sourceClient = sourceSavingsAccount.getClient();
    AccountTransferQuoteResponse confirmedFee = confirmConvertedFee(request, sourceClient);
    boolean held = requiresDualApproval(sourceSavingsAccount, request.getTransferAmount());
    if (held) {
      requireApproverOtpAvailable();
      // Locks the signatories before the OTP or PIN rows, the order approveTransfer takes them in
      requireAnotherActiveSignatory(sourceClient.getId(), user.getId());
    }
    // MX-488: with step-up enabled for CONFIRM_TRANSFER the in-line OTP is replaced by a
    // single-use step-up token bound to this exact transfer; otherwise the legacy OTP applies.
    if (isAuthorizationProtected(StepUpAction.CONFIRM_TRANSFER)) {
      requireStepUpForConfirm(request, httpRequest);
    } else {
      validateOtp(request, sourceClient, user);
    }

    if (held) {
      return holdForApproval(request, user, sourceSavingsAccount, confirmedFee);
    }
    return executeConfirmedTransfer(request, user, sourceSavingsAccount, httpRequest, confirmedFee);
  }

  /**
   * Funds check and channel dispatch of a confirmed transfer. Shared by {@link #confirmTransfer}
   * and {@link #approveTransfer}, which replays the initiator's request as the initiator.
   */
  private Object executeConfirmedTransfer(
      AccountTransferConfirmRequest request,
      AppSelfServiceUser user,
      SavingsAccount sourceSavingsAccount,
      HttpServletRequest httpRequest,
      AccountTransferQuoteResponse confirmedFee) {
    validateSufficientFunds(
        sourceSavingsAccount,
        request.getTransferAmount(),
        feeForBalanceCheck(request, sourceSavingsAccount.getClient(), confirmedFee));

    log.info(
        "CONFIRM: Starting two-step processing for channel: {} | Fee: {}",
        request.getTransferType(),
        request.getFeeAmount() != null ? request.getFeeAmount() : BigDecimal.ZERO);

    String cleanDestination =
        request.getToAccount() != null ? request.getToAccount().replaceAll("\\s+", "") : "";

    if ("PIN".equalsIgnoreCase(request.getTransferType())) {
      log.info("CONFIRM -> PIN account detected. Executing PIN transfer.");
      return executePinTransfer(request, user, sourceSavingsAccount, httpRequest, confirmedFee);
    } else if ("SINPE_MOVIL".equalsIgnoreCase(request.getTransferType())) {
      log.info("CONFIRM -> SINPE_MOVIL account detected. Executing SINPE_MOVIL transfer.");
      return executeSinpeTransfer(request, user, sourceSavingsAccount, httpRequest, confirmedFee);
    } else if (isSameBankIbanAccount(cleanDestination)
        || "SAME_BANK".equalsIgnoreCase(request.getTransferType())) {
      log.info("CONFIRM -> Internal account detected. Executing local transfer.");
      return executeInternalTransfer(
          request, user, sourceSavingsAccount, httpRequest, confirmedFee);
    } else {
      log.info("CONFIRM -> Fallback to internal transfer.");
      return executeInternalTransfer(
          request, user, sourceSavingsAccount, httpRequest, confirmedFee);
    }
  }

  private AccountTransferQuoteResponse confirmConvertedFee(
      AccountTransferConfirmRequest request, Client sourceClient) {
    AccountTransferQuoteResponse quote =
        quoteService.calculateConvertedFeeForConfirmation(request, sourceClient).orElse(null);
    if (quote != null
        && (request.getFeeAmount() == null
            || request.getFeeAmount().compareTo(quote.getFeeAmount()) != 0)) {
      final List<ApiParameterError> errors = new ArrayList<>();
      new DataValidatorBuilder(errors)
          .resource("accounttransfer")
          .parameter("feeAmount")
          .value(request.getFeeAmount())
          .failWithCode(
              "fee.reconfirmation.required",
              "The transfer fee must be confirmed at the current rate. Request a new quote and"
                  + " confirm the quoted fee.");
      throw new PlatformApiDataValidationException(errors);
    }
    return quote;
  }

  /** The client's fee, or a recalculated quote when the client sent none. */
  private BigDecimal feeForBalanceCheck(
      AccountTransferConfirmRequest request,
      Client client,
      AccountTransferQuoteResponse confirmedFee) {
    if (confirmedFee != null) {
      return confirmedFee.getFeeAmount();
    }
    BigDecimal feeAmountFromClient =
        request.getFeeAmount() != null ? request.getFeeAmount() : BigDecimal.ZERO;
    if (feeAmountFromClient.compareTo(BigDecimal.ZERO) > 0) {
      // The tenant may have disabled fees since the client received its quote.
      if (!quoteService.isFeeCollectionEnabled()) {
        return BigDecimal.ZERO;
      }
      return feeAmountFromClient;
    }
    try {
      AccountTransferPrepareRequest quoteReq = new AccountTransferPrepareRequest();
      quoteReq.setTransferType(request.getTransferType());
      quoteReq.setCurrencyCode(request.getCurrencyCode());
      quoteReq.setTransferMode(request.getTransferMode());
      quoteReq.setTransferAmount(request.getTransferAmount());
      AccountTransferQuoteResponse quote = quoteService.calculateFee(quoteReq, client);
      if (quote != null && quote.getFeeAmount() != null) {
        return quote.getFeeAmount();
      }
    } catch (DataAccessException e) {
      throw e;
    } catch (Exception e) {
      log.warn("CONFIRM: Could not re-calculate fee for balance check, using client value", e);
    }
    return feeAmountFromClient;
  }

  // =====================================================================
  //  DUAL APPROVAL (MX-489)
  // =====================================================================

  /**
   * True when the tenant has dual approval enabled, the source client is an ENTITY with an approval
   * threshold for the source account's currency, and {@code amount} (fee excluded) is greater than
   * or equal to it. The currency comes from the account, never from the request, so it cannot be
   * changed to dodge the threshold. Switch off or no threshold row means no dual approval, which
   * keeps the existing flow for every other tenant and client.
   */
  private boolean requiresDualApproval(SavingsAccount sourceSavingsAccount, BigDecimal amount) {
    Client client = sourceSavingsAccount.getClient();
    if (client == null
        || !LegalForm.ENTITY.getValue().equals(client.getLegalForm())
        || !isDualApprovalEnabled()) {
      return false;
    }
    List<BigDecimal> thresholds =
        jdbcTemplate.queryForList(
            "SELECT threshold_amount FROM m_selfservice_client_approval_threshold"
                + " WHERE client_id = ? AND currency_code = ?",
            BigDecimal.class,
            client.getId(),
            sourceSavingsAccount.getCurrency().getCode());
    return !thresholds.isEmpty() && amount != null && amount.compareTo(thresholds.get(0)) >= 0;
  }

  /**
   * Per-tenant switch {@code SELF_SERVICE_DUAL_APPROVAL.enabled}, seeded {@code false} by 087. Read
   * per call, like the other per-tenant settings, so one tenant never sees another's value. A read
   * error is not swallowed: falling back to "off" would let a large transfer skip the approval.
   */
  private boolean isDualApprovalEnabled() {
    List<String> values =
        jdbcTemplate.queryForList(
            "SELECT p.value FROM c_external_service_properties p JOIN c_external_service s ON"
                + " p.external_service_id = s.id"
                + " WHERE s.name = 'SELF_SERVICE_DUAL_APPROVAL' AND p.name = 'enabled'",
            String.class);
    return !values.isEmpty() && Boolean.parseBoolean(StringUtils.trim(values.get(0)));
  }

  /**
   * The legacy {@code POST /accounttransfers} path cannot hold a transfer, so it refuses one that
   * needs a second signature instead of letting it bypass the approval.
   */
  private void rejectIfDualApprovalRequired(Map<String, Object> params) {
    SelfAccountTemplateData from = (SelfAccountTemplateData) params.get("fromAccount");
    if (from == null || !PortfolioAccountType.SAVINGS.getValue().equals(from.getAccountType())) {
      return;
    }
    SavingsAccount source =
        savingsAccountRepositoryWrapper.findOneWithNotFoundDetection(from.getAccountId());
    if (requiresDualApproval(source, (BigDecimal) params.get("transactionAmount"))) {
      throw approvalError(
          "dual.approval.required",
          "This transfer needs a second signature. Use the transfer confirm endpoint.");
    }
  }

  /**
   * Stores the confirmed request (without its OTP) as a PENDING approval instead of executing it.
   * Refuses up front what the approval would refuse later: no approver OTP, or too little funds.
   */
  private Object holdForApproval(
      AccountTransferConfirmRequest request,
      AppSelfServiceUser initiator,
      SavingsAccount sourceSavingsAccount,
      AccountTransferQuoteResponse confirmedFee) {
    validateSufficientFunds(
        sourceSavingsAccount,
        request.getTransferAmount(),
        feeForBalanceCheck(request, sourceSavingsAccount.getClient(), confirmedFee));

    request.setOtp(null);
    SelfServiceTransferApproval approval =
        transferApprovalRepository.saveAndFlush(
            SelfServiceTransferApproval.builder()
                .clientId(sourceSavingsAccount.getClient().getId())
                .requestedBy(initiator.getId())
                .status(SelfServiceTransferApproval.Status.PENDING)
                .transferAmount(request.getTransferAmount())
                .currencyCode(sourceSavingsAccount.getCurrency().getCode())
                .requestJson(gson.toJson(request))
                .createdAt(transactionDateUtil.getCurrentTenantLocalDateTime())
                .build());

    log.info(
        "CONFIRM: transfer held for a second signature, approvalId={}, clientId={}",
        approval.getId(),
        approval.getClientId());

    Map<String, Object> response = new HashMap<>();
    response.put("status", "PENDING_APPROVAL");
    response.put("approvalId", approval.getId());
    response.put("message", "The transfer is waiting for the approval of a second signatory.");
    return gson.toJson(response);
  }

  @Override
  @Transactional(readOnly = true)
  public Object retrievePendingApprovals() {
    AppSelfServiceUser user = context.authenticatedSelfServiceUser();
    List<Long> clientIds = signatoryClientIds(user.getId());
    if (clientIds.isEmpty()) {
      return gson.toJson(List.of());
    }
    List<Map<String, Object>> items =
        transferApprovalRepository
            .findByClientIdInAndStatusOrderByIdAsc(
                clientIds, SelfServiceTransferApproval.Status.PENDING)
            .stream()
            .map(approval -> toApprovalView(approval, user))
            .toList();
    return gson.toJson(items);
  }

  /**
   * Second signature, executed at most once. The approval is committed on its own before any money
   * moves: PIN and SINPE send funds through an external gateway that a local rollback cannot undo,
   * so a failure must never put the approval back to PENDING where it could be approved again. A
   * failed execution ends as FAILED, to be reconciled before the initiator submits a new transfer.
   */
  @Override
  public Object approveTransfer(Long approvalId, HttpServletRequest httpRequest) {
    AppSelfServiceUser approver = context.authenticatedSelfServiceUser();
    approver.validateHasCreatePermission("ACCOUNTTRANSFER");

    ClaimedApproval claimed =
        newTransaction().execute(status -> claimApproval(approvalId, approver, httpRequest));
    Long claimedId = claimed.id();

    try {
      return newTransaction()
          .execute(
              status -> {
                ApprovedTransfer transfer = resolveApprovedTransfer(claimedId);
                log.info(
                    "APPROVAL: approvalId={} approved by userId={}, executing for userId={}",
                    claimedId,
                    approver.getId(),
                    transfer.initiator().getId());
                return executeConfirmedTransfer(
                    transfer.request(),
                    transfer.initiator(),
                    transfer.source(),
                    httpRequest,
                    claimed.confirmedFee());
              });
    } catch (RuntimeException e) {
      log.error(
          "APPROVAL: approvalId={} failed after approval; marked FAILED for reconciliation",
          claimedId,
          e);
      newTransaction()
          .executeWithoutResult(
              status ->
                  transferApprovalRepository.decide(
                      claimedId,
                      SelfServiceTransferApproval.Status.APPROVED,
                      SelfServiceTransferApproval.Status.FAILED,
                      approver.getId(),
                      transactionDateUtil.getCurrentTenantLocalDateTime()));
      throw e;
    }
  }

  /**
   * Checks everything that can be rejected up front (so a predictable refusal never burns the
   * approval or the OTP), consumes the step-up grant and moves PENDING to APPROVED.
   */
  private ClaimedApproval claimApproval(
      Long approvalId, AppSelfServiceUser approver, HttpServletRequest httpRequest) {
    SelfServiceTransferApproval approval = requireDecidableBy(approvalId, approver);
    requireApproverOtpAvailable();
    ApprovedTransfer transfer = resolveApprovedTransfer(approval.getId());
    validateDestinationIsSavings(transfer.request());
    AccountTransferQuoteResponse confirmedFee =
        confirmConvertedFee(transfer.request(), transfer.source().getClient());
    validateSufficientFunds(
        transfer.source(),
        transfer.request().getTransferAmount(),
        feeForBalanceCheck(transfer.request(), transfer.source().getClient(), confirmedFee));
    checkLimitsOfConfirmedTransfer(transfer.request(), transfer.initiator(), transfer.source());
    requireAuthorization(
        StepUpAction.APPROVE_SECOND_SIGNATURE,
        httpRequest,
        () ->
            StepUpPayloadHasher.hash(
                StepUpAction.APPROVE_SECOND_SIGNATURE,
                Map.of("approvalId", String.valueOf(approval.getId()))),
        approval.getTransferAmount());
    decide(approval, SelfServiceTransferApproval.Status.APPROVED, approver);
    return new ClaimedApproval(approval.getId(), confirmedFee);
  }

  private record ClaimedApproval(Long id, AccountTransferQuoteResponse confirmedFee) {}

  /** The held request, replayed as its initiator from the initiator's source account. */
  private record ApprovedTransfer(
      AppSelfServiceUser initiator, SavingsAccount source, AccountTransferConfirmRequest request) {}

  /** The initiator must still be active, allowed to transfer and own the source account. */
  private ApprovedTransfer resolveApprovedTransfer(Long approvalId) {
    SelfServiceTransferApproval approval =
        transferApprovalRepository.findById(approvalId).orElseThrow();
    AppSelfServiceUser initiator =
        appSelfServiceUserRepository.findById(approval.getRequestedBy()).orElse(null);
    if (initiator == null || initiator.isDeleted() || !initiator.isEnabled()) {
      throw approvalError("initiator.inactive", "The user who requested the transfer is inactive.");
    }
    initiator.validateHasCreatePermission("ACCOUNTTRANSFER");

    AccountTransferConfirmRequest request =
        gson.fromJson(approval.getRequestJson(), AccountTransferConfirmRequest.class);
    SavingsAccount source =
        validateSourceAccountOwnership(
            initiator, request.getFromAccount(), request.getFromAccountType());
    return new ApprovedTransfer(initiator, source, request);
  }

  /** A REQUIRES_NEW transaction, so what it commits survives a later failure of the caller. */
  private TransactionTemplate newTransaction() {
    TransactionTemplate template =
        new TransactionTemplate(transactionTemplate.getTransactionManager());
    template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    return template;
  }

  @Override
  @Transactional
  public Object rejectTransfer(Long approvalId) {
    AppSelfServiceUser approver = context.authenticatedSelfServiceUser();
    approver.validateHasCreatePermission("ACCOUNTTRANSFER");
    SelfServiceTransferApproval approval = requireDecidableBy(approvalId, approver);
    decide(approval, SelfServiceTransferApproval.Status.REJECTED, approver);

    log.info("APPROVAL: approvalId={} rejected by userId={}", approval.getId(), approver.getId());
    Map<String, Object> response = new HashMap<>();
    response.put("status", "REJECTED");
    response.put("approvalId", approval.getId());
    return gson.toJson(response);
  }

  /**
   * The caller must be an active signatory of the approval's client, must not be its initiator, and
   * the approval must still be pending. A missing approval and one of another client give the same
   * error, so approval ids cannot be probed.
   */
  private SelfServiceTransferApproval requireDecidableBy(
      Long approvalId, AppSelfServiceUser approver) {
    SelfServiceTransferApproval approval =
        approvalId == null ? null : transferApprovalRepository.findById(approvalId).orElse(null);
    if (approval == null || !isActiveSignatory(approval.getClientId(), approver.getId())) {
      throw approvalError("not.found", "Transfer approval not found.");
    }
    if (approval.getRequestedBy().equals(approver.getId())) {
      throw approvalError(
          "initiator.cannot.decide", "The initiator cannot approve or reject their own transfer.");
    }
    if (approval.getStatus() != SelfServiceTransferApproval.Status.PENDING) {
      throw alreadyDecided();
    }
    return approval;
  }

  /** Atomic PENDING to final status; the loser of a concurrent decision gets "already decided". */
  private void decide(
      SelfServiceTransferApproval approval,
      SelfServiceTransferApproval.Status decision,
      AppSelfServiceUser approver) {
    int updated =
        transferApprovalRepository.decide(
            approval.getId(),
            SelfServiceTransferApproval.Status.PENDING,
            decision,
            approver.getId(),
            transactionDateUtil.getCurrentTenantLocalDateTime());
    if (updated != 1) {
      throw alreadyDecided();
    }
  }

  /**
   * Fails closed: without step-up protecting {@code APPROVE_SECOND_SIGNATURE} the approver would
   * approve without an OTP, and no challenge could be issued for it either.
   */
  private void requireApproverOtpAvailable() {
    if (!isAuthorizationProtected(StepUpAction.APPROVE_SECOND_SIGNATURE)) {
      throw approvalError(
          "otp.not.configured",
          "Dual approval needs step-up enabled for APPROVE_SECOND_SIGNATURE on this tenant.");
    }
  }

  /**
   * Fails closed: a held transfer that only the initiator could decide would stay PENDING forever,
   * since the initiator cannot decide it and held transfers do not expire.
   */
  private void requireAnotherActiveSignatory(Long clientId, Long initiatorId) {
    if (dualApprovalSettingsService.lockSigners(clientId).stream().allMatch(initiatorId::equals)) {
      throw approvalError(
          "no.other.signatory", "No other active signatory can approve this transfer.");
    }
  }

  /** Clients where the self-service user is an active signatory. */
  private List<Long> signatoryClientIds(Long appUserId) {
    return jdbcTemplate.queryForList(
        "SELECT client_id FROM m_selfservice_entity_signatory WHERE appuser_id = ? AND is_active ="
            + " ?",
        Long.class,
        appUserId,
        true);
  }

  /**
   * Whether the self-service user is an active signatory of the client. Locks the row until the
   * transaction ends, so a revoke cannot commit between this check and the decision.
   */
  private boolean isActiveSignatory(Long clientId, Long appUserId) {
    return !jdbcTemplate
        .queryForList(
            "SELECT id FROM m_selfservice_entity_signatory"
                + " WHERE client_id = ? AND appuser_id = ? AND is_active = ? FOR UPDATE",
            Long.class,
            clientId,
            appUserId,
            true)
        .isEmpty();
  }

  /**
   * The approval as listed to a signatory. {@code canDecide} is false for the initiator, who sees
   * their own held transfer but cannot approve it.
   */
  private Map<String, Object> toApprovalView(
      SelfServiceTransferApproval approval, AppSelfServiceUser viewer) {
    AccountTransferConfirmRequest request =
        gson.fromJson(approval.getRequestJson(), AccountTransferConfirmRequest.class);
    Map<String, Object> view = new HashMap<>();
    view.put("approvalId", approval.getId());
    view.put("clientId", approval.getClientId());
    view.put("requestedBy", approval.getRequestedBy());
    view.put("transferAmount", approval.getTransferAmount());
    view.put("currencyCode", approval.getCurrencyCode());
    view.put("transferType", request.getTransferType());
    view.put("fromAccount", request.getFromAccount());
    view.put("toAccount", request.getToAccount());
    view.put("toPhoneNumber", request.getToPhoneNumber());
    view.put("createdAt", String.valueOf(approval.getCreatedAt()));
    view.put("canDecide", !approval.getRequestedBy().equals(viewer.getId()));
    return view;
  }

  /** The approval is no longer PENDING. */
  private PlatformApiDataValidationException alreadyDecided() {
    return approvalError("already.decided", "This transfer was already approved or rejected.");
  }

  /** A 400 with code {@code validation.msg.transferapproval.approvalId.<code>}. */
  private PlatformApiDataValidationException approvalError(String code, String message) {
    final List<ApiParameterError> errors = new ArrayList<>();
    new DataValidatorBuilder(errors)
        .resource("transferapproval")
        .reset()
        .parameter("approvalId")
        .failWithCode(code, message);
    return new PlatformApiDataValidationException(errors);
  }

  // =====================================================================
  //  CREATE TRANSFER  (legacy TPT path)
  // =====================================================================
  @Override
  @Transactional
  public CommandProcessingResult createTransfer(
      String type, String apiRequestBodyAsJson, HttpServletRequest httpRequest) {
    Map<String, Object> params = dataValidator.validateCreate(type, apiRequestBodyAsJson);
    if ("tpt".equals(type)) {
      checkForLimits(params);
    }
    rejectIfDualApprovalRequired(params);
    requireStepUpForTransfer(type, params, httpRequest);

    JsonCommand command = createJsonCommand(apiRequestBodyAsJson);
    CommandProcessingResult result = accountTransfersWritePlatformService.create(command);

    publishTransferEvent(result, legacyTransferEventParams(params, command), params, httpRequest);
    return result;
  }

  /**
   * The validated params of a legacy transfer only hold the account objects, so the keys the
   * transfer notification reads (account numbers, client ids, description) are added here.
   */
  private Map<String, Object> legacyTransferEventParams(
      Map<String, Object> params, JsonCommand command) {
    Map<String, Object> eventParams = new HashMap<>(params);
    addAccountDetails(eventParams, "from", params.get("fromAccount"));
    addAccountDetails(eventParams, "to", params.get("toAccount"));
    eventParams.put(
        "transferDescription", command.stringValueOfParameterNamed("transferDescription"));
    return eventParams;
  }

  private void addAccountDetails(Map<String, Object> eventParams, String prefix, Object value) {
    if (!(value instanceof SelfAccountTemplateData account) || account.getAccountId() == null) {
      return;
    }
    // No AccountId key: publishTransferEvent falls back to it for the account number, and an
    // internal id must never be shown as one. An unresolved number shows as N/A instead.
    eventParams.put(prefix + "ClientId", account.getClientId());
    String accountNumber = findAccountNumber(account);
    if (StringUtils.isNotBlank(accountNumber)) {
      eventParams.put(prefix + "AccountNumber", accountNumber);
    }
  }

  private String findAccountNumber(SelfAccountTemplateData account) {
    String table =
        PortfolioAccountType.fromInt(account.getAccountType()) == PortfolioAccountType.LOAN
            ? "m_loan"
            : "m_savings_account";
    try {
      List<String> numbers =
          jdbcTemplate.queryForList(
              "SELECT account_no FROM " + table + " WHERE id = ?",
              String.class,
              account.getAccountId());
      return numbers.isEmpty() ? null : numbers.get(0);
    } catch (Exception e) {
      log.debug("Could not resolve account number for account {}", account.getAccountId(), e);
      return null;
    }
  }

  /**
   * Builds the transfer date string for Apache Fineract account-transfer commands.
   *
   * <p><b>Date policy (centralized, multi-tenant):</b> any {@code transferDate} submitted by the
   * REST client is discarded. The value is always the current tenant date formatted as {@code dd
   * MMMM yyyy} (locale {@code en}) so Fineract never rejects it as a future date.
   */
  private String getTransferDateForApacheFineract(AccountTransferConfirmRequest request) {
    if (request != null && StringUtils.isNotBlank(request.getTransferDate())) {
      log.info(
          "CONFIRM: discarding client-submitted transferDate='{}' (format='{}') in favour of tenant"
              + " date",
          request.getTransferDate(),
          request.getDateFormat());
      try {
        TransactionDateRequest dateRequest =
            new TransactionDateRequest(
                request.getTransferDate(),
                StringUtils.defaultIfBlank(request.getDateFormat(), "dd-MM-yyyy"),
                FINERACT_TRANSFER_LOCALE);
        OffsetDateTime processed =
            transactionDateManagementService.processAndValidateTransactionDate(dateRequest);
        log.debug(
            "Client transferDate processed via TransactionDateManagementService → {}", processed);
      } catch (Exception e) {
        log.debug("Client transferDate could not be processed (non-fatal): {}", e.getMessage());
      }
    }

    final String tenantToday =
        transactionDateUtil.getCurrentDateForFineract(
            FINERACT_TRANSFER_DATE_FORMAT, FINERACT_TRANSFER_LOCALE);

    log.info(
        "CONFIRM: transferDate forced to tenant date='{}' (format='{}', locale='{}')",
        tenantToday,
        FINERACT_TRANSFER_DATE_FORMAT,
        FINERACT_TRANSFER_LOCALE);
    return tenantToday;
  }

  /** Tenant-aware "now" as OffsetDateTime for audit / response timestamps. */
  private OffsetDateTime currentTenantOffsetDateTime() {
    LocalDateTime tenantLdt = transactionDateUtil.getCurrentTenantLocalDateTime();
    return tenantLdt.atZone(ZoneId.systemDefault()).toOffsetDateTime();
  }

  // =====================================================================
  //  SAME_BANK / internal
  // =====================================================================
  private Object executeInternalTransfer(
      AccountTransferConfirmRequest request,
      AppSelfServiceUser user,
      SavingsAccount sourceSavingsAccount,
      HttpServletRequest httpRequest,
      AccountTransferQuoteResponse confirmedFee) {

    Client client = sourceSavingsAccount.getClient();
    Long fromClientId = client.getId();
    Long fromOfficeId = client.getOffice().getId();

    Long fromAccountId = sourceSavingsAccount.getId();
    Long toAccountId = resolveAccountId(request.getToAccount(), request.getToAccountType());

    SavingsAccount fromSavingsAccount = sourceSavingsAccount;
    SavingsAccount toSavingsAccount =
        savingsAccountRepositoryWrapper.findOneWithNotFoundDetection(toAccountId);

    Long toClientId = toSavingsAccount.getClient().getId();
    Long toOfficeId = toSavingsAccount.getClient().getOffice().getId();

    if (toClientId == null) {
      throw new IllegalArgumentException(
          "Could not determine destination client for internal transfer.");
    }

    String resolvedCurrencyCode =
        resolveCurrencyCode(fromSavingsAccount, request.getCurrencyCode());

    String transferDateForFineract = this.getTransferDateForApacheFineract(request);
    String localeForFineract = FINERACT_TRANSFER_LOCALE;
    String dateFormatForFineract = FINERACT_TRANSFER_DATE_FORMAT;

    Map<String, Object> commandData = new HashMap<>();
    commandData.put("paymentTypeId", 1);
    commandData.put("fromOfficeId", fromOfficeId);
    commandData.put("fromClientId", fromClientId);
    commandData.put("fromAccountType", 2);
    commandData.put("fromAccountId", fromAccountId);
    commandData.put("toOfficeId", toOfficeId);
    commandData.put("toClientId", toClientId);
    commandData.put("toAccountType", 2);
    commandData.put("toAccountId", toAccountId);
    commandData.put("transferAmount", request.getTransferAmount());
    commandData.put("transferDate", transferDateForFineract);
    commandData.put("transferDescription", buildTransferDescription(request));
    commandData.put("locale", localeForFineract);
    commandData.put("dateFormat", dateFormatForFineract);

    String jsonRequestBody = gson.toJson(commandData);

    if (StringUtils.isBlank(jsonRequestBody)) {
      log.error("Failed to serialize command data to JSON. commandData: {}", commandData);
      throw new IllegalArgumentException(
          "Internal error: Failed to serialize transfer command data.");
    }

    log.info("JSON Request Body for Internal Transfer: {}", jsonRequestBody);

    JsonCommand command = createJsonCommand(jsonRequestBody);

    OffsetDateTime registrationDate = currentTenantOffsetDateTime();

    CommandProcessingResult result = accountTransfersWritePlatformService.create(command);

    log.info("JSON Response Body for Internal Transfer: {}", result.toString());

    OffsetDateTime processingDate = currentTenantOffsetDateTime();

    SavingsAccountTransaction transferTransaction = null;
    OffsetDateTime instant = currentTenantOffsetDateTime();
    String operationId = UUID.randomUUID().toString();
    String description = "Rejected";
    Integer stateCode = 128;

    // resourceId is the transfer details id, so read the date and ref no from its transactions
    SavingsTxnPair savingxTxnPair = resolveSavingsTransactionIds(result.getResourceId());
    Long fromSavingsTxnId = savingxTxnPair != null ? savingxTxnPair.fromId() : null;
    Long toSavingsTxnId = savingxTxnPair != null ? savingxTxnPair.toId() : null;

    if (result.getResourceId() != null) {
      log.info("Transfer created with id: {}. ", result.getResourceId());
      if (fromSavingsTxnId != null) {
        transferTransaction =
            savingsAccountTransactionRepository.findById(fromSavingsTxnId).orElse(null);
        instant =
            selfServiceAccountTransferRepository.findCreatedOnUtcByTransferId(fromSavingsTxnId);
      }
      log.info("Fetching created_on_utc: {} ", instant);
      if (instant != null) {
        processingDate = instant;
      }
      log.info("Fetching created_on_tz: {} ", processingDate);
      if (transferTransaction != null) {
        String refNo = transferTransaction.getRefNo();
        log.info("Fetching RefNo: {} ", operationId);
        if (refNo != null) {
          operationId = refNo;
        }
      }
      description = "Completed";
      stateCode = 32;
    }

    log.info("Build the structured SAME_BANK response");
    BigDecimal transferAmount = request.getTransferAmount();

    String internalRefNumber =
        generateInternalRefNumber(processingDate, fromOfficeId, result.getResourceId());

    SavingsAccountTransactionData transactionData = null;
    if (fromSavingsTxnId != null) {
      transactionData =
          this.savingsAccountReadPlatformService.retrieveSavingsTransaction(
              fromAccountId, fromSavingsTxnId, DepositAccountType.SAVINGS_DEPOSIT);
    }

    Long paymentDetailId = resolvePaymentDetailId(fromSavingsTxnId, transactionData);
    if (paymentDetailId != null) {
      PaymentDetailUpdateRequest updateReq =
          new PaymentDetailUpdateRequest(paymentDetailId, internalRefNumber);
      paymentDetailService.updateRoutingCode(updateReq);
    }

    String fromAccountIdentifier =
        StringUtils.isNotBlank(request.getFromAccount())
            ? request.getFromAccount().replaceAll("\\s+", "")
            : resolveAccountIdentifier(fromSavingsAccount);
    String toAccountIdentifier =
        StringUtils.isNotBlank(request.getToAccount())
            ? request.getToAccount().replaceAll("\\s+", "")
            : resolveAccountIdentifier(toSavingsAccount);

    Map<String, Object> destinationCustomer =
        buildDestinationCustomer(toSavingsAccount, toAccountIdentifier);

    BigDecimal feeAmount = executeFeeTransaction(request, sourceSavingsAccount, confirmedFee);
    BigDecimal totalAmount = transferAmount.add(feeAmount);

    // PIN-parity customData: identifiers + destinationCustomer + legacy fee fields
    SameBankTransferCustomData customData =
        SameBankTransferCustomData.builder()
            .totalAmount(totalAmount.toPlainString())
            .transferDescription(buildTransferDescription(request))
            .feeAmount(feeAmount.toPlainString())
            .debitAmount(transferAmount.toPlainString())
            .exchangeRateAmount("1")
            .fromAccountIdentifier(fromAccountIdentifier)
            .toAccountIdentifier(toAccountIdentifier)
            .destinationCustomer(destinationCustomer)
            .reference(StringUtils.defaultString(request.getReference()))
            .build();

    SameBankTransferResponseData responseData =
        SameBankTransferResponseData.builder()
            .commissionAmount(feeAmount)
            .commissionCurrency(resolvedCurrencyCode)
            .customData(customData)
            .debitCurrencyCode(resolvedCurrencyCode)
            .debitedAmount(transferAmount)
            .exchangeRate(BigDecimal.ONE)
            .operationId(operationId)
            .processingDate(processingDate.toString())
            .registrationDate(registrationDate.toString())
            .rejectDescription("")
            .channelRefNumber(internalRefNumber)
            .internalRefNumber(internalRefNumber)
            .stateDescription(description)
            .stateCode(stateCode)
            .successful(stateCode == 32)
            .build();

    log.info("Persist the audit trail");
    persistSameBankTransferAudit(
        client.getId(),
        fromAccountId,
        toAccountId,
        fromAccountIdentifier,
        toAccountIdentifier,
        transferAmount,
        feeAmount,
        resolvedCurrencyCode,
        operationId,
        internalRefNumber,
        result.getResourceId(),
        fromSavingsTxnId,
        toSavingsTxnId,
        buildTransferDescription(request),
        request.getReference(),
        description,
        stateCode == 32,
        "",
        registrationDate,
        processingDate);

    log.info("Homologating SAME_BANK response structure");
    Map<String, Object> rawInternalMap = gson.fromJson(gson.toJson(responseData), Map.class);
    Map<String, Object> homologatedData =
        homologateResponseData(rawInternalMap, request.getTransferAmount(), resolvedCurrencyCode);

    // Ensure destinationCustomer survives homologation even if DTO JSON omits nested maps
    ensureSameBankCustomData(
        homologatedData, fromAccountIdentifier, toAccountIdentifier, destinationCustomer, request);

    AccountTransferConfirmResponse wrappedResponse =
        AccountTransferConfirmResponse.builder()
            .transferType("SAME_BANK")
            .data(homologatedData)
            .build();
    releaseTransferSuccessCooldown(user);
    publishFastPaymentTransferEvent(result, request, user, client, httpRequest);

    log.info(
        "CONFIRM SAME_BANK: Transfer completed. operationId={}, internalRefNumber={},"
            + " fineractTransferId={}, fromSat={}, toSat={}",
        operationId,
        internalRefNumber,
        result.getResourceId(),
        fromSavingsTxnId,
        toSavingsTxnId);

    return wrappedResponse;
  }

  /**
   * Resolves the real m_payment_detail.id for a savings transaction. The read-platform DTO mapper
   * sometimes aliases the transaction ID into PaymentDetailData.id, so we prefer the entity or a
   * direct JDBC lookup.
   */
  private Long resolvePaymentDetailId(
      Long savingsTransactionId, SavingsAccountTransactionData transactionData) {
    // 1st choice: load the transaction entity and navigate to its PaymentDetail
    if (savingsTransactionId != null) {
      try {
        SavingsAccountTransaction txn =
            savingsAccountTransactionRepository.findById(savingsTransactionId).orElse(null);
        if (txn != null && txn.getPaymentDetail() != null) {
          return txn.getPaymentDetail().getId();
        }
      } catch (Exception e) {
        log.warn("Could not load transaction entity to resolve paymentDetailId", e);
      }
    }

    // 2nd choice: direct SQL (avoids any mapper bug)
    if (savingsTransactionId != null) {
      try {
        String sql = "SELECT payment_detail_id FROM m_savings_account_transaction WHERE id = ?";
        return jdbcTemplate.queryForObject(sql, Long.class, savingsTransactionId);
      } catch (Exception e) {
        log.warn(
            "JDBC fallback failed to resolve payment_detail_id for txn {}",
            savingsTransactionId,
            e);
      }
    }

    // 3rd choice: use the DTO only if the ID is sane (does not equal the transaction ID)
    if (transactionData != null && transactionData.getPaymentDetailData() != null) {
      Long dtoId = transactionData.getPaymentDetailData().getId();
      if (dtoId != null && !dtoId.equals(savingsTransactionId)) {
        return dtoId;
      }
    }

    return null;
  }

  private record SavingsTxnPair(Long fromId, Long toId) {}

  /**
   * Resolves from/to savings transaction ids of a transfer. Fineract returns the transfer details
   * id as resourceId, so the m_account_transfer_transaction row is found by
   * account_transfer_details_id. Multi-tenant safe (tenant DataSource routing).
   */
  private SavingsTxnPair resolveSavingsTransactionIds(Long transferDetailsId) {
    if (transferDetailsId == null) {
      return null;
    }
    try {
      final String sql =
          "SELECT from_savings_transaction_id, to_savings_transaction_id "
              + "FROM m_account_transfer_transaction WHERE account_transfer_details_id = ?";
      Map<String, Object> row = jdbcTemplate.queryForMap(sql, transferDetailsId);
      Long fromId =
          row.get("from_savings_transaction_id") != null
              ? ((Number) row.get("from_savings_transaction_id")).longValue()
              : null;
      Long toId =
          row.get("to_savings_transaction_id") != null
              ? ((Number) row.get("to_savings_transaction_id")).longValue()
              : null;
      if (fromId != null || toId != null) {
        return new SavingsTxnPair(fromId, toId);
      }
    } catch (Exception e) {
      log.debug(
          "Could not resolve savings txn ids for account_transfer_details_id={}: {}",
          transferDetailsId,
          e.getMessage());
    }
    return null;
  }

  private String resolveAccountIdentifier(SavingsAccount account) {
    if (account == null) {
      return "";
    }
    try {
      if (account.getExternalId() != null
          && StringUtils.isNotBlank(account.getExternalId().getValue())) {
        return account.getExternalId().getValue();
      }
    } catch (Exception ignored) {
      // fall through
    }
    return StringUtils.defaultString(account.getAccountNumber());
  }

  private Map<String, Object> buildDestinationCustomer(
      SavingsAccount toSavingsAccount, String toAccountIdentifier) {
    Map<String, Object> destinationCustomer = new HashMap<>();
    Client toClient = toSavingsAccount != null ? toSavingsAccount.getClient() : null;

    String name = "";
    String email = "";
    if (toClient != null) {
      name = StringUtils.defaultString(toClient.getDisplayName());
      if (StringUtils.isBlank(name)) {
        name = StringUtils.defaultString(toClient.getFullname());
      }
      email = StringUtils.defaultString(toClient.getEmailAddress());
    }

    String documentKey = "";
    String idType = "0";
    String idTypeDescription = "Persona Física Nacional (Cédula)";
    if (toClient != null && toClient.getId() != null) {
      try {
        final String sql =
            "SELECT COALESCE(ci.document_key, '') AS document_key, COALESCE(CAST(cv.order_position"
                + " AS VARCHAR), '0') AS id_type, COALESCE(cv.code_value, 'Persona Física Nacional"
                + " (Cédula)') AS id_type_description FROM m_client_identifier ci LEFT JOIN"
                + " m_code_value cv ON ci.document_type_id = cv.id WHERE ci.client_id = ? ORDER BY"
                + " ci.id ASC LIMIT 1";
        Map<String, Object> row = jdbcTemplate.queryForMap(sql, toClient.getId());
        documentKey = String.valueOf(row.getOrDefault("document_key", ""));
        idType = String.valueOf(row.getOrDefault("id_type", "0"));
        idTypeDescription =
            String.valueOf(
                row.getOrDefault("id_type_description", "Persona Física Nacional (Cédula)"));
      } catch (Exception e) {
        log.debug(
            "Could not load destination client identifier for clientId={}: {}",
            toClient.getId(),
            e.getMessage());
      }
    }

    destinationCustomer.put("name", name);
    destinationCustomer.put("id", documentKey);
    destinationCustomer.put("idType", StringUtils.isNotBlank(idType) ? idType : "0");
    destinationCustomer.put("idTypeDescription", idTypeDescription);
    destinationCustomer.put("email", email);
    destinationCustomer.put(
        "iban", StringUtils.isNotBlank(toAccountIdentifier) ? toAccountIdentifier : "");
    return destinationCustomer;
  }

  @SuppressWarnings("unchecked")
  private void ensureSameBankCustomData(
      Map<String, Object> homologatedData,
      String fromAccountIdentifier,
      String toAccountIdentifier,
      Map<String, Object> destinationCustomer,
      AccountTransferConfirmRequest request) {

    Map<String, Object> customData;
    Object existing = homologatedData.get("customData");
    if (existing instanceof Map) {
      customData = new HashMap<>((Map<String, Object>) existing);
    } else {
      customData = new HashMap<>();
    }

    customData.putIfAbsent("fromAccountIdentifier", fromAccountIdentifier);
    customData.putIfAbsent("toAccountIdentifier", toAccountIdentifier);
    customData.putIfAbsent("destinationCustomer", destinationCustomer);
    if (!customData.containsKey("transferDescription")
        || customData.get("transferDescription") == null
        || customData.get("transferDescription").toString().isBlank()) {
      customData.put("transferDescription", buildTransferDescription(request));
    }
    if (!customData.containsKey("reference")) {
      customData.put("reference", StringUtils.defaultString(request.getReference()));
    }

    homologatedData.put("customData", customData);
    homologatedData.putIfAbsent("exchangeRate", BigDecimal.ONE);
    homologatedData.putIfAbsent("rejectCode", 0);
    homologatedData.putIfAbsent("sinpeRefNumber", "");
  }

  private String resolveCurrencyCode(SavingsAccount savingsAccount, String fallbackCurrencyCode) {
    try {
      if (savingsAccount != null
          && savingsAccount.getCurrency() != null
          && StringUtils.isNotBlank(savingsAccount.getCurrency().getCode())) {
        return savingsAccount.getCurrency().getCode();
      }
    } catch (Exception e) {
      log.warn("Could not resolve currency from SavingsAccount, falling back to request value", e);
    }
    return StringUtils.isNotBlank(fallbackCurrencyCode) ? fallbackCurrencyCode : "CRC";
  }

  private String generateInternalRefNumber(
      OffsetDateTime dateTime, Long officeId, Long resourceId) {
    String datePart = dateTime.format(REF_DATE_FMT);
    String officePart = String.format("%05d", officeId != null ? officeId : 0L);
    String resourcePart = String.format("%012d", resourceId != null ? resourceId : 0L);
    return datePart + officePart + resourcePart;
  }

  private void persistFailedFeeAudit(Long clientId, AccountTransferConfirmRequest request) {
    try {
      SelfServiceTransferAudit audit =
          SelfServiceTransferAudit.forProcessedTransfer(
              clientId,
              request.getTransferType(),
              request.getCurrencyCode(),
              request.getTransferAmount(),
              request.getFeeAmount() != null ? request.getFeeAmount() : BigDecimal.ZERO,
              currentTenantOffsetDateTime(),
              true);
      newTransaction().executeWithoutResult(status -> transferAuditRepository.saveAndFlush(audit));
    } catch (Exception e) {
      log.error("Failed to persist transfer audit", e);
    }
  }

  private void persistSameBankTransferAudit(
      Long clientId,
      Long fromAccountId,
      Long toAccountId,
      String fromAccountIdentifier,
      String toAccountIdentifier,
      BigDecimal transferAmount,
      BigDecimal feeAmount,
      String currencyCode,
      String operationId,
      String internalRefNumber,
      Long fineractTransferId,
      Long fromSavingsTransactionId,
      Long toSavingsTransactionId,
      String transferDescription,
      String reference,
      String stateDescription,
      boolean successful,
      String rejectDescription,
      OffsetDateTime registrationDate,
      OffsetDateTime processingDate) {
    try {
      SelfServiceSameBankTransferAudit audit =
          SelfServiceSameBankTransferAudit.instance(
              clientId,
              fromAccountId,
              toAccountId,
              fromAccountIdentifier,
              toAccountIdentifier,
              transferAmount,
              feeAmount,
              currencyCode,
              operationId,
              internalRefNumber,
              fineractTransferId,
              transferDescription,
              reference,
              stateDescription,
              successful,
              rejectDescription,
              registrationDate,
              processingDate,
              fromSavingsTransactionId,
              toSavingsTransactionId);

      // Requires entity fields + Liquibase 069 (from_savings_transaction_id /
      // to_savings_transaction_id)
      audit.setFromSavingsTransactionId(fromSavingsTransactionId);
      audit.setToSavingsTransactionId(toSavingsTransactionId);

      sameBankTransferAuditRepository.saveAndFlush(audit);
      log.info(
          "SAME_BANK audit persisted: operationId={}, internalRefNumber={}, fromSat={}, toSat={}",
          operationId,
          internalRefNumber,
          fromSavingsTransactionId,
          toSavingsTransactionId);
    } catch (Exception e) {
      log.error(
          "Failed to persist SAME_BANK transfer audit (non-fatal): operationId={}", operationId, e);
    }
  }

  // =====================================================================
  //  PIN / SINPE — unchanged logic; fee path uses centralized transfer date
  // =====================================================================
  private Object executePinTransfer(
      AccountTransferConfirmRequest request,
      AppSelfServiceUser user,
      SavingsAccount sourceSavingsAccount,
      HttpServletRequest httpRequest,
      AccountTransferQuoteResponse confirmedFee) {
    log.info(
        "CONFIRM PIN: Starting PIN flow with strict destination and origin metadata validation.");

    try {
      Client client = sourceSavingsAccount.getClient();

      boolean yaEsBeneficiario =
          this.isAlreadyRegisteredAsBeneficiary(user.getId(), request.getToAccount());
      if (yaEsBeneficiario) {
        log.warn(
            "CONFIRM PIN: The destination account {} is already registered in beneficiaries.",
            request.getToAccount());
      }

      String destinationName = null;
      String destinationId = null;
      String destinationIdType = null;
      String dynamicCurrencyCode = null;

      try {
        log.info("CONFIRM PIN: Invoking getAccountInfo to resolve destination IBAN metadata.");
        String infoJsonResponse =
            this.pinExternalTransferService.getAccountInfo(request.getToAccount());

        if (infoJsonResponse != null) {
          Map<String, Object> infoMap = this.gson.fromJson(infoJsonResponse, Map.class);

          if (infoMap != null
              && !isGatewayDisabledOrErrorStatus(infoMap)
              && !hasGatewayError(infoMap.get("error"))) {
            if (infoMap.get("holder") != null) destinationName = infoMap.get("holder").toString();
            if (infoMap.get("holderId") != null) destinationId = infoMap.get("holderId").toString();
            if (infoMap.get("currencyCode") != null)
              dynamicCurrencyCode = infoMap.get("currencyCode").toString();

            if (infoMap.get("holderIdType") != null) {
              Double idTypeDouble = Double.parseDouble(infoMap.get("holderIdType").toString());
              destinationIdType = String.valueOf(idTypeDouble.intValue());
            }
          }
        }
      } catch (Exception e) {
        log.error("CONFIRM PIN: Error querying account info on the external gateway: ", e);
        throw new IllegalArgumentException(
            "Destination account data could not be verified. Please try again later.");
      }

      if (StringUtils.isBlank(destinationName) || StringUtils.isBlank(dynamicCurrencyCode)) {
        log.error(
            "CONFIRM PIN: Aborting transfer. Incomplete destination data. Currency: {}",
            dynamicCurrencyCode);
        throw new IllegalArgumentException(
            "The destination account did not return valid holder or currency information. Transfer"
                + " canceled.");
      }

      String originName = null;
      if (client != null) {
        if (StringUtils.isNotBlank(client.getDisplayName())) {
          originName = client.getDisplayName();
        } else if (StringUtils.isNotBlank(client.getFullname())) {
          originName = client.getFullname();
        } else {
          StringBuilder sb = new StringBuilder();
          if (StringUtils.isNotBlank(client.getFirstname()))
            sb.append(client.getFirstname().trim());
          if (StringUtils.isNotBlank(client.getMiddlename()))
            sb.append(" ").append(client.getMiddlename().trim());
          if (StringUtils.isNotBlank(client.getLastname()))
            sb.append(" ").append(client.getLastname().trim());
          originName = sb.toString().trim();
        }
      }

      if (StringUtils.isBlank(originName)) {
        log.error(
            "CONFIRM PIN: Aborting transfer. Could not determine the origin client name in"
                + " Fineract.");
        throw new IllegalArgumentException(
            "Origin client identity could not be verified. Transfer canceled to avoid external"
                + " rejections.");
      }

      org.apache.fineract.selfservice.account.data.PinTransferRequest pinRequest =
          new org.apache.fineract.selfservice.account.data.PinTransferRequest();
      pinRequest.setAmount(request.getTransferAmount());
      pinRequest.setCurrency(dynamicCurrencyCode);
      pinRequest.setDescription(buildTransferDescription(request));
      pinRequest.setOriginCustomerName(originName);
      pinRequest.setOriginIban(request.getFromAccount().replaceAll("\\s+", ""));
      pinRequest.setOriginCustomerId(
          client.getExternalId() != null
              ? client.getExternalId().getValue()
              : client.getAccountNumber());
      pinRequest.setOriginIdType("0");
      pinRequest.setOriginEmail(user.getEmail() != null ? user.getEmail() : "");
      pinRequest.setDestinationIban(request.getToAccount().replaceAll("\\s+", ""));
      pinRequest.setDestinationCustomerName(destinationName);
      pinRequest.setDestinationCustomerId(destinationId != null ? destinationId : "0");
      pinRequest.setDestinationIdType(destinationIdType != null ? destinationIdType : "0");
      pinRequest.setDestinationEmail("");

      Map<String, String> sinpeProps = getSinpeProperties();
      String branchName = sinpeProps.getOrDefault("branchName", "Default");

      pinRequest.setBranchName(branchName);
      pinRequest.setReference(
          StringUtils.isNotBlank(request.getReference()) ? request.getReference() : "Ref-PIN");
      pinRequest.setDebitIban(true);

      log.info(
          "CONFIRM PIN: Data successfully validated. Dispatching funds to the external gateway...");
      String pinServiceResponse = this.pinExternalTransferService.executePinTransfer(pinRequest);

      Map<String, Object> externalData = readAcceptedGatewayResponse("PIN", pinServiceResponse);
      if (isGatewayRejected(externalData)) {
        throw new IllegalArgumentException("The external PIN gateway rejected the transaction.");
      }

      Map<String, Object> homologatedData =
          normalizeGatewayResponse(externalData, request.getTransferAmount(), dynamicCurrencyCode);
      if (Integer.valueOf(128).equals(homologatedData.get("stateCode"))) {
        throw new IllegalArgumentException("The external PIN gateway rejected the transaction.");
      }

      log.info("CONFIRM PIN: Successfully processed and debited by the external service.");

      BigDecimal collectedFee = executeFeeTransaction(request, sourceSavingsAccount, confirmedFee);
      homologatedData.put("commissionAmount", collectedFee);

      Map<String, Object> response = new HashMap<>();
      response.put("transferType", "PIN");
      response.put("data", homologatedData);
      releaseTransferSuccessCooldown(user);
      publishPinTransferEvent(request, user, client, httpRequest, externalData);

      return response;

    } catch (IllegalArgumentException e) {
      throw e;
    } catch (Exception e) {
      log.error("CONFIRM PIN: Unexpected critical error executing PIN transfer: ", e);
      throw new RuntimeException("Error processing external PIN transfer.", e);
    }
  }

  private Object executeSinpeTransfer(
      AccountTransferConfirmRequest request,
      AppSelfServiceUser user,
      SavingsAccount sourceSavingsAccount,
      HttpServletRequest httpRequest,
      AccountTransferQuoteResponse confirmedFee) {
    Client client = sourceSavingsAccount.getClient();

    SinpeTransferRequest sinpeRequest =
        SinpeTransferRequest.builder()
            .originCustomerId(
                client.getExternalId() != null
                    ? client.getExternalId().getValue()
                    : client.getAccountNumber())
            .originCustomerName(client.getDisplayName())
            .originIban(request.getFromAccount())
            .destinationPhone(request.getToAccount())
            .amount(request.getTransferAmount())
            .currencyCode("CRC")
            .description(buildTransferDescription(request))
            .debitIBAN(true)
            .customData(List.of(new SinpeTransferRequest.CustomData("Source", "SelfServiceApp")))
            .build();

    log.info("CONFIRM SINPE_MOVIL: Dispatching funds to the external SINPE gateway...");

    Object sinpeResponse = sinpeExternalApiClient.transferToPhone(sinpeRequest);
    String sinpeServiceResponse =
        sinpeResponse instanceof String ? (String) sinpeResponse : gson.toJson(sinpeResponse);

    Map<String, Object> externalData =
        readAcceptedGatewayResponse("SINPE_MOVIL", sinpeServiceResponse);
    if (isGatewayRejected(externalData)) {
      log.error(
          "CONFIRM SINPE_MOVIL: External gateway rejected the transaction. Response: {}",
          sinpeServiceResponse);
      throw new IllegalArgumentException("The external SINPE gateway rejected the transaction.");
    }

    Map<String, Object> homologatedData =
        normalizeGatewayResponse(externalData, request.getTransferAmount(), "CRC");
    if (Integer.valueOf(128).equals(homologatedData.get("stateCode"))) {
      log.error(
          "CONFIRM SINPE_MOVIL: External gateway rejected the transaction. Response: {}",
          sinpeServiceResponse);
      throw new IllegalArgumentException("The external SINPE gateway rejected the transaction.");
    }

    log.info(
        "CONFIRM SINPE_MOVIL: Gateway accepted operationId={}, sinpeRefNumber={}",
        homologatedData.get("operationId"),
        homologatedData.get("sinpeRefNumber"));
    BigDecimal collectedFee = executeFeeTransaction(request, sourceSavingsAccount, confirmedFee);
    homologatedData.put("commissionAmount", collectedFee);

    Map<String, Object> response = new HashMap<>();
    response.put("transferType", "SINPE_MOVIL");
    response.put("data", homologatedData);
    releaseTransferSuccessCooldown(user);
    publishSinpeTransferEvent(request, user, client, httpRequest, externalData);

    return response;
  }

  // =====================================================================
  //  NOTIFICATION PUBLISHERS
  // =====================================================================
  private void publishFastPaymentTransferEvent(
      CommandProcessingResult result,
      AccountTransferConfirmRequest request,
      AppSelfServiceUser user,
      Client sourceClient,
      HttpServletRequest httpRequest) {
    try {
      releaseTransferSuccessCooldown(user);

      String mobileNumber = extractMobile(user, sourceClient);
      boolean emailMode = notificationDeliveryModeUtil.determineMode(user.getEmail(), mobileNumber);
      String ipAddress = extractClientIp(httpRequest);

      String transferId =
          result != null && result.getResourceId() != null
              ? result.getResourceId().toString()
              : "N/A";

      String resolvedCurrencyCode =
          StringUtils.isNotBlank(request.getCurrencyCode()) ? request.getCurrencyCode() : "CRC";

      String externalTransactionId = transferId;
      if (result != null && result.getResourceId() != null) {
        try {
          final String routingSql =
              "SELECT pd.routing_code FROM m_account_transfer_transaction att JOIN"
                  + " m_savings_account_transaction sat ON att.from_savings_transaction_id = sat.id"
                  + " JOIN m_payment_detail pd ON sat.payment_detail_id = pd.id"
                  + " WHERE att.account_transfer_details_id = ?"
                  + " LIMIT 1";
          List<String> codes =
              jdbcTemplate.queryForList(routingSql, String.class, result.getResourceId());
          if (!codes.isEmpty() && StringUtils.isNotBlank(codes.get(0))) {
            externalTransactionId = codes.get(0);
          }
        } catch (Exception e) {
          log.debug("Could not resolve routing_code via JDBC, falling back to transferId", e);
        }
      }

      // Obtención segura de toClientName mediante consulta SQL directa para no alterar entidades
      // JPA ni estados
      String toClientName = "N/A";
      try {
        if (StringUtils.isNotBlank(request.getToAccount())) {
          final String sql =
              "SELECT COALESCE(c.display_name, c.fullname, 'N/A') "
                  + "FROM m_savings_account sa "
                  + "JOIN m_client c ON sa.client_id = c.id "
                  + "WHERE sa.account_no = ? OR sa.external_id = ? LIMIT 1";
          String accountClean = request.getToAccount().replaceAll("\\s+", "");
          List<String> names =
              jdbcTemplate.queryForList(sql, String.class, accountClean, accountClean);
          if (!names.isEmpty() && StringUtils.isNotBlank(names.get(0))) {
            toClientName = names.get(0);
          }
        }
      } catch (Exception e) {
        log.debug("Could not resolve local destination client name via JDBC", e);
      }

      Map<String, Object> contextData = new HashMap<>();
      contextData.put(
          "transactionAmount",
          request.getTransferAmount() != null ? request.getTransferAmount().toString() : "N/A");
      contextData.put("transferDescription", buildTransferDescription(request));
      contextData.put(
          "fromAccountNumber",
          StringUtils.isNotBlank(request.getFromAccount()) ? request.getFromAccount() : "N/A");
      contextData.put(
          "toAccountNumber",
          StringUtils.isNotBlank(request.getToAccount())
              ? request.getToAccount()
              : (StringUtils.isNotBlank(request.getToPhoneNumber())
                  ? request.getToPhoneNumber()
                  : "N/A"));
      contextData.put("transferId", transferId);
      contextData.put(
          "transactionDate",
          transactionDateUtil.getCurrentDateForFineract(
              FINERACT_TRANSFER_DATE_FORMAT, FINERACT_TRANSFER_LOCALE));
      contextData.put("ipAddress", StringUtils.isNotBlank(ipAddress) ? ipAddress : "Unknown");

      contextData.put("fromClientName", displayNameOrUnknown(sourceClient));

      contextData.put("toClientName", toClientName);
      contextData.put(
          "fromOfficeName",
          sourceClient != null
                  && sourceClient.getOffice() != null
                  && StringUtils.isNotBlank(sourceClient.getOffice().getName())
              ? sourceClient.getOffice().getName()
              : "N/A");
      contextData.put("toOfficeName", "N/A");

      // Campos adicionados
      contextData.put("currencyCode", resolvedCurrencyCode);
      contextData.put("currency", resolvedCurrencyCode);
      contextData.put("externalTransactionId", externalTransactionId);

      log.info(
          "publishFastPaymentTransferEvent contextData -> currencyCode: {}, toClientName: {},"
              + " externalTransactionId: {}",
          resolvedCurrencyCode,
          toClientName,
          externalTransactionId);

      applicationEventPublisher.publishEvent(
          SelfServiceNotificationEvent.withTenantContext(
              this,
              SelfServiceNotificationEvent.Type.TRANSFER_SUCCESS,
              user.getId(),
              user.getFirstname(),
              user.getLastname(),
              user.getUsername(),
              user.getEmail(),
              mobileNumber,
              emailMode,
              ipAddress,
              LocaleContextHolder.getLocale(),
              contextData));
    } catch (Exception e) {
      log.warn("Failed to publish transfer notification event", e);
    }
  }

  private void publishSinpeTransferEvent(
      AccountTransferConfirmRequest request,
      AppSelfServiceUser user,
      Client sourceClient,
      HttpServletRequest httpRequest,
      Map<String, Object> externalData) {
    try {
      releaseTransferSuccessCooldown(user);

      String mobileNumber = extractMobile(user, sourceClient);
      boolean emailMode = notificationDeliveryModeUtil.determineMode(user.getEmail(), mobileNumber);
      String ipAddress = extractClientIp(httpRequest);

      Map<String, Object> contextData = new HashMap<>();
      contextData.put(
          "transactionAmount",
          request.getTransferAmount() != null ? request.getTransferAmount().toString() : "N/A");
      contextData.put("transferDescription", buildTransferDescription(request));
      contextData.put(
          "fromAccountNumber",
          StringUtils.isNotBlank(request.getFromAccount()) ? request.getFromAccount() : "N/A");
      contextData.put(
          "toAccountNumber",
          StringUtils.isNotBlank(request.getToAccount()) ? request.getToAccount() : "N/A");

      String transferId = "N/A";
      if (externalData != null) {
        if (externalData.get("channelRefNumber") != null) {
          transferId = externalData.get("channelRefNumber").toString();
        } else if (externalData.get("sinpeRefNumber") != null) {
          transferId = externalData.get("sinpeRefNumber").toString();
        } else if (externalData.get("operationId") != null) {
          transferId = externalData.get("operationId").toString();
        }
      }
      contextData.put("transferId", transferId);
      contextData.put(
          "transactionDate",
          transactionDateUtil.getCurrentDateForFineract(
              FINERACT_TRANSFER_DATE_FORMAT, FINERACT_TRANSFER_LOCALE));
      contextData.put("ipAddress", StringUtils.isNotBlank(ipAddress) ? ipAddress : "Unknown");

      contextData.put("fromClientName", displayNameOrUnknown(sourceClient));

      // Resolución dinámica de toClientName desde el API SINPE
      String toClientName = "N/A";
      try {
        if (StringUtils.isNotBlank(request.getToAccount())) {
          Object phoneInfo = sinpeExternalApiClient.getPhoneInfo(request.getToAccount());
          String jsonInfo =
              phoneInfo instanceof String ? (String) phoneInfo : gson.toJson(phoneInfo);
          if (StringUtils.isNotBlank(jsonInfo)) {
            Map<String, Object> infoMap = gson.fromJson(jsonInfo, Map.class);
            if (infoMap != null && infoMap.get("holder") != null) {
              toClientName = infoMap.get("holder").toString();
            }
          }
        }
      } catch (Exception e) {
        log.debug("Could not resolve SINPE destination holder name for notification", e);
      }

      contextData.put("toClientName", toClientName);
      contextData.put("fromOfficeName", "N/A");
      contextData.put("toOfficeName", "N/A");

      // Campos adicionados
      String currencyCode =
          StringUtils.isNotBlank(request.getCurrencyCode()) ? request.getCurrencyCode() : "N/A";
      contextData.put("currencyCode", currencyCode);
      contextData.put("currency", currencyCode);
      contextData.put("externalTransactionId", transferId);

      log.info(
          "publishSinpeTransferEvent contextData -> currencyCode: {}, toClientName: {},"
              + " externalTransactionId: {}",
          currencyCode,
          toClientName,
          transferId);

      applicationEventPublisher.publishEvent(
          SelfServiceNotificationEvent.withTenantContext(
              this,
              SelfServiceNotificationEvent.Type.TRANSFER_SUCCESS,
              user.getId(),
              user.getFirstname(),
              user.getLastname(),
              user.getUsername(),
              user.getEmail(),
              mobileNumber,
              emailMode,
              ipAddress,
              LocaleContextHolder.getLocale(),
              contextData));

      log.info(
          "CONFIRM SINPE_MOVIL: Notification event published successfully for user {}",
          user.getId());
    } catch (Exception e) {
      log.warn("Failed to publish SINPE_MOVIL transfer notification event", e);
    }
  }

  private void publishPinTransferEvent(
      AccountTransferConfirmRequest request,
      AppSelfServiceUser user,
      Client sourceClient,
      HttpServletRequest httpRequest,
      Map<String, Object> externalData) {
    try {
      releaseTransferSuccessCooldown(user);

      String mobileNumber = extractMobile(user, sourceClient);
      boolean emailMode = notificationDeliveryModeUtil.determineMode(user.getEmail(), mobileNumber);
      String ipAddress = extractClientIp(httpRequest);

      Map<String, Object> contextData = new HashMap<>();
      contextData.put(
          "transactionAmount",
          request.getTransferAmount() != null ? request.getTransferAmount().toString() : "N/A");
      contextData.put("transferDescription", buildTransferDescription(request));
      contextData.put(
          "fromAccountNumber",
          StringUtils.isNotBlank(request.getFromAccount()) ? request.getFromAccount() : "N/A");
      contextData.put(
          "toAccountNumber",
          StringUtils.isNotBlank(request.getToAccount()) ? request.getToAccount() : "N/A");

      String transferId = "N/A";
      if (externalData != null) {
        if (externalData.get("channelRefNumber") != null) {
          transferId = externalData.get("channelRefNumber").toString();
        } else if (externalData.get("sinpeRefNumber") != null) {
          transferId = externalData.get("sinpeRefNumber").toString();
        } else if (externalData.get("operationId") != null) {
          transferId = externalData.get("operationId").toString();
        }
      }
      contextData.put("transferId", transferId);
      contextData.put(
          "transactionDate",
          transactionDateUtil.getCurrentDateForFineract(
              FINERACT_TRANSFER_DATE_FORMAT, FINERACT_TRANSFER_LOCALE));
      contextData.put("ipAddress", StringUtils.isNotBlank(ipAddress) ? ipAddress : "Unknown");

      contextData.put("fromClientName", displayNameOrUnknown(sourceClient));

      // Resolución dinámica de toClientName desde el API PIN/IBAN
      String toClientName = "N/A";
      try {
        if (StringUtils.isNotBlank(request.getToAccount())) {
          String infoJsonResponse =
              pinExternalTransferService.getAccountInfo(
                  request.getToAccount().replaceAll("\\s+", ""));
          if (StringUtils.isNotBlank(infoJsonResponse)) {
            Map<String, Object> infoMap = gson.fromJson(infoJsonResponse, Map.class);
            if (infoMap != null && infoMap.get("holder") != null) {
              toClientName = infoMap.get("holder").toString();
            }
          }
        }
      } catch (Exception e) {
        log.debug("Could not resolve PIN destination holder name for notification", e);
      }

      contextData.put("toClientName", toClientName);

      contextData.put("fromOfficeName", "N/A");
      contextData.put("toOfficeName", "N/A");

      // Campos adicionados
      String currencyCode =
          StringUtils.isNotBlank(request.getCurrencyCode()) ? request.getCurrencyCode() : "N/A";
      contextData.put("currencyCode", currencyCode);
      contextData.put("currency", currencyCode);
      contextData.put("externalTransactionId", transferId);

      log.info(
          "publishSinpeTransferEvent contextData -> currencyCode: {}, toClientName: {},"
              + " externalTransactionId: {}",
          currencyCode,
          toClientName,
          transferId);

      applicationEventPublisher.publishEvent(
          SelfServiceNotificationEvent.withTenantContext(
              this,
              SelfServiceNotificationEvent.Type.TRANSFER_SUCCESS,
              user.getId(),
              user.getFirstname(),
              user.getLastname(),
              user.getUsername(),
              user.getEmail(),
              mobileNumber,
              emailMode,
              ipAddress,
              LocaleContextHolder.getLocale(),
              contextData));

      log.info("CONFIRM PIN: Notification event published successfully for user {}", user.getId());
    } catch (Exception e) {
      log.warn("Failed to publish PIN transfer notification event", e);
    }
  }

  private String displayNameOrUnknown(Client client) {
    if (client == null || StringUtils.isBlank(client.getDisplayName())) {
      return "N/A";
    }
    return client.getDisplayName();
  }

  private void publishTransferEvent(
      CommandProcessingResult result,
      Map<String, Object> params,
      Map<String, Object> originalParams,
      HttpServletRequest httpRequest) {
    try {
      AppSelfServiceUser user = context.authenticatedSelfServiceUser();
      String mobileNumber = extractMobile(user);
      boolean emailMode = notificationDeliveryModeUtil.determineMode(user.getEmail(), mobileNumber);
      String ipAddress = extractClientIp(httpRequest);

      Map<String, Object> contextData = new HashMap<>();
      contextData.put(
          "transactionAmount",
          getFieldValue(params, originalParams, "transactionAmount", "transferAmount", "amount"));
      contextData.put(
          "transferDescription",
          getFieldValue(params, originalParams, "transferDescription", "description"));
      contextData.put(
          "transactionDate",
          transactionDateUtil.getCurrentDateForFineract(
              FINERACT_TRANSFER_DATE_FORMAT, FINERACT_TRANSFER_LOCALE));
      contextData.put(
          "fromAccountNumber",
          getFieldValue(params, originalParams, "fromAccountNumber", "fromAccountId"));
      contextData.put(
          "toAccountNumber",
          getFieldValue(params, originalParams, "toAccountNumber", "toAccountId"));
      contextData.put(
          "transferId", result.getResourceId() != null ? result.getResourceId().toString() : "N/A");
      contextData.put("ipAddress", StringUtils.isNotBlank(ipAddress) ? ipAddress : "Unknown");

      resolveClientAndOfficeNames(contextData, params, originalParams);

      log.debug("Publishing transfer notification with contextData: {}", contextData);

      applicationEventPublisher.publishEvent(
          SelfServiceNotificationEvent.withTenantContext(
              this,
              SelfServiceNotificationEvent.Type.TRANSFER_SUCCESS,
              user.getId(),
              user.getFirstname(),
              user.getLastname(),
              user.getUsername(),
              user.getEmail(),
              mobileNumber,
              emailMode,
              ipAddress,
              LocaleContextHolder.getLocale(),
              contextData));
    } catch (Exception e) {
      log.error("Failed to publish transfer notification event", e);
    }
  }

  // =====================================================================
  //  PRIVATE HELPERS
  // =====================================================================
  private JsonCommand createJsonCommand(String json) {
    if (StringUtils.isBlank(json)) {
      throw new IllegalArgumentException("JSON request body cannot be blank");
    }
    JsonElement parsed = fromApiJsonHelper.parse(json);
    return JsonCommand.from(
        json,
        parsed,
        fromApiJsonHelper,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  private String generateAndSendOtp(
      AccountTransferConfirmRequest request,
      AppSelfServiceUser user,
      Client sourceClient,
      HttpServletRequest httpRequest) {
    String otp = String.format("%06d", new SecureRandom().nextInt(999999));
    LocalDateTime expiry = transactionDateUtil.getCurrentTenantLocalDateTime().plusMinutes(10);

    SelfServiceRegistration registration =
        SelfServiceRegistration.instance(
            sourceClient,
            sourceClient.getAccountNumber(),
            sourceClient.getFirstname(),
            sourceClient.getMiddlename(),
            sourceClient.getLastname(),
            sourceClient.getMobileNo() != null ? sourceClient.getMobileNo() : "N/A",
            user.getEmail(),
            otp,
            otp,
            user.getUsername(),
            "TRANSFER_OTP",
            SelfServiceRequestType.ACCOUNT_TRANSFER,
            expiry);

    registrationRepository.saveAndFlush(registration);
    registration.markDispatched();
    registrationRepository.saveAndFlush(registration);

    log.info(
        "OTP GENERATED: registrationId={}, clientId={}, expiresAt={}",
        registration.getId(),
        sourceClient.getId(),
        expiry);

    Map<String, Object> contextData = new HashMap<>();
    contextData.put("authCode", otp);
    contextData.put("expirationMinutes", 10);
    contextData.put(
        "transferAmount",
        request.getTransferAmount() != null ? request.getTransferAmount().toString() : "N/A");
    contextData.put("resend", true);

    applicationEventPublisher.publishEvent(
        SelfServiceNotificationEvent.withTenantContext(
            this,
            SelfServiceNotificationEvent.Type.TRANSFER_OTP,
            user.getId(),
            user.getFirstname(),
            user.getLastname(),
            user.getUsername(),
            user.getEmail(),
            extractMobile(user, sourceClient),
            notificationDeliveryModeUtil.determineMode(
                user.getEmail(), extractMobile(user, sourceClient)),
            extractClientIp(httpRequest),
            LocaleContextHolder.getLocale(),
            contextData));

    log.info(
        "OTP EVENT PUBLISHED: type=TRANSFER_OTP, userId={}, registrationId={}",
        user.getId(),
        registration.getId());

    Map<String, Object> response = new HashMap<>();
    response.put("status", "AWAITING_OTP");
    response.put("message", "OTP sent successfully. Please check your SMS or Email.");
    response.put("expiresAt", expiry.toString());
    response.put("otpId", registration.getId());
    return gson.toJson(response);
  }

  /** Checks and consumes the legacy transfer OTP, which must have been issued to {@code user}. */
  private void validateOtp(
      AccountTransferConfirmRequest request, Client sourceClient, AppSelfServiceUser user) {
    SelfServiceRegistration registration =
        registrationRepository
            .findUserOtps(
                sourceClient.getId(),
                user.getUsername(),
                SelfServiceRequestType.ACCOUNT_TRANSFER,
                request.getOtp())
            .stream()
            .findFirst()
            .orElse(null);

    if (registration == null
        || registration.isConsumed()
        || registration.isExpired(transactionDateUtil.getCurrentTenantLocalDateTime())) {
      final List<ApiParameterError> dataValidationErrors = new ArrayList<>();
      final DataValidatorBuilder baseDataValidator =
          new DataValidatorBuilder(dataValidationErrors).resource("otp");
      baseDataValidator
          .reset()
          .parameter("otp")
          .value(request.getOtp())
          .failWithCode("invalid.or.expired", "Invalid or expired OTP.");
      throw new PlatformApiDataValidationException(dataValidationErrors);
    }

    registration.markConsumed();
    registrationRepository.saveAndFlush(registration);
  }

  private void resolveClientAndOfficeNames(
      Map<String, Object> contextData,
      Map<String, Object> params,
      Map<String, Object> originalParams) {
    contextData.putIfAbsent("fromClientName", "N/A");
    contextData.putIfAbsent("fromOfficeName", "N/A");
    contextData.putIfAbsent("toClientName", "N/A");
    contextData.putIfAbsent("toOfficeName", "N/A");

    try {
      Long fromClientId = getLongValue(params, originalParams, "fromClientId");
      if (fromClientId != null) {
        try {
          ClientData fromClient = clientReadPlatformService.retrieveOne(fromClientId);
          if (fromClient != null) {
            if (StringUtils.isNotBlank(fromClient.getDisplayName())) {
              contextData.put("fromClientName", fromClient.getDisplayName());
            }
            if (fromClient.getOfficeId() != null) {
              try {
                String fromOfficeName =
                    officeReadPlatformService.retrieveOffice(fromClient.getOfficeId()).getName();
                if (StringUtils.isNotBlank(fromOfficeName)) {
                  contextData.put("fromOfficeName", fromOfficeName);
                }
              } catch (Exception e) {
                log.debug(
                    "Could not fetch fromOfficeName for officeId: {}", fromClient.getOfficeId());
              }
            }
          }
        } catch (Exception e) {
          log.warn("Failed to resolve FROM client details for clientId: {}", fromClientId, e);
        }
      }
    } catch (Exception e) {
      log.warn("Failed to resolve FROM client/office names: {}", e.getMessage());
    }

    try {
      Long toClientId = getLongValue(params, originalParams, "toClientId");
      if (toClientId != null) {
        try {
          ClientData toClient = clientReadPlatformService.retrieveOne(toClientId);
          if (toClient != null) {
            if (StringUtils.isNotBlank(toClient.getDisplayName())) {
              contextData.put("toClientName", toClient.getDisplayName());
            }
            if (toClient.getOfficeId() != null) {
              try {
                String toOfficeName =
                    officeReadPlatformService.retrieveOffice(toClient.getOfficeId()).getName();
                if (StringUtils.isNotBlank(toOfficeName)) {
                  contextData.put("toOfficeName", toOfficeName);
                }
              } catch (Exception e) {
                log.debug("Could not fetch toOfficeName for officeId: {}", toClient.getOfficeId());
              }
            }
          }
        } catch (Exception e) {
          log.warn("Failed to resolve TO client details for clientId: {}", toClientId, e);
        }
      }
    } catch (Exception e) {
      log.warn("Failed to resolve TO client/office names: {}", e.getMessage());
    }
  }

  private Object getFieldValue(
      Map<String, Object> params, Map<String, Object> originalParams, String... possibleKeys) {
    for (String key : possibleKeys) {
      Object value = params.get(key);
      if (isNotEmpty(value)) {
        return value;
      }
      value = originalParams.get(key);
      if (isNotEmpty(value)) {
        return value;
      }
    }
    return "N/A";
  }

  private Long getLongValue(
      Map<String, Object> params, Map<String, Object> originalParams, String key) {
    Object value = params.get(key);
    if (value == null) {
      value = originalParams.get(key);
    }
    if (value != null) {
      if (value instanceof Number) {
        return ((Number) value).longValue();
      }
      try {
        return Long.valueOf(value.toString());
      } catch (NumberFormatException e) {
        log.debug("Could not convert value '{}' for key '{}' to Long", value, key);
      }
    }
    return null;
  }

  private boolean isNotEmpty(Object value) {
    if (value == null) {
      return false;
    }
    if (value instanceof String) {
      return !((String) value).isEmpty();
    }
    return true;
  }

  private void checkForLimits(Map<String, Object> params) {
    SelfAccountTemplateData fromAccount = (SelfAccountTemplateData) params.get("fromAccount");
    SelfAccountTemplateData toAccount = (SelfAccountTemplateData) params.get("toAccount");
    LocalDate transactionDate = (LocalDate) params.get("transactionDate");
    BigDecimal transactionAmount = (BigDecimal) params.get("transactionAmount");

    enforceTptLimits(
        context.authenticatedSelfServiceUser(),
        fromAccount.getAccountId(),
        fromAccount.getAccountType(),
        toAccount.getAccountId(),
        toAccount.getAccountType(),
        transactionDate,
        transactionAmount);
  }

  /**
   * A confirmed SAME_BANK transfer to another client's account has the limits of a legacy tpt
   * transfer. A transfer between the user's own accounts has none, and PIN and SINPE Movil have
   * their own channel rules.
   */
  private void checkLimitsOfConfirmedTransfer(
      AccountTransferConfirmRequest request, AppSelfServiceUser user, SavingsAccount source) {
    if ("PIN".equalsIgnoreCase(request.getTransferType())
        || "SINPE_MOVIL".equalsIgnoreCase(request.getTransferType())) {
      return;
    }
    // Resolved as executeInternalTransfer resolves it, which always credits a savings account
    Long toAccountId = resolveAccountId(request.getToAccount(), request.getToAccountType());
    SavingsAccount destination =
        savingsAccountRepositoryWrapper.findOneWithNotFoundDetection(toAccountId);
    if (isOwnClient(user, destination.getClient())) {
      return;
    }
    enforceTptLimits(
        user,
        source.getId(),
        PortfolioAccountType.SAVINGS.getValue(),
        toAccountId,
        PortfolioAccountType.SAVINGS.getValue(),
        transactionDateUtil.getCurrentTenantLocalDateTime().toLocalDate(),
        request.getTransferAmount());
  }

  private boolean isOwnClient(AppSelfServiceUser user, Client client) {
    return client != null
        && user.getAppUserClientMappings() != null
        && user.getAppUserClientMappings().stream()
            .map(AppSelfServiceUserClientMapping::getClient)
            .anyMatch(own -> own != null && Objects.equals(own.getId(), client.getId()));
  }

  /** The beneficiary's transfer limit and the tenant's daily third-party transfer limit. */
  private void enforceTptLimits(
      AppSelfServiceUser user,
      Long fromAccountId,
      Integer fromAccountType,
      Long toAccountId,
      Integer toAccountType,
      LocalDate transactionDate,
      BigDecimal transactionAmount) {
    Long transferLimit =
        tptBeneficiaryReadPlatformService.getTransferLimit(
            user.getId(), toAccountId, toAccountType);
    if (transferLimit != null
        && transferLimit > 0
        && transactionAmount.compareTo(new BigDecimal(transferLimit)) > 0) {
      throw new BeneficiaryTransferLimitExceededException();
    }

    if (configurationDomainService.isDailyTPTLimitEnabled()) {
      Long dailyTPTLimit = configurationDomainService.getDailyTPTLimit();
      if (dailyTPTLimit != null && dailyTPTLimit > 0) {
        BigDecimal dailyTPTLimitBD = new BigDecimal(dailyTPTLimit);
        BigDecimal totTransactionAmount =
            accountTransfersReadPlatformService.getTotalTransactionAmount(
                fromAccountId, fromAccountType, transactionDate);
        BigDecimal totalSoFar =
            totTransactionAmount == null ? BigDecimal.ZERO : totTransactionAmount;
        if (dailyTPTLimitBD.compareTo(totalSoFar) <= 0
            || dailyTPTLimitBD.compareTo(totalSoFar.add(transactionAmount)) < 0) {
          throw new DailyTPTTransactionAmountLimitExceededException(fromAccountId, fromAccountType);
        }
      }
    }
  }

  private String extractMobile(AppSelfServiceUser user) {
    if (user == null || user.getAppUserClientMappings() == null) return null;
    return user.getAppUserClientMappings().stream()
        .map(AppSelfServiceUserClientMapping::getClient)
        .filter(Objects::nonNull)
        .map(Client::getMobileNo)
        .filter(StringUtils::isNotBlank)
        .findFirst()
        .orElse(null);
  }

  private String extractMobile(AppSelfServiceUser user, Client sourceClient) {
    if (sourceClient != null && StringUtils.isNotBlank(sourceClient.getMobileNo())) {
      return sourceClient.getMobileNo();
    }
    return extractMobile(user);
  }

  private String extractClientIp(HttpServletRequest httpRequest) {
    if (httpRequest == null) return null;
    String xForwardedFor = httpRequest.getHeader("X-Forwarded-For");
    if (StringUtils.isNotBlank(xForwardedFor)) {
      String firstToken = xForwardedFor.split(",")[0].trim();
      if (StringUtils.isNotBlank(firstToken)) return firstToken;
    }
    return httpRequest.getRemoteAddr();
  }

  private void validateDestinationAccount(
      Long appUserId, String destinationAccount, String transferType) {
    boolean isBeneficiaryActive = isAlreadyRegisteredAsBeneficiary(appUserId, destinationAccount);

    if (isBeneficiaryActive) {
      log.info(
          "PREPARE: The destination account {} is already registered and active as a beneficiary.",
          destinationAccount);
      return;
    }

    log.info(
        "PREPARE: Destination account not previously registered. Evaluating channel for: {}",
        transferType);

    String cleanAccount = destinationAccount.replaceAll("\\s+", "");

    if ("SAME_BANK".equalsIgnoreCase(transferType)) {
      log.info(
          "PREPARE [SAME_BANK]: Destination is an internal account. Validation will be performed"
              + " via external ID resolution during execution.");
    } else if ("PIN".equalsIgnoreCase(transferType) || isSameBankIbanAccount(cleanAccount)) {
      log.info(
          "PREPARE [PIN / Same Bank IBAN]: Validating account via"
              + " PinExternalTransferService.getAccountInfo");
      try {
        String accountInfoResponse = pinExternalTransferService.getAccountInfo(cleanAccount);

        if (accountInfoResponse == null) {
          throw new IllegalArgumentException(
              "The account validation service (PIN/Same Bank) is not available.");
        }

        Map<String, Object> accountData = gson.fromJson(accountInfoResponse, Map.class);

        if (accountData == null || isGatewayDisabledOrErrorStatus(accountData)) {
          throw new IllegalArgumentException(
              "The account validation service (PIN/Same Bank) is not available.");
        }

        if (hasGatewayError(accountData.get("error"))
            || (accountData.get("message") instanceof String message
                && StringUtils.containsIgnoreCase(message, "not found"))) {
          throw new IllegalArgumentException(
              "The destination account does not exist in the financial system.");
        }

        String state = String.valueOf(accountData.get("state"));
        String stateDescription = String.valueOf(accountData.get("stateDescription"));

        if (!"1".equals(state) && !"Active".equalsIgnoreCase(stateDescription)) {
          throw new IllegalArgumentException(
              "The destination account exists but is not active (Status: "
                  + stateDescription
                  + ").");
        }

        log.info(
            "PREPARE [PIN / Same Bank]: Account successfully verified. Bank: {}",
            accountData.get("entityName"));

      } catch (IllegalArgumentException e) {
        throw e;
      } catch (Exception e) {
        log.error("Error validating account via PIN/Same Bank: {}", e.getMessage());
        throw new IllegalArgumentException(
            "Could not verify the existence or status of the account.");
      }
    } else if ("SINPE".equalsIgnoreCase(transferType)
        || "SINPE_MOVIL".equalsIgnoreCase(transferType)) {
      log.info("PREPARE [SINPE]: Executing specific validation flow for SINPE.");
    } else {
      log.warn(
          "PREPARE: Could not determine the validation channel for account: {} with type: {}",
          destinationAccount,
          transferType);
    }
  }

  private boolean isSameBankIbanAccount(String accountIdentifier) {
    if (accountIdentifier == null) {
      return false;
    }

    Map<String, String> sinpeProps = getSinpeProperties();
    String bankCode = sinpeProps.getOrDefault("bankCode", "0");

    String cleanAccount = accountIdentifier.replaceAll("\\s+", "").toUpperCase();

    if (cleanAccount.length() >= 8 && cleanAccount.startsWith("CR")) {
      String bankSegment = cleanAccount.substring(4, 8);
      return bankSegment.contains(bankCode);
    }
    return false;
  }

  private void generateAndSendOtpForQuote(
      AppSelfServiceUser user,
      Client sourceClient,
      String destinationTarget,
      BigDecimal transferAmount) {

    String otp = String.format("%06d", new SecureRandom().nextInt(999999));
    LocalDateTime expiry = transactionDateUtil.getCurrentTenantLocalDateTime().plusMinutes(10);

    // ENTITY clients often have null firstname/lastname — resolve safe non-null values
    String firstName =
        resolveNonBlank(
            sourceClient != null ? sourceClient.getFirstname() : null,
            user.getFirstname(),
            sourceClient != null ? sourceClient.getDisplayName() : null,
            sourceClient != null ? sourceClient.getFullname() : null,
            "Entity");

    String lastName =
        resolveNonBlank(
            sourceClient != null ? sourceClient.getLastname() : null, user.getLastname(), "-");

    String middleName = sourceClient != null ? sourceClient.getMiddlename() : null;

    SelfServiceRegistration registration =
        SelfServiceRegistration.instance(
            sourceClient,
            sourceClient != null ? sourceClient.getAccountNumber() : null,
            firstName,
            middleName,
            lastName,
            destinationTarget,
            user.getEmail(),
            otp,
            otp,
            user.getUsername(),
            "TRANSFER_OTP",
            SelfServiceRequestType.ACCOUNT_TRANSFER,
            expiry);

    this.registrationRepository.saveAndFlush(registration);

    Map<String, Object> contextData = new HashMap<>();
    contextData.put("authCode", otp);
    contextData.put("expirationMinutes", 10);
    contextData.put("transferAmount", transferAmount != null ? transferAmount.toString() : "N/A");

    this.applicationEventPublisher.publishEvent(
        SelfServiceNotificationEvent.withTenantContext(
            this,
            SelfServiceNotificationEvent.Type.TRANSFER_OTP,
            user.getId(),
            user.getFirstname(),
            user.getLastname(),
            user.getUsername(),
            user.getEmail(),
            extractMobile(user, sourceClient),
            notificationDeliveryModeUtil.determineMode(
                user.getEmail(), extractMobile(user, sourceClient)),
            "Unknown IP (Quote Phase)",
            LocaleContextHolder.getLocale(),
            contextData));

    log.info("QUOTE: OTP successfully registered and event published for destination target.");
  }

  /** Returns the first non-blank value, or the final fallback if everything is blank/null. */
  private static String resolveNonBlank(String... candidates) {
    if (candidates == null) {
      return "N/A";
    }
    for (String c : candidates) {
      if (StringUtils.isNotBlank(c)) {
        return c.trim();
      }
    }
    return "N/A";
  }

  private BigDecimal executeFeeTransaction(
      AccountTransferConfirmRequest request,
      SavingsAccount sourceSavingsAccount,
      AccountTransferQuoteResponse confirmedFee) {
    log.info(
        "ACCOUNTING CONFIRM: Delegating fee collection for type={}, currency={}, amount={}",
        request.getTransferType(),
        request.getCurrencyCode(),
        request.getTransferAmount());

    Client client = sourceSavingsAccount.getClient();

    try {
      FeeCollectionRequest feeReq =
          FeeCollectionRequest.builder()
              .transferType(request.getTransferType())
              .currencyCode(request.getCurrencyCode())
              .transferMode(request.getTransferMode())
              .transferAmount(request.getTransferAmount())
              .fromAccount(request.getFromAccount())
              .fromAccountType(
                  request.getFromAccountType() != null ? request.getFromAccountType() : 2)
              .clientId(client.getId())
              .fromOfficeId(client.getOffice().getId())
              .transferDateForFineract(getTransferDateForApacheFineract(request))
              .dateFormat(FINERACT_TRANSFER_DATE_FORMAT)
              .locale(FINERACT_TRANSFER_LOCALE)
              .clientFeeAmount(request.getFeeAmount())
              .confirmedConvertedFee(confirmedFee == null ? null : confirmedFee.getFeeAmount())
              .confirmedConvertedFeeDescription(
                  confirmedFee == null ? null : confirmedFee.getFeeDescription())
              .build();

      FeeCollectionResult result = feeCollectionService.collectFee(feeReq);

      log.info(
          "ACCOUNTING CONFIRM: Fee collection result → status={}, txnId={}, fee={} {}",
          result.getStatus(),
          result.getTransactionId(),
          result.getFeeAmount(),
          result.getCurrency());
      return result.getStatus() == FeeCollectionResult.Status.COMPLETED
              && result.getFeeAmount() != null
          ? result.getFeeAmount()
          : BigDecimal.ZERO;
    } catch (Exception e) {
      log.error(
          "ACCOUNTING CONFIRM: Commission collection failed (non-fatal). "
              + "Original transfer remains intact.",
          e);
      persistFailedFeeAudit(client.getId(), request);
      return BigDecimal.ZERO;
    }
  }

  private boolean isAlreadyRegisteredAsBeneficiary(Long appUserId, String destinationAccount) {
    if (destinationAccount == null || destinationAccount.isBlank()) {
      return false;
    }
    try {
      String cleanAccount = destinationAccount.replaceAll("\\s+", "");
      boolean isRegistered =
          this.tptBeneficiaryReadPlatformService.isBeneficiaryRegistered(appUserId, cleanAccount);
      log.info(
          "BENEFICIARY VALIDATION: Does account {} belong to the beneficiaries of user {}?: {}",
          cleanAccount,
          appUserId,
          isRegistered);
      return isRegistered;
    } catch (Exception e) {
      log.error(
          "BENEFICIARY VALIDATION: Error executing query on m_selfservice_beneficiaries_tpt for"
              + " account: {}",
          destinationAccount,
          e);
      return false;
    }
  }

  private Map<String, String> getSinpeProperties() {
    String sql =
        "SELECT esp.name, esp.value FROM c_external_service_properties esp JOIN c_external_service"
            + " es ON esp.external_service_id = es.id WHERE es.name = 'SinpeService'";
    List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql);
    Map<String, String> properties = new HashMap<>();
    for (Map<String, Object> row : rows) {
      properties.put((String) row.get("name"), (String) row.get("value"));
    }
    return properties;
  }

  private Long resolveAccountId(String accountIdentifier, Integer accountType) {
    if (StringUtils.isBlank(accountIdentifier)) {
      throw new IllegalArgumentException("Account identifier cannot be null or blank.");
    }

    String trimmed = accountIdentifier.trim();
    log.debug("Resolving account identifier: {}", trimmed);

    try {
      Long numericId = Long.valueOf(trimmed);
      log.debug("Parsed as numeric ID: {}", numericId);
      return resolveNumericAccountId(numericId, accountType);
    } catch (NumberFormatException e) {
      log.debug("Not a numeric ID, treating as external ID / IBAN");
    }

    PortfolioAccountType type = PortfolioAccountType.fromInt(accountType != null ? accountType : 2);
    org.apache.fineract.infrastructure.core.domain.ExternalId externalId =
        externalIdFactory.create(trimmed);

    if (type == PortfolioAccountType.SAVINGS) {
      Long accountId = savingsAccountRepositoryWrapper.findIdByExternalId(externalId);
      if (accountId == null) {
        throw new SavingsAccountNotFoundException(trimmed);
      }
      SavingsAccount savingsAccount =
          savingsAccountRepositoryWrapper.findOneWithNotFoundDetection(accountId);
      log.info(
          "Resolved savings account externalId={} -> internalId={}",
          trimmed,
          savingsAccount.getId());
      return savingsAccount.getId();
    } else if (type == PortfolioAccountType.LOAN) {
      var loan = loanAssembler.assembleFrom(externalId);
      log.info("Resolved loan externalId={} -> internalId={}", trimmed, loan.getId());
      return loan.getId();
    }

    throw new IllegalArgumentException(
        "Unsupported account type: " + accountType + " for identifier: " + trimmed);
  }

  private Long resolveNumericAccountId(Long numericId, Integer accountType) {
    PortfolioAccountType type = PortfolioAccountType.fromInt(accountType != null ? accountType : 2);
    if (type == PortfolioAccountType.SAVINGS) {
      return savingsAccountAssembler.assembleFrom(numericId, false).getId();
    } else if (type == PortfolioAccountType.LOAN) {
      return loanAssembler.assembleFrom(numericId).getId();
    }
    throw new IllegalArgumentException("Unsupported numeric account type: " + accountType);
  }

  // =====================================================================
  //  RESEND OTP
  // =====================================================================
  @Override
  @Transactional
  public Object resendTransferOtp(ResendOtpRequest resendRequest, HttpServletRequest httpRequest) {
    if (isAuthorizationProtected(StepUpAction.CONFIRM_TRANSFER)) {
      // The transfer OTP is now issued and resent by /v1/self/stepup/challenges.
      throw StepUpException.legacyOtpDisabled();
    }
    AppSelfServiceUser user = context.authenticatedSelfServiceUser();
    SavingsAccount sourceSavingsAccount =
        validateSourceAccountOwnership(user, resendRequest.getFromAccount(), null);
    Client sourceClient = sourceSavingsAccount.getClient();

    log.info("RESEND OTP: Starting for userId={}, clientId={}", user.getId(), sourceClient.getId());

    List<SelfServiceRegistration> activeOtps =
        registrationRepository
            .findByClient_IdAndUsernameAndRequestTypeAndConsumedFalseOrderByIdDesc(
                sourceClient.getId(), user.getUsername(), SelfServiceRequestType.ACCOUNT_TRANSFER);

    if (!activeOtps.isEmpty()) {
      log.info(
          "RESEND OTP: Found {} active OTP(s) – marking them expired/consumed", activeOtps.size());
      for (SelfServiceRegistration reg : activeOtps) {
        markAsExpired(reg);
      }
    } else {
      log.info("RESEND OTP: No active OTP found → generating fresh one.");
      return generateNewOtpForResend(user, sourceClient, resendRequest, httpRequest);
    }

    releaseOtpCooldown(user);

    Object result = generateNewOtpForResend(user, sourceClient, resendRequest, httpRequest);

    log.info("RESEND OTP: Completed for userId={}", user.getId());
    return result;
  }

  private Object generateNewOtpForResend(
      AppSelfServiceUser user,
      Client sourceClient,
      ResendOtpRequest resendRequest,
      HttpServletRequest httpRequest) {
    AccountTransferConfirmRequest dummy = new AccountTransferConfirmRequest();
    dummy.setFromAccount(resendRequest.getFromAccount());
    dummy.setToAccount(resendRequest.getToAccount());
    dummy.setTransferType(resendRequest.getTransferType());
    dummy.setTransferDescription(resendRequest.getTransferDescription());
    dummy.setTransferAmount(BigDecimal.ZERO);
    return generateAndSendOtp(dummy, user, sourceClient, httpRequest);
  }

  /**
   * Step-up (MX-488) for {@code POST /accounttransfers}: third-party ({@code type=tpt}) or own
   * account transfers. The digest is computed from the validated request, never from the client.
   */
  private void requireStepUpForTransfer(
      String type, Map<String, Object> params, HttpServletRequest httpRequest) {
    final StepUpAction action =
        "tpt".equals(type) ? StepUpAction.TPT_TRANSFER : StepUpAction.OWN_TRANSFER;
    requireAuthorization(
        action,
        httpRequest,
        () -> {
          final SelfAccountTemplateData from = (SelfAccountTemplateData) params.get("fromAccount");
          final SelfAccountTemplateData to = (SelfAccountTemplateData) params.get("toAccount");
          final BigDecimal amount = (BigDecimal) params.get("transactionAmount");
          return StepUpPayloadHasher.hash(
              action,
              StepUpTransferPayloads.forTransfer(
                  from.getAccountId(),
                  from.getAccountType(),
                  to.getAccountId(),
                  to.getAccountType(),
                  amount));
        },
        (BigDecimal) params.get("transactionAmount"));
  }

  /** Step-up (MX-488) for {@code POST /accounttransfers/confirm}. */
  private void requireStepUpForConfirm(
      AccountTransferConfirmRequest request, HttpServletRequest httpRequest) {
    requireAuthorization(
        StepUpAction.CONFIRM_TRANSFER,
        httpRequest,
        () ->
            StepUpPayloadHasher.hash(
                StepUpAction.CONFIRM_TRANSFER,
                StepUpTransferPayloads.forConfirm(
                    request.getFromAccount(),
                    request.getFromAccountType(),
                    request.getToAccount(),
                    request.getToAccountType(),
                    request.getToPhoneNumber(),
                    request.getTransferType(),
                    request.getCurrencyCode(),
                    request.getTransferAmount())),
        request.getTransferAmount());
  }

  /** {@code true} when the transaction PIN or step-up protects {@code action}. */
  private boolean isAuthorizationProtected(StepUpAction action) {
    return authorizationGuard.isProtected(action) || stepUpGuard.isProtected(action);
  }

  /**
   * Requires the grant of the framework that protects {@code action}: the transaction PIN
   * authorization when the tenant protects it that way, otherwise step-up.
   */
  private void requireAuthorization(
      StepUpAction action,
      HttpServletRequest httpRequest,
      Supplier<String> payloadHash,
      BigDecimal amount) {
    if (!authorizationGuard.requireIfProtected(action, httpRequest, payloadHash, amount)) {
      stepUpGuard.requireIfProtected(action, httpRequest, payloadHash);
    }
  }

  private void markAsExpired(SelfServiceRegistration reg) {
    reg.setExpiresAt(transactionDateUtil.getCurrentTenantLocalDateTime().minusSeconds(1));
    reg.markConsumed();
    registrationRepository.saveAndFlush(reg);
    log.info("Marked OTP registration {} as expired/consumed", reg.getId());
  }

  /**
   * Reads the answer of a gateway that has already accepted the transfer (MX-503). It must not
   * throw: the money has left, and an exception here would roll back the confirm together with the
   * consumed OTP or step-up token, so the same code could send the transfer a second time. A body
   * that is not JSON is treated like an empty one; the response then uses the request's data.
   */
  private Map<String, Object> readAcceptedGatewayResponse(String channel, String body) {
    try {
      return gson.fromJson(body, Map.class);
    } catch (JsonParseException e) {
      log.warn(
          "CONFIRM {}: the gateway accepted the transfer but its answer is not JSON; using the"
              + " request data. Answer (truncated): {}",
          channel,
          StringUtils.abbreviate(body, 200));
      return null;
    }
  }

  private static boolean isGatewayDisabledOrErrorStatus(Map<String, Object> data) {
    if (data == null) {
      return false;
    }
    Object status = data.get("status");
    if (status instanceof String s) {
      return "disabled".equalsIgnoreCase(s.trim()) || "error".equalsIgnoreCase(s.trim());
    }
    return false;
  }

  private static boolean hasGatewayError(Object errorValue) {
    if (errorValue == null) {
      return false;
    }
    if (errorValue instanceof Boolean b) {
      return b;
    }
    if (errorValue instanceof String s) {
      return StringUtils.isNotBlank(s);
    }
    if (errorValue instanceof java.util.Collection<?> c) {
      return !c.isEmpty();
    }
    if (errorValue instanceof Map<?, ?> m) {
      return !m.isEmpty();
    }
    return true;
  }

  private static boolean isGatewayRejected(Map<String, Object> data) {
    if (data == null) {
      return false;
    }
    return isGatewayDisabledOrErrorStatus(data)
        || hasGatewayError(data.get("error"))
        || "false".equalsIgnoreCase(String.valueOf(data.get("successful")));
  }

  private Map<String, Object> normalizeGatewayResponse(
      Map<String, Object> rawData, BigDecimal requestedAmount, String fallbackCurrency) {
    Map<String, Object> data = rawData == null ? new HashMap<>() : new HashMap<>(rawData);
    Object debit =
        data.get("debitedAmount") != null ? data.get("debitedAmount") : data.get("amount");
    data.put("debitedAmount", responseDecimal(debit, requestedAmount));
    // The locally collected commission replaces the gateway value.
    data.remove("commissionAmount");
    data.put("exchangeRate", responseDecimal(data.get("exchangeRate"), BigDecimal.ONE));
    return homologateResponseData(data, requestedAmount, fallbackCurrency);
  }

  private static BigDecimal responseDecimal(Object value, BigDecimal fallback) {
    if (value == null) {
      return fallback;
    }
    if (value instanceof BigDecimal decimal) {
      return decimal;
    }
    try {
      return new BigDecimal(value.toString());
    } catch (NumberFormatException ignored) {
      // The gateway already accepted the transfer. Keep the remaining response fields.
      return fallback;
    }
  }

  private Map<String, Object> homologateResponseData(
      Map<String, Object> rawData, BigDecimal fallbackAmount, String fallbackCurrency) {
    if (rawData == null) {
      rawData = new HashMap<>();
    }

    Map<String, Object> data = new HashMap<>(rawData);

    String operationId =
        data.containsKey("operationId") && data.get("operationId") != null
            ? data.get("operationId").toString()
            : "";

    String internalRef =
        data.get("internalRefNumber") != null
            ? data.get("internalRefNumber").toString()
            : (data.get("channelRefNumber") != null ? data.get("channelRefNumber").toString() : "");

    String channelRef =
        data.get("channelRefNumber") != null
            ? data.get("channelRefNumber").toString()
            : (data.get("internalRefNumber") != null
                ? data.get("internalRefNumber").toString()
                : "");

    String sinpeRef =
        data.get("sinpeRefNumber") != null ? data.get("sinpeRefNumber").toString() : "";

    Object rawDebited =
        data.get("debitedAmount") != null ? data.get("debitedAmount") : data.get("amount");
    BigDecimal debitedAmount = responseDecimal(rawDebited, fallbackAmount);

    String debitCurrencyCode =
        data.get("debitCurrencyCode") != null
            ? data.get("debitCurrencyCode").toString()
            : (data.get("currency") != null ? data.get("currency").toString() : fallbackCurrency);

    BigDecimal commissionAmount = responseDecimal(data.get("commissionAmount"), BigDecimal.ZERO);

    String commissionCurrency =
        data.get("commissionCurrency") != null
            ? data.get("commissionCurrency").toString()
            : (debitCurrencyCode != null ? debitCurrencyCode : "");

    BigDecimal exchangeRate = responseDecimal(data.get("exchangeRate"), BigDecimal.ONE);

    String registrationDate =
        data.get("registrationDate") != null ? data.get("registrationDate").toString() : "";
    String processingDate =
        data.get("processingDate") != null ? data.get("processingDate").toString() : "";

    Integer stateCode = 32;
    Object rawState = data.containsKey("stateCode") ? data.get("stateCode") : data.get("state");
    if (rawState != null) {
      try {
        stateCode = Double.valueOf(rawState.toString()).intValue();
      } catch (Exception ignored) {
      }
    }

    String stateDescription;
    switch (stateCode) {
      case 1:
        stateDescription = "Registered";
        break;
      case 32:
        stateDescription = "Completed";
        break;
      case 128:
        stateDescription = "Rejected";
        break;
      case 256:
        stateDescription = "Pending";
        break;
      default:
        stateDescription = "Completed";
        break;
    }

    Integer rejectCode = 0;
    if (data.get("rejectCode") != null) {
      try {
        rejectCode = Double.valueOf(data.get("rejectCode").toString()).intValue();
      } catch (Exception ignored) {
      }
    } else if (stateCode == 128) {
      rejectCode = 128;
    }

    String rejectDescription =
        data.get("rejectDescription") != null ? data.get("rejectDescription").toString() : "";
    if (rejectDescription.isEmpty() && stateCode == 128) {
      rejectDescription = "Transaction rejected";
    }

    boolean successful =
        data.get("successful") != null
            ? Boolean.parseBoolean(data.get("successful").toString())
            : (stateCode == 32);

    Object customData = data.get("customData");

    data.remove("amount");
    data.remove("currency");
    data.remove("state");

    data.put("operationId", operationId);
    data.put("internalRefNumber", internalRef);
    data.put("channelRefNumber", channelRef);
    data.put("sinpeRefNumber", sinpeRef);
    data.put("debitedAmount", debitedAmount);
    data.put("debitCurrencyCode", debitCurrencyCode);
    data.put("commissionAmount", commissionAmount);
    data.put("commissionCurrency", commissionCurrency);
    data.put("exchangeRate", exchangeRate);
    data.put("registrationDate", registrationDate);
    data.put("processingDate", processingDate);
    data.put("stateCode", stateCode);
    data.put("stateDescription", stateDescription);
    data.put("rejectCode", rejectCode);
    data.put("rejectDescription", rejectDescription);
    data.put("successful", successful);
    data.put("customData", customData);

    return data;
  }

  private void validateSufficientFunds(
      String fromAccountIdentifier,
      Integer fromAccountType,
      BigDecimal transferAmount,
      BigDecimal feeAmount) {

    if (StringUtils.isBlank(fromAccountIdentifier)) {
      throw new IllegalArgumentException(
          "Source account (fromAccount) is required for balance validation.");
    }

    BigDecimal transfer = transferAmount != null ? transferAmount : BigDecimal.ZERO;
    BigDecimal fee = feeAmount != null ? feeAmount : BigDecimal.ZERO;
    BigDecimal totalRequired = transfer.add(fee);

    if (totalRequired.compareTo(BigDecimal.ZERO) <= 0) {
      return;
    }

    Long fromAccountId =
        resolveAccountId(fromAccountIdentifier, fromAccountType != null ? fromAccountType : 2);

    SavingsAccount fromSavings =
        savingsAccountRepositoryWrapper.findOneWithNotFoundDetection(fromAccountId);

    validateSufficientFunds(fromSavings, transferAmount, feeAmount);
  }

  private void validateSufficientFunds(
      SavingsAccount fromSavings, BigDecimal transferAmount, BigDecimal feeAmount) {

    BigDecimal transfer = transferAmount != null ? transferAmount : BigDecimal.ZERO;
    BigDecimal fee = feeAmount != null ? feeAmount : BigDecimal.ZERO;
    BigDecimal totalRequired = transfer.add(fee);

    if (totalRequired.compareTo(BigDecimal.ZERO) <= 0) {
      return;
    }

    BigDecimal available;
    try {
      available = fromSavings.getWithdrawableBalance();
    } catch (Exception e) {
      log.warn(
          "getWithdrawableBalance() unavailable, falling back to account balance. cause={}",
          e.getMessage());
      available =
          fromSavings.getSummary() != null
              ? fromSavings.getSummary().getAccountBalance()
              : fromSavings.getAccountBalance();
    }

    if (available == null) {
      available = BigDecimal.ZERO;
    }

    if (available.compareTo(totalRequired) < 0) {
      final List<ApiParameterError> errors = new ArrayList<>();
      final DataValidatorBuilder base =
          new DataValidatorBuilder(errors).resource("accounttransfer");
      base.reset()
          .parameter("transferAmount")
          .value(totalRequired)
          .failWithCode(
              "insufficient.account.balance",
              "Insufficient funds in source account. Available: "
                  + available.toPlainString()
                  + ", required (transfer + fee): "
                  + totalRequired.toPlainString()
                  + ".");
      throw new PlatformApiDataValidationException(errors);
    }

    log.info(
        "FUNDS CHECK OK: accountId={}, available={}, transfer={}, fee={}, totalRequired={}",
        fromSavings.getId(),
        available,
        transfer,
        fee,
        totalRequired);
  }

  private SavingsAccount validateSourceAccountOwnership(
      AppSelfServiceUser user, String fromAccountIdentifier, Integer fromAccountType) {
    SavingsAccount sourceSavingsAccount =
        resolveSourceSavingsAccountForOwnership(fromAccountIdentifier, fromAccountType);
    Long sourceClientId =
        sourceSavingsAccount.getClient() != null ? sourceSavingsAccount.getClient().getId() : null;

    if (sourceClientId == null || !mappedClientIds(user).contains(sourceClientId)) {
      throw invalidSourceAccountException();
    }

    return sourceSavingsAccount;
  }

  private SavingsAccount resolveSourceSavingsAccountForOwnership(
      String fromAccountIdentifier, Integer fromAccountType) {
    try {
      PortfolioAccountType type =
          PortfolioAccountType.fromInt(fromAccountType != null ? fromAccountType : 2);
      if (type != PortfolioAccountType.SAVINGS) {
        throw invalidSourceAccountException();
      }

      Long fromAccountId = resolveAccountId(fromAccountIdentifier, type.getValue());
      return savingsAccountRepositoryWrapper.findOneWithNotFoundDetection(fromAccountId);
    } catch (PlatformApiDataValidationException
        | AbstractPlatformResourceNotFoundException
        | IllegalArgumentException e) {
      log.debug("Source account ownership validation failed.", e);
      throw invalidSourceAccountException();
    }
  }

  private Set<Long> mappedClientIds(AppSelfServiceUser user) {
    if (user == null || user.getAppUserClientMappings() == null) {
      return Set.of();
    }

    return user.getAppUserClientMappings().stream()
        .map(AppSelfServiceUserClientMapping::getClient)
        .filter(Objects::nonNull)
        .map(Client::getId)
        .filter(Objects::nonNull)
        .collect(Collectors.toSet());
  }

  /**
   * Rejects a prepare request with a missing, zero or negative transferAmount, or a missing
   * toAccount or fromAccount. Every invalid field is reported at once.
   */
  private void validatePrepareRequest(final AccountTransferPrepareRequest request) {
    final List<ApiParameterError> errors = new ArrayList<>();
    final DataValidatorBuilder base = new DataValidatorBuilder(errors).resource("accounttransfer");
    validateTransferAmount(base, request.getTransferAmount());
    base.reset().parameter("toAccount").value(request.getToAccount()).notBlank();
    base.reset().parameter("fromAccount").value(request.getFromAccount()).notBlank();
    if (!errors.isEmpty()) {
      throw new PlatformApiDataValidationException(errors);
    }
    validateDestinationIsSavings(request);
  }

  /**
   * Rejects a quote request with a missing, zero or negative transferAmount. toAccount is not
   * required here: the fee does not depend on it, and SINPE Movil sends toPhoneNumber instead.
   */
  private void validateQuoteRequest(final AccountTransferPrepareRequest request) {
    final List<ApiParameterError> errors = new ArrayList<>();
    validateTransferAmount(
        new DataValidatorBuilder(errors).resource("accounttransfer"), request.getTransferAmount());
    if (!errors.isEmpty()) {
      throw new PlatformApiDataValidationException(errors);
    }
    validateDestinationIsSavings(request);
  }

  /**
   * SAME_BANK, and every other transfer that is not PIN or SINPE Movil, always credits a savings
   * account. A loan as the destination would credit the savings account with the same id, which can
   * belong to another client, so any type other than savings is refused.
   */
  private static void validateDestinationIsSavings(final AccountTransferPrepareRequest request) {
    if ("PIN".equalsIgnoreCase(request.getTransferType())
        || "SINPE_MOVIL".equalsIgnoreCase(request.getTransferType())
        || request.getToAccountType() == null
        || PortfolioAccountType.SAVINGS.getValue().equals(request.getToAccountType())) {
      return;
    }
    final List<ApiParameterError> errors = new ArrayList<>();
    new DataValidatorBuilder(errors)
        .resource("accounttransfer")
        .parameter("toAccountType")
        .value(request.getToAccountType())
        .failWithCode("not.supported", "Only a savings account can receive this transfer.");
    throw new PlatformApiDataValidationException(errors);
  }

  // Uses signum() instead of DataValidatorBuilder.positiveAmount(), which converts the amount to a
  // double and throws for values beyond the double range.
  private static void validateTransferAmount(
      final DataValidatorBuilder base, final BigDecimal transferAmount) {
    base.reset().parameter("transferAmount").value(transferAmount).notNull();
    if (transferAmount != null && transferAmount.signum() <= 0) {
      base.reset()
          .parameter("transferAmount")
          .value(transferAmount)
          .failWithCode(
              "not.greater.than.zero", "The parameter `transferAmount` must be greater than 0.");
    }
  }

  private PlatformApiDataValidationException invalidSourceAccountException() {
    final List<ApiParameterError> errors = new ArrayList<>();
    final DataValidatorBuilder base = new DataValidatorBuilder(errors).resource("accounttransfer");
    base.reset()
        .parameter("fromAccount")
        .failWithCode("invalid.source.account", "Source account is invalid or unavailable.");
    return new PlatformApiDataValidationException(errors);
  }

  private String buildTransferDescription(AccountTransferPrepareRequest request) {
    final String description = request.getTransferDescription();
    final String mode = request.getTransferMode();

    log.info(
        "buildTransferDescription[PREPARE]: rawDescription='{}', transferMode='{}', length={}",
        description,
        mode,
        description != null ? description.length() : 0);

    final boolean useOriginal =
        description != null && !description.isBlank() && description.length() >= 15;

    final String result =
        useOriginal
            ? description
            : (description != null && !description.isBlank() ? description : "Transfer")
                + " via "
                + (mode != null ? mode : "");

    final String formatted = String.format("%-15s", result);

    if (useOriginal) {
      log.info(
          "buildTransferDescription[PREPARE]: using original description (length={}) → '{}'",
          description.length(),
          formatted.trim());
    } else {
      log.info(
          "buildTransferDescription[PREPARE]: synthesized description (length={}, mode={}) → '{}'",
          description != null ? description.length() : 0,
          mode,
          formatted.trim());
    }

    return formatted;
  }

  private String buildTransferDescription(AccountTransferConfirmRequest request) {
    if (request == null) {
      log.warn(
          "buildTransferDescription[CONFIRM]: request is null — falling back to default description"
              + " 'Transfer'");
      return String.format("%-15s", "Transfer");
    }

    final String description = request.getTransferDescription();
    String mode = request.getTransferMode();
    if (StringUtils.isBlank(mode)) {
      mode = request.getTransferType();
      log.info(
          "buildTransferDescription[CONFIRM]: transferMode blank — falling back to"
              + " transferType='{}'",
          mode);
    }

    log.info(
        "buildTransferDescription[CONFIRM]: rawDescription='{}', effectiveMode='{}', length={}",
        description,
        mode,
        description != null ? description.length() : 0);

    final boolean useOriginal =
        description != null && !description.isBlank() && description.length() >= 15;

    final String result =
        useOriginal
            ? description
            : (description != null && !description.isBlank() ? description : "Transfer")
                + " via "
                + (mode != null ? mode : "");

    final String formatted = String.format("%-15s", result);

    if (useOriginal) {
      log.info(
          "buildTransferDescription[CONFIRM]: using original description (length={}) → '{}'",
          description.length(),
          formatted.trim());
    } else {
      log.info(
          "buildTransferDescription[CONFIRM]: synthesized description (length={}, mode={}) → '{}'",
          description != null ? description.length() : 0,
          mode,
          formatted.trim());
    }

    return formatted;
  }
}
