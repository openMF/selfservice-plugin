/**
 * Licensed to the Apache Software Foundation (ASF) under one or more contributor license
 * agreements. See the NOTICE file distributed with this work for additional information regarding
 * copyright ownership. The ASF licenses this file to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance with the License. You may obtain a
 * copy of the License at
 *
 * <p>http://www.apache.org/licenses/LICENSE-2.0
 *
 * <p>Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either
 * express or implied. See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.fineract.selfservice.client.api;

import static org.apache.fineract.infrastructure.contentstore.processor.DataUrlDecoderContentProcessor.DATA_URL_DECODE_RESULT_CONTENT_TYPE;
import static org.apache.fineract.infrastructure.contentstore.processor.DataUrlEncoderContentProcessor.DATA_URL_ENCODE_PARAM_CONTENT_TYPE;
import static org.apache.fineract.infrastructure.contentstore.processor.DataUrlEncoderContentProcessor.DATA_URL_ENCODE_PARAM_ENCODING;
import static org.apache.fineract.infrastructure.contentstore.processor.ImageResizeContentProcessor.IMAGE_RESIZE_PARAM_FORMAT;
import static org.apache.fineract.infrastructure.contentstore.processor.ImageResizeContentProcessor.IMAGE_RESIZE_PARAM_MAX_HEIGHT;
import static org.apache.fineract.infrastructure.contentstore.processor.ImageResizeContentProcessor.IMAGE_RESIZE_PARAM_MAX_WIDTH;
import static org.apache.fineract.infrastructure.contentstore.processor.SizeContentProcessor.SIZE_RESULT_VALUE;
import static org.springframework.http.MediaType.TEXT_PLAIN_VALUE;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.contentstore.detector.ContentDetectorContext;
import org.apache.fineract.infrastructure.contentstore.detector.ContentDetectorManager;
import org.apache.fineract.infrastructure.contentstore.exception.ContentDetectorException;
import org.apache.fineract.infrastructure.contentstore.processor.Base64DecoderContentProcessor;
import org.apache.fineract.infrastructure.contentstore.processor.Base64EncoderContentProcessor;
import org.apache.fineract.infrastructure.contentstore.processor.ContentProcessor;
import org.apache.fineract.infrastructure.contentstore.processor.ContentProcessorContext;
import org.apache.fineract.infrastructure.contentstore.processor.DataUrlDecoderContentProcessor;
import org.apache.fineract.infrastructure.contentstore.processor.DataUrlEncoderContentProcessor;
import org.apache.fineract.infrastructure.contentstore.processor.ImageResizeContentProcessor;
import org.apache.fineract.infrastructure.contentstore.processor.SizeContentProcessor;
import org.apache.fineract.infrastructure.core.api.ApiRequestParameterHelper;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.data.DataValidatorBuilder;
import org.apache.fineract.infrastructure.core.data.UploadRequest;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.serialization.ApiRequestJsonSerializationSettings;
import org.apache.fineract.infrastructure.core.serialization.DefaultToApiJsonSerializer;
import org.apache.fineract.infrastructure.core.serialization.ToApiJsonSerializer;
import org.apache.fineract.infrastructure.core.service.Page;
import org.apache.fineract.infrastructure.core.service.SearchParameters;
import org.apache.fineract.infrastructure.documentmanagement.data.ImageCreateRequest;
import org.apache.fineract.infrastructure.documentmanagement.data.ImageCreateResponse;
import org.apache.fineract.infrastructure.documentmanagement.data.ImageDeleteRequest;
import org.apache.fineract.infrastructure.documentmanagement.data.ImageDeleteResponse;
import org.apache.fineract.infrastructure.documentmanagement.service.ImageReadPlatformService;
import org.apache.fineract.infrastructure.documentmanagement.service.ImageWritePlatformService;
import org.apache.fineract.portfolio.accountdetails.data.AccountSummaryCollectionData;
import org.apache.fineract.portfolio.accountdetails.service.AccountDetailsReadPlatformService;
import org.apache.fineract.portfolio.client.api.ClientApiConstants;
import org.apache.fineract.portfolio.client.data.ClientChargeData;
import org.apache.fineract.portfolio.client.data.ClientData;
import org.apache.fineract.portfolio.client.data.ClientTransactionData;
import org.apache.fineract.portfolio.client.service.ClientChargeReadPlatformService;
import org.apache.fineract.portfolio.client.service.ClientTransactionReadPlatformService;
import org.apache.fineract.portfolio.loanaccount.guarantor.data.ObligeeData;
import org.apache.fineract.portfolio.loanaccount.guarantor.service.GuarantorReadPlatformService;
import org.apache.fineract.selfservice.activity.domain.ActivityOutcome;
import org.apache.fineract.selfservice.activity.domain.ActivityType;
import org.apache.fineract.selfservice.activity.service.ActivityLogService;
import org.apache.fineract.selfservice.client.data.SelfClientDataValidator;
import org.apache.fineract.selfservice.client.service.SelfServiceClientReadPlatformService;
import org.apache.fineract.selfservice.client.service.SelfServiceSearchParameters;
import org.apache.fineract.selfservice.config.SelfServiceModuleIsEnabledCondition;
import org.apache.fineract.selfservice.security.guard.SelfServiceOwnershipGuard;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.util.StreamResponseUtil;
import org.glassfish.jersey.media.multipart.FormDataBodyPart;
import org.glassfish.jersey.media.multipart.FormDataContentDisposition;
import org.glassfish.jersey.media.multipart.FormDataParam;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

@Path("/v1/self/clients")
@Component
@Tag(name = "Self Client", description = "")
@RequiredArgsConstructor
@Conditional(SelfServiceModuleIsEnabledCondition.class)
public class SelfClientsApiResource {

  /** Image entity type for clients, as in Fineract's {@code /{entity}/{entityId}/images} path. */
  static final String CLIENT_IMAGE_ENTITY_TYPE = "clients";

  private static final Pattern RESIZABLE_IMAGE_FORMATS =
      Pattern.compile("^(gif|jpg|jpeg|png)$", Pattern.CASE_INSENSITIVE);

  private final PlatformSelfServiceSecurityContext context;
  private final SelfServiceClientReadPlatformService selfServiceClientReadPlatformService;
  private final AccountDetailsReadPlatformService accountDetailsReadPlatformService;
  private final ClientChargeReadPlatformService clientChargeReadPlatformService;
  private final ClientTransactionReadPlatformService clientTransactionReadPlatformService;
  private final GuarantorReadPlatformService guarantorReadPlatformService;
  private final ToApiJsonSerializer<ClientData> clientSerializer;
  private final ToApiJsonSerializer<AccountSummaryCollectionData> accountSummarySerializer;
  private final DefaultToApiJsonSerializer<ClientChargeData> clientChargeSerializer;
  private final DefaultToApiJsonSerializer<ClientTransactionData> clientTransactionSerializer;
  private final DefaultToApiJsonSerializer<ObligeeData> obligeeSerializer;
  private final ApiRequestParameterHelper apiRequestParameterHelper;
  private final SelfServiceOwnershipGuard selfServiceOwnershipGuard;
  private final SelfClientDataValidator dataValidator;
  private final ImageReadPlatformService imageReadPlatformService;
  private final ImageWritePlatformService imageWritePlatformService;
  private final ImageResizeContentProcessor imageResizeContentProcessor;
  private final Base64EncoderContentProcessor base64EncoderContentProcessor;
  private final Base64DecoderContentProcessor base64DecoderContentProcessor;
  private final DataUrlEncoderContentProcessor dataUrlEncoderContentProcessor;
  private final DataUrlDecoderContentProcessor dataUrlDecoderContentProcessor;
  private final SizeContentProcessor sizeContentProcessor;
  private final ContentDetectorManager contentDetectorManager;
  private final ActivityLogService activityLogService;

  @GET
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "List Clients associated to the user",
      description =
          "The list capability of clients can support pagination and sorting.\n\n"
              + "Example Requests:\n"
              + "\n"
              + "self/clients\n"
              + "\n"
              + "self/clients?fields=displayName,officeName\n"
              + "\n"
              + "self/clients?offset=10&limit=50\n"
              + "\n"
              + "self/clients?orderBy=displayName&sortOrder=DESC")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              schema =
                  @Schema(
                      implementation = SelfClientsApiResourceSwagger.GetSelfClientsResponse.class)))
  public String retrieveAll(
      @Context final UriInfo uriInfo,
      @QueryParam("displayName") @Parameter(description = "displayName") final String displayName,
      @QueryParam("firstName") @Parameter(description = "firstName") final String firstname,
      @QueryParam("lastName") @Parameter(description = "lastName") final String lastname,
      @QueryParam("offset") @Parameter(description = "offset") final Integer offset,
      @QueryParam("status") @Parameter(description = "status") final String status,
      @QueryParam("limit") @Parameter(description = "limit") final Integer limit,
      @QueryParam("orderBy") @Parameter(description = "orderBy") final String orderBy,
      @QueryParam("sortOrder") @Parameter(description = "sortOrder") final String sortOrder,
      @QueryParam("legalForm") final Integer legalForm) {

    validateOffset(offset);

    final SelfServiceSearchParameters searchParameters =
        SelfServiceSearchParameters.builder()
            .isSelfUser(true)
            .name(displayName)
            .firstname(firstname)
            .lastname(lastname)
            .status(status)
            .legalForm(legalForm)
            .offset(offset)
            .limit(limit)
            .orderBy(orderBy)
            .sortOrder(sortOrder)
            .build();
    this.context.validateHasReadPermission(ClientApiConstants.CLIENT_RESOURCE_NAME);
    final Page<ClientData> clientData =
        selfServiceClientReadPlatformService.retrieveAll(searchParameters);
    final ApiRequestJsonSerializationSettings settings =
        apiRequestParameterHelper.process(uriInfo.getQueryParameters());
    return clientSerializer.serialize(settings, clientData);
  }

  @GET
  @Path("{clientId}")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Retrieve a Client",
      description =
          "Retrieves a Client\n\n"
              + "Example Requests:\n"
              + "\n"
              + "self/clients/1\n"
              + "\n"
              + "self/clients/1?fields=id,displayName,officeName")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              schema =
                  @Schema(
                      implementation =
                          SelfClientsApiResourceSwagger.GetSelfClientsClientIdResponse.class)))
  public String retrieveOne(
      @PathParam("clientId") @Parameter(description = "clientId") final Long clientId,
      @Context final UriInfo uriInfo) {

    this.dataValidator.validateRetrieveOne(uriInfo);
    validateAppuserClientsMapping(clientId);
    this.context.validateHasReadPermission(ClientApiConstants.CLIENT_RESOURCE_NAME);

    final ClientData clientData = selfServiceClientReadPlatformService.retrieveOne(clientId);
    final ApiRequestJsonSerializationSettings settings =
        apiRequestParameterHelper.process(uriInfo.getQueryParameters());
    return clientSerializer.serialize(settings, clientData);
  }

  @GET
  @Path("{clientId}/accounts")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Retrieve client accounts overview",
      description =
          "An example of how a loan portfolio summary can be provided. This is requested in a"
              + " specific use case of the community application.\n"
              + "It is quite reasonable to add resources like this to simplify User Interface"
              + " development.\n"
              + "\n"
              + "Example Requests:\n"
              + "\n"
              + "self/clients/1/accounts\n"
              + "\n"
              + "\n"
              + "self/clients/1/accounts?fields=loanAccounts,savingsAccounts")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              schema =
                  @Schema(
                      implementation =
                          SelfClientsApiResourceSwagger.GetSelfClientsClientIdAccountsResponse
                              .class)))
  public String retrieveAssociatedAccounts(
      @PathParam("clientId") @Parameter(description = "clientId") final Long clientId,
      @Context final UriInfo uriInfo) {

    validateAppuserClientsMapping(clientId);
    this.context.validateHasReadPermission(ClientApiConstants.CLIENT_RESOURCE_NAME);

    final AccountSummaryCollectionData accounts =
        accountDetailsReadPlatformService.retrieveClientAccountDetails(clientId);
    final ApiRequestJsonSerializationSettings settings =
        apiRequestParameterHelper.process(uriInfo.getQueryParameters());
    return accountSummarySerializer.serialize(
        settings, accounts, ClientApiConstants.CLIENT_ACCOUNTS_DATA_PARAMETERS);
  }

  @GET
  @Path("{clientId}/images")
  @Consumes({MediaType.TEXT_PLAIN, MediaType.TEXT_HTML, MediaType.APPLICATION_JSON})
  @Produces({MediaType.TEXT_PLAIN})
  @Operation(
      summary = "Retrieve Client Image",
      description =
          "Optional arguments are identical to those of Get Image associated with an Entity (Binary"
              + " file)\n"
              + "\n"
              + "Example Requests:\n"
              + "\n"
              + "self/clients/1/images")
  @ApiResponse(responseCode = "200", description = "OK")
  public Response retrieveImage(
      @PathParam("clientId") @Parameter(description = "clientId") final Long clientId,
      @QueryParam("maxWidth") @Parameter(example = "maxWidth") final Integer maxWidth,
      @QueryParam("maxHeight") @Parameter(example = "maxHeight") final Integer maxHeight,
      @QueryParam("output") @Parameter(example = "output") final String output) {

    validateAppuserClientsMapping(clientId);
    this.context.validateHasReadPermission("CLIENTIMAGE");
    validateImageDimensions(maxWidth, maxHeight);

    final var content = imageReadPlatformService.retrieveImage(CLIENT_IMAGE_ENTITY_TYPE, clientId);

    final ContentDetectorContext detectorCtx =
        StringUtils.isNotBlank(content.getFileName()) ? detectSafely(content.getFileName()) : null;
    final String format =
        firstNonBlank(detectorCtx != null ? detectorCtx.getFormat() : null, content.getFormat());
    final String contentType =
        firstNonBlank(
            detectorCtx != null ? detectorCtx.getMimeType() : null,
            content.getContentType(),
            MediaType.APPLICATION_OCTET_STREAM);

    final Map<String, Object> params = new HashMap<>();
    params.put(DATA_URL_ENCODE_PARAM_CONTENT_TYPE, contentType);
    params.put(DATA_URL_ENCODE_PARAM_ENCODING, "base64");

    final boolean shouldResize =
        maxWidth != null
            && maxHeight != null
            && (format == null || RESIZABLE_IMAGE_FORMATS.matcher(format).matches());

    final ContentProcessor processor;
    if (shouldResize) {
      params.put(IMAGE_RESIZE_PARAM_MAX_WIDTH, maxWidth);
      params.put(IMAGE_RESIZE_PARAM_MAX_HEIGHT, maxHeight);
      if (format != null) {
        params.put(IMAGE_RESIZE_PARAM_FORMAT, format);
      }
      processor =
          imageResizeContentProcessor
              .then(base64EncoderContentProcessor)
              .then(dataUrlEncoderContentProcessor);
    } else {
      processor = base64EncoderContentProcessor.then(dataUrlEncoderContentProcessor);
    }

    final var ctx = processor.process(new ContentProcessorContext(content.getStream(), params));

    final var streamResponseData =
        StreamResponseUtil.StreamResponseData.builder()
            .fileName(content.getFileName())
            .type(TEXT_PLAIN_VALUE)
            .stream(ctx.getInputStream())
            .build();

    return StreamResponseUtil.ok(streamResponseData);
  }

  private static void validateImageDimensions(final Integer maxWidth, final Integer maxHeight) {
    final List<ApiParameterError> errors = new ArrayList<>();
    final DataValidatorBuilder validator = new DataValidatorBuilder(errors).resource("clientImage");
    validator.reset().parameter("maxWidth").value(maxWidth).ignoreIfNull().integerGreaterThanZero();
    validator
        .reset()
        .parameter("maxHeight")
        .value(maxHeight)
        .ignoreIfNull()
        .integerGreaterThanZero();
    if (!errors.isEmpty()) {
      throw new PlatformApiDataValidationException(errors);
    }
  }

  private ContentDetectorContext detectSafely(final String fileName) {
    if (contentDetectorManager == null) {
      return null;
    }
    try {
      return contentDetectorManager.detect(
          ContentDetectorContext.builder().fileName(fileName).build());
    } catch (ContentDetectorException e) {
      return null;
    }
  }

  private static String firstNonBlank(final String... candidates) {
    for (final String candidate : candidates) {
      if (StringUtils.isNotBlank(candidate)) {
        return candidate;
      }
    }
    return null;
  }

  @GET
  @Path("{clientId}/charges")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "List Client Charges",
      description =
          "The list capability of client charges supports pagination.\n\n"
              + "Example Requests:\n"
              + "\n"
              + "self/clients/1/charges\n\n"
              + "self/clients/1/charges?offset=0&limit=5")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              schema =
                  @Schema(
                      implementation =
                          SelfClientsApiResourceSwagger.GetSelfClientsClientIdChargesResponse
                              .class)))
  public String retrieveAllClientCharges(
      @PathParam("clientId") @Parameter(description = "clientId") final Long clientId,
      @DefaultValue(ClientApiConstants.CLIENT_CHARGE_QUERY_PARAM_STATUS_VALUE_ALL)
          @QueryParam(ClientApiConstants.CLIENT_CHARGE_QUERY_PARAM_STATUS)
          @Parameter(description = "chargeStatus")
          final String chargeStatus,
      @QueryParam("pendingPayment") @Parameter(description = "pendingPayment")
          final Boolean pendingPayment,
      @Context final UriInfo uriInfo,
      @QueryParam("limit") @Parameter(description = "limit") final Integer limit,
      @QueryParam("offset") @Parameter(description = "offset") final Integer offset) {

    validateOffset(offset);
    validateAppuserClientsMapping(clientId);
    this.context.validateHasReadPermission(ClientApiConstants.CLIENT_CHARGES_RESOURCE_NAME);

    final SearchParameters searchParameters =
        SearchParameters.builder().limit(limit).offset(offset).build();
    final Page<ClientChargeData> charges =
        clientChargeReadPlatformService.retrieveClientCharges(
            clientId, chargeStatus, pendingPayment, searchParameters);
    final ApiRequestJsonSerializationSettings settings =
        apiRequestParameterHelper.process(uriInfo.getQueryParameters());
    return clientChargeSerializer.serialize(settings, charges);
  }

  @GET
  @Path("{clientId}/charges/{chargeId}")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Retrieve a Client Charge",
      description =
          "Retrieves a Client Charge\n\n"
              + "Example Requests:\n"
              + "\n"
              + "self/clients/1/charges/1\n"
              + "\n"
              + "\n"
              + "self/clients/1/charges/1?fields=name,id")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              schema =
                  @Schema(
                      implementation =
                          SelfClientsApiResourceSwagger
                              .GetSelfClientsClientIdChargesChargeIdResponse.class)))
  public String retrieveClientCharge(
      @PathParam("clientId") @Parameter(description = "clientId") final Long clientId,
      @PathParam("chargeId") @Parameter(description = "chargeId") final Long chargeId,
      @Context final UriInfo uriInfo) {

    this.dataValidator.validateClientCharges(uriInfo);
    validateAppuserClientsMapping(clientId);
    this.context.validateHasReadPermission(ClientApiConstants.CLIENT_CHARGES_RESOURCE_NAME);

    final ClientChargeData charge =
        clientChargeReadPlatformService.retrieveClientCharge(clientId, chargeId);
    final ApiRequestJsonSerializationSettings settings =
        apiRequestParameterHelper.process(uriInfo.getQueryParameters());
    return clientChargeSerializer.serialize(settings, charge);
  }

  @GET
  @Path("{clientId}/transactions")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "List Client Transactions",
      description =
          "The list capability of client transaction can support pagination.\n\n"
              + "Example Requests:\n"
              + "\n"
              + "self/clients/189/transactions\n\n"
              + "self/clients/189/transactions?offset=10&limit=50")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              schema =
                  @Schema(
                      implementation =
                          SelfClientsApiResourceSwagger.GetSelfClientsClientIdTransactionsResponse
                              .class)))
  public String retrieveAllClientTransactions(
      @PathParam("clientId") @Parameter(description = "clientId") final Long clientId,
      @Context final UriInfo uriInfo,
      @QueryParam("offset") @Parameter(description = "offset") final Integer offset,
      @QueryParam("limit") @Parameter(description = "limit") final Integer limit) {

    validateOffset(offset);
    validateAppuserClientsMapping(clientId);
    this.context.validateHasReadPermission(ClientApiConstants.CLIENT_CHARGES_RESOURCE_NAME);

    final SearchParameters searchParameters =
        SearchParameters.builder().limit(limit).offset(offset).build();
    final Page<ClientTransactionData> clientTransactions =
        clientTransactionReadPlatformService.retrieveAllTransactions(clientId, searchParameters);
    final ApiRequestJsonSerializationSettings settings =
        apiRequestParameterHelper.process(uriInfo.getQueryParameters());
    return clientTransactionSerializer.serialize(settings, clientTransactions);
  }

  @GET
  @Path("{clientId}/transactions/{transactionId}")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Retrieve a Client Transaction",
      description =
          "Retrieves a Client Transaction"
              + "Example Requests:\n"
              + "\n"
              + "self/clients/1/transactions/1\n"
              + "\n"
              + "\n"
              + "self/clients/1/transactions/1?fields=id,officeName")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              schema =
                  @Schema(
                      implementation =
                          SelfClientsApiResourceSwagger
                              .GetSelfClientsClientIdTransactionsTransactionIdResponse.class)))
  public String retrieveClientTransaction(
      @PathParam("clientId") @Parameter(description = "clientId") final Long clientId,
      @PathParam("transactionId") @Parameter(description = "transactionId")
          final Long transactionId,
      @Context final UriInfo uriInfo) {

    validateAppuserClientsMapping(clientId);
    this.context.validateHasReadPermission(ClientApiConstants.CLIENT_CHARGES_RESOURCE_NAME);

    final ClientTransactionData clientTransaction =
        clientTransactionReadPlatformService.retrieveTransaction(clientId, transactionId);
    final ApiRequestJsonSerializationSettings settings =
        apiRequestParameterHelper.process(uriInfo.getQueryParameters());
    return clientTransactionSerializer.serialize(settings, clientTransaction);
  }

  private void validateAppuserClientsMapping(final Long clientId) {
    this.selfServiceOwnershipGuard.validateClientOwnership(clientId);
  }

  private void validateOffset(final Integer offset) {
    final List<ApiParameterError> errors = new ArrayList<>();
    new DataValidatorBuilder(errors)
        .resource("client")
        .parameter("offset")
        .value(offset)
        .ignoreIfNull()
        .integerZeroOrGreater();
    if (!errors.isEmpty()) {
      throw new PlatformApiDataValidationException(errors);
    }
  }

  @POST
  @Path("{clientId}/images")
  @Consumes({MediaType.MULTIPART_FORM_DATA})
  @Produces({MediaType.APPLICATION_JSON})
  @RequestBody(
      description = "Add new client image",
      content = {
        @Content(
            mediaType = MediaType.MULTIPART_FORM_DATA,
            schema = @Schema(implementation = UploadRequest.class))
      })
  public ImageCreateResponse addNewClientImage(
      @PathParam("clientId") final Long clientId,
      @HeaderParam("Content-Length") final Long fileSize,
      @FormDataParam("file") final InputStream is,
      @FormDataParam("file") final FormDataContentDisposition fileDetails,
      @FormDataParam("file") final FormDataBodyPart filePart) {

    validateAppuserClientsMapping(clientId);

    // A multipart request without a "file" part arrives here with all three null.
    if (fileDetails == null || filePart == null || is == null) {
      final List<ApiParameterError> errors = new ArrayList<>();
      new DataValidatorBuilder(errors)
          .resource("clientImage")
          .reset()
          .parameter("file")
          .value(null)
          .notNull();
      throw new PlatformApiDataValidationException(errors);
    }

    this.context.validateHasCreatePermission("CLIENTIMAGE");

    final ImageCreateResponse created =
        this.imageWritePlatformService.createImage(
            ImageCreateRequest.builder()
                .entityId(clientId)
                .entityType(CLIENT_IMAGE_ENTITY_TYPE)
                .fileName(fileDetails.getFileName())
                .size(fileSize)
                .type(filePart.getMediaType().toString())
                .stream(is)
                .build());
    recordProfileImage(ActivityType.PROFILE_IMAGE_CHANGED, clientId);
    return created;
  }

  @POST
  @Path("{clientId}/images")
  @Consumes({MediaType.TEXT_PLAIN, MediaType.TEXT_HTML, MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  public ImageCreateResponse addNewClientImage(
      @PathParam("clientId") final Long clientId, final InputStream body) {
    validateAppuserClientsMapping(clientId);

    final var ctx =
        dataUrlDecoderContentProcessor
            .then(base64DecoderContentProcessor)
            .then(sizeContentProcessor)
            .process(body);

    final String contentType = ctx.getResult(DATA_URL_DECODE_RESULT_CONTENT_TYPE, String.class);
    Long size = ctx.getResult(SIZE_RESULT_VALUE, Long.class);

    this.context.validateHasCreatePermission("CLIENTIMAGE");

    final ImageCreateResponse created =
        this.imageWritePlatformService.createImage(
            ImageCreateRequest.builder()
                .entityId(clientId)
                .entityType(CLIENT_IMAGE_ENTITY_TYPE)
                .fileName(UUID.randomUUID().toString() + ".jpg")
                .size(size)
                .type(contentType)
                .stream(ctx.getInputStream())
                .build());
    recordProfileImage(ActivityType.PROFILE_IMAGE_CHANGED, clientId);
    return created;
  }

  @DELETE
  @Path("{clientId}/images")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  public ImageDeleteResponse deleteClientImage(@PathParam("clientId") final Long clientId) {
    validateAppuserClientsMapping(clientId);

    this.context.validateHasDeletePermission("CLIENTIMAGE");

    final ImageDeleteResponse deleted =
        this.imageWritePlatformService.deleteImage(
            ImageDeleteRequest.builder()
                .entityId(clientId)
                .entityType(CLIENT_IMAGE_ENTITY_TYPE)
                .build());
    recordProfileImage(ActivityType.PROFILE_IMAGE_REMOVED, clientId);
    return deleted;
  }

  /** The history line for a profile picture change; it never affects the upload itself. */
  private void recordProfileImage(final ActivityType type, final Long clientId) {
    try {
      this.activityLogService.record(
          type,
          ActivityOutcome.SUCCESS,
          this.context.authenticatedSelfServiceUser().getId(),
          clientId,
          null);
    } catch (RuntimeException e) {
      // The picture is already saved: the history must never turn that into an error.
    }
  }

  @GET
  @Path("{clientId}/obligeedetails")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  public String retrieveObligeeDetails(
      @PathParam("clientId") final Long clientId, @Context final UriInfo uriInfo) {

    validateAppuserClientsMapping(clientId);
    this.context.validateHasReadPermission(ClientApiConstants.CLIENT_RESOURCE_NAME);

    final List<ObligeeData> obligeeList =
        guarantorReadPlatformService.retrieveObligeeDetails(clientId);
    final ApiRequestJsonSerializationSettings settings =
        apiRequestParameterHelper.process(uriInfo.getQueryParameters());
    return obligeeSerializer.serialize(settings, obligeeList);
  }
}
