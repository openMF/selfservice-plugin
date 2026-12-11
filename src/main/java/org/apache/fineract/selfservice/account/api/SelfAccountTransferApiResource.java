/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.api;

import com.google.gson.Gson;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.UriInfo;
import java.util.Collection;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.commands.service.PortfolioCommandSourceWritePlatformService;
import org.apache.fineract.infrastructure.configuration.domain.ConfigurationDomainService;
import org.apache.fineract.infrastructure.core.api.ApiRequestParameterHelper;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
import org.apache.fineract.infrastructure.core.exception.InvalidJsonException;
import org.apache.fineract.infrastructure.core.exception.UnrecognizedQueryParamException;
import org.apache.fineract.infrastructure.core.serialization.ApiRequestJsonSerializationSettings;
import org.apache.fineract.infrastructure.core.serialization.DefaultToApiJsonSerializer;
import org.apache.fineract.portfolio.account.service.AccountTransfersReadPlatformService;
import org.apache.fineract.selfservice.account.data.AccountTransferConfirmRequest;
import org.apache.fineract.selfservice.account.data.AccountTransferPrepareRequest;
import org.apache.fineract.selfservice.account.data.ResendOtpRequest;
import org.apache.fineract.selfservice.account.data.SelfAccountTemplateData;
import org.apache.fineract.selfservice.account.data.SelfAccountTransferData;
import org.apache.fineract.selfservice.account.data.SelfAccountTransferDataValidator;
import org.apache.fineract.selfservice.account.data.SelfAccountTransferDataValidator.TransactionDetailsRequest;
import org.apache.fineract.selfservice.account.service.AccountTransferQuoteService;
import org.apache.fineract.selfservice.account.service.SelfAccountTransferReadService;
import org.apache.fineract.selfservice.account.service.SelfAccountTransferWritePlatformService;
import org.apache.fineract.selfservice.account.service.SelfBeneficiariesTPTReadPlatformService;
import org.apache.fineract.selfservice.account.service.SinpeExternalApiClient;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRegistrationRepository;
import org.apache.fineract.selfservice.security.guard.SelfServiceOwnershipGuard;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Path("/v1/self/accounttransfers")
@Component
@Tag(
    name = "Self Account transfer",
    description =
        "Endpoints for 3-step account transfers (Prepare, Quote, Confirm) and legacy account"
            + " transfers")
@RequiredArgsConstructor
@Slf4j
public class SelfAccountTransferApiResource {

  private final PlatformSelfServiceSecurityContext context;
  private final SelfAccountTransferWritePlatformService transferWritePlatformService;
  private final AccountTransferQuoteService quoteService;
  private final SinpeExternalApiClient sinpeExternalApiClient;
  private final SelfServiceRegistrationRepository registrationRepository;
  private final ApplicationEventPublisher applicationEventPublisher;
  private final Environment env;

  private final DefaultToApiJsonSerializer<SelfAccountTransferData> toApiJsonSerializer;
  private final PortfolioCommandSourceWritePlatformService commandsSourceWritePlatformService;
  private final SelfAccountTransferReadService selfAccountTransferReadService;
  private final ApiRequestParameterHelper apiRequestParameterHelper;
  private final SelfAccountTransferDataValidator dataValidator;
  private final SelfBeneficiariesTPTReadPlatformService tptBeneficiaryReadPlatformService;
  private final ConfigurationDomainService configurationDomainService;
  private final AccountTransfersReadPlatformService accountTransfersReadPlatformService;
  private final SelfServiceOwnershipGuard selfServiceOwnershipGuard;

  @POST
  @Path("/prepare")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Prepare Transfer",
      description = "Validates and prepares the transfer details.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "OK",
        content = @Content(schema = @Schema(implementation = String.class))),
    @ApiResponse(
        responseCode = "400",
        description =
            "Missing or malformed body, missing, zero or negative transferAmount, missing"
                + " toAccount or fromAccount, invalid source account, or insufficient funds")
  })
  public String prepare(final String apiRequestBodyAsJson) {
    context.authenticatedSelfServiceUser().validateHasCreatePermission("ACCOUNTTRANSFER");
    AccountTransferPrepareRequest request =
        parseBody(apiRequestBodyAsJson, AccountTransferPrepareRequest.class);
    // A blank source is not an account: prepareTransfer reports it as a field error, together
    // with any other invalid field, before it resolves any account.
    if (StringUtils.isNotBlank(request.getFromAccount())) {
      this.selfServiceOwnershipGuard.validateTransferSourceOwnership(
          request.getFromAccount(), request.getFromAccountType());
    }
    Object result = transferWritePlatformService.prepareTransfer(request);
    return result instanceof String ? (String) result : new Gson().toJson(result);
  }

  @POST
  @Path("/quote")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Quote Transfer",
      description = "Calculates the transfer fee based on business rules.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "OK",
        content = @Content(schema = @Schema(implementation = String.class))),
    @ApiResponse(
        responseCode = "400",
        description =
            "Missing or malformed body, missing, zero or negative transferAmount, invalid source"
                + " account, or insufficient funds")
  })
  public String quote(final String apiRequestBodyAsJson) {
    context.authenticatedSelfServiceUser().validateHasCreatePermission("ACCOUNTTRANSFER");
    AccountTransferPrepareRequest request =
        parseBody(apiRequestBodyAsJson, AccountTransferPrepareRequest.class);
    if (request.getFromAccount() != null) {
      this.selfServiceOwnershipGuard.validateTransferSourceOwnership(
          request.getFromAccount(), request.getFromAccountType());
    }
    Object result = transferWritePlatformService.quoteTransfer(request);
    return result instanceof String ? (String) result : new Gson().toJson(result);
  }

  @POST
  @Path("/confirm")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Confirm Transfer",
      description =
          "Confirms the transfer with a valid OTP or step-up token. For a fee that requires"
              + " currency conversion, send the feeAmount from the quote. If the current fee"
              + " differs, get a new quote and confirm its amount.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "OK",
        content = @Content(schema = @Schema(implementation = String.class))),
    @ApiResponse(
        responseCode = "400",
        description =
            "Validation error, such as a missing or malformed body, an invalid or expired OTP, or"
                + " an invalid source account")
  })
  public String confirm(
      final String apiRequestBodyAsJson, @Context HttpServletRequest httpRequest) {
    context.authenticatedSelfServiceUser().validateHasCreatePermission("ACCOUNTTRANSFER");
    AccountTransferConfirmRequest request =
        parseBody(apiRequestBodyAsJson, AccountTransferConfirmRequest.class);
    if (request.getFromAccount() != null) {
      this.selfServiceOwnershipGuard.validateTransferSourceOwnership(
          request.getFromAccount(), request.getFromAccountType());
    }
    Object result = transferWritePlatformService.confirmTransfer(request, httpRequest);
    return result instanceof String ? (String) result : new Gson().toJson(result);
  }

  @GET
  @Path("template")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Retrieve Account Transfer Template",
      description =
          "Returns list of loan/savings accounts that can be used for account transfer\n\n"
              + "Example Requests:\n\n"
              + "self/accounttransfers/template\n")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "OK",
        content =
            @Content(
                array =
                    @ArraySchema(
                        schema =
                            @Schema(
                                implementation =
                                    SelfAccountTransferApiResourceSwagger
                                        .GetAccountTransferTemplateResponse.class))))
  })
  public String template(
      @DefaultValue("") @QueryParam("type") @Parameter(name = "type") final String type,
      @Context final UriInfo uriInfo) {

    AppSelfServiceUser user = this.context.authenticatedSelfServiceUser();
    final ApiRequestJsonSerializationSettings settings =
        this.apiRequestParameterHelper.process(uriInfo.getQueryParameters());

    Collection<SelfAccountTemplateData> selfTemplateData =
        this.selfAccountTransferReadService.retrieveSelfAccountTemplateData(user);

    if ("tpt".equals(type)) {
      Collection<SelfAccountTemplateData> tptTemplateData =
          this.tptBeneficiaryReadPlatformService.retrieveTPTSelfAccountTemplateData(user);
      return this.toApiJsonSerializer.serialize(
          settings, new SelfAccountTransferData(selfTemplateData, tptTemplateData));
    }

    return this.toApiJsonSerializer.serialize(
        settings, new SelfAccountTransferData(selfTemplateData, selfTemplateData));
  }

  @POST
  @Path("/otp/resend")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Resend OTP for Transfer Confirmation",
      description =
          "Resends OTP for pending transfer confirmation. Regenerates new OTP and expires previous"
              + " if remaining time < 50% of total expiry.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "OK",
        content = @Content(schema = @Schema(implementation = String.class))),
    @ApiResponse(
        responseCode = "400",
        description = "Validation error, such as a missing or malformed body")
  })
  public String resendOtp(
      final String apiRequestBodyAsJson, @Context HttpServletRequest httpRequest) {
    context.authenticatedSelfServiceUser().validateHasCreatePermission("ACCOUNTTRANSFER");
    ResendOtpRequest request = parseBody(apiRequestBodyAsJson, ResendOtpRequest.class);
    Object result = transferWritePlatformService.resendTransferOtp(request, httpRequest);
    return result instanceof String ? (String) result : new Gson().toJson(result);
  }

  /** Transfers waiting for a second signature that the caller can see as a signatory. */
  @GET
  @Path("/approvals")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "List transfers waiting for a second signature",
      description =
          "Pending transfers of the ENTITY clients where the caller is an active signatory.")
  public String retrievePendingApprovals() {
    context.authenticatedSelfServiceUser().validateHasCreatePermission("ACCOUNTTRANSFER");
    return (String) transferWritePlatformService.retrievePendingApprovals();
  }

  /**
   * Approves ({@code command=approve}) or rejects ({@code command=reject}) a held transfer. Any
   * other command is refused with {@link UnrecognizedQueryParamException}.
   */
  @POST
  @Path("/approvals/{approvalId}")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Approve or reject a held transfer",
      description =
          "command=approve executes the transfer and needs an X-Step-Up-Token for action"
              + " APPROVE_SECOND_SIGNATURE bound to this approvalId. command=reject closes it."
              + " The initiator cannot decide on their own transfer.")
  public String decideApproval(
      @PathParam("approvalId") final Long approvalId,
      @QueryParam("command") final String command,
      @Context HttpServletRequest httpRequest) {
    context.authenticatedSelfServiceUser().validateHasCreatePermission("ACCOUNTTRANSFER");
    Object result;
    if ("approve".equals(command)) {
      result = transferWritePlatformService.approveTransfer(approvalId, httpRequest);
    } else if ("reject".equals(command)) {
      result = transferWritePlatformService.rejectTransfer(approvalId);
    } else {
      throw new UnrecognizedQueryParamException("command", command);
    }
    return result instanceof String ? (String) result : new Gson().toJson(result);
  }

  @POST
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Create new Transfer",
      description =
          "Ability to create new transfer of monetary funds from one account to another.\n\n"
              + "Example Requests:\n\n"
              + "self/accounttransfers/\n")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "OK",
        content =
            @Content(
                array =
                    @ArraySchema(
                        schema =
                            @Schema(
                                implementation =
                                    SelfAccountTransferApiResourceSwagger.PostNewTransferResponse
                                        .class))))
  })
  public String create(
      @DefaultValue("") @QueryParam("type") @Parameter(name = "type") final String type,
      final String apiRequestBodyAsJson,
      @Context HttpServletRequest httpRequest) {

    context.authenticatedSelfServiceUser().validateHasCreatePermission("ACCOUNTTRANSFER");

    Map<String, Object> params = this.dataValidator.validateCreate(type, apiRequestBodyAsJson);
    SelfAccountTemplateData fromAccount = (SelfAccountTemplateData) params.get("fromAccount");
    if (fromAccount != null && fromAccount.getAccountId() != null) {
      this.selfServiceOwnershipGuard.validateTransferSourceOwnership(
          fromAccount.getAccountId().toString(), fromAccount.getAccountType());
    }

    CommandProcessingResult result =
        transferWritePlatformService.createTransfer(type, apiRequestBodyAsJson, httpRequest);
    return toApiJsonSerializer.serialize(result);
  }

  // =====================================================================
  //  ENDPOINTS PARA CONSULTA DE DETALLE DE TRANSACCIÓN
  // =====================================================================

  @POST
  @Path("/{accountId}/details")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Retrieve Transaction Details",
      description =
          "Queries details of a specific transaction by account ID and transaction/reference ID")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "OK",
        content = @Content(schema = @Schema(implementation = String.class))),
    @ApiResponse(
        responseCode = "400",
        description = "Missing or invalid request body, or missing or blank txnId")
  })
  public String retrieveTransactionDetails(
      @PathParam("accountId") final Long accountId, final String apiRequestBodyAsJson) {

    final TransactionDetailsRequest request =
        this.dataValidator.validateTransactionDetails(apiRequestBodyAsJson);

    Map<String, Object> details =
        this.selfAccountTransferReadService.retrieveTransactionDetails(
            accountId, request.txnId(), request.transferType());

    return this.toApiJsonSerializer.serialize(details);
  }

  @GET
  @Path("/{accountId}/details/{txnId}")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Retrieve Transaction Details via GET",
      description =
          "Queries details of a specific transaction passing account ID, transaction ID, and"
              + " transferType as query param")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "OK",
        content = @Content(schema = @Schema(implementation = String.class))),
    @ApiResponse(responseCode = "400", description = "Blank txnId")
  })
  public String retrieveTransactionDetailsGet(
      @PathParam("accountId") final Long accountId,
      @PathParam("txnId") final String txnId,
      @DefaultValue("SAME_BANK") @QueryParam("transferType") final String transferType) {

    this.dataValidator.validateTransactionId(txnId);

    Map<String, Object> details =
        this.selfAccountTransferReadService.retrieveTransactionDetails(
            accountId, txnId, this.dataValidator.resolveTransferType(transferType));

    return this.toApiJsonSerializer.serialize(details);
  }

  /** Parses a request body; an empty body is rejected with a 400 because Gson returns null. */
  private static <T> T parseBody(final String apiRequestBodyAsJson, final Class<T> type) {
    final T request = new Gson().fromJson(apiRequestBodyAsJson, type);
    if (request == null) {
      throw new InvalidJsonException();
    }
    return request;
  }
}
