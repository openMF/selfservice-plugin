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
package org.apache.fineract.selfservice.shareaccounts.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.UriInfo;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.infrastructure.core.api.ApiRequestParameterHelper;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
import org.apache.fineract.infrastructure.core.exception.InvalidJsonException;
import org.apache.fineract.infrastructure.core.serialization.ApiRequestJsonSerializationSettings;
import org.apache.fineract.infrastructure.core.serialization.DefaultToApiJsonSerializer;
import org.apache.fineract.portfolio.accounts.api.AccountsApiResource;
import org.apache.fineract.portfolio.accounts.constants.ShareAccountApiConstants;
import org.apache.fineract.portfolio.accounts.data.AccountData;
import org.apache.fineract.portfolio.accounts.data.request.AccountRequest;
import org.apache.fineract.portfolio.charge.data.ChargeData;
import org.apache.fineract.portfolio.charge.service.ChargeReadService;
import org.apache.fineract.portfolio.products.data.ProductData;
import org.apache.fineract.portfolio.products.service.ShareProductReadPlatformService;
import org.apache.fineract.portfolio.shareaccounts.data.ShareAccountData;
import org.apache.fineract.portfolio.shareaccounts.service.ShareAccountReadPlatformService;
import org.apache.fineract.portfolio.shareproducts.data.ShareProductData;
import org.apache.fineract.selfservice.products.service.SelfShareProductAvailability;
import org.apache.fineract.selfservice.security.guard.SelfServiceOwnershipGuard;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.shareaccounts.data.SelfShareAccountsDataValidator;
import org.springframework.stereotype.Component;

@Path("/v1/self/shareaccounts")
@Component
@Tag(name = "Self Share Accounts", description = "")
@RequiredArgsConstructor
public class SelfShareAccountsApiResource {

  private final PlatformSelfServiceSecurityContext context;
  private final AccountsApiResource accountsApiResource;
  private final ShareAccountReadPlatformService readPlatformService;
  private final ApiRequestParameterHelper apiRequestParameterHelper;
  private final DefaultToApiJsonSerializer<AccountData> toApiJsonSerializer;
  private final SelfServiceOwnershipGuard selfServiceOwnershipGuard;
  private final SelfShareAccountsDataValidator selfShareAccountsDataValidator;
  private final ShareProductReadPlatformService shareProductReadPlatformService;
  private final ChargeReadService chargeReadPlatformService;
  private final SelfShareProductAvailability shareProductAvailability;

  @GET
  @Path("template")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Retrieve Share Account Template",
      description =
          "This is a convenience resource. It can be useful when building maintenance user"
              + " interface screens for client applications. The template data returned consists of"
              + " any or all of:\n"
              + "Field Defaults\n"
              + "\n"
              + "Allowed Value Lists\n"
              + "\n"
              + "\n"
              + "Arguments\n"
              + "\n"
              + "clientId:Integer mandatory\n"
              + "productId:Integer optionalIf entered, productId, productName and selectedProduct"
              + " fields are returned.\n"
              + "Example Requests:\n"
              + "\n"
              + "self/shareaccounts/template?clientId=14\n"
              + "\n"
              + "self/shareaccounts/template?clientId=14&productId=3\n")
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
                                    SelfShareAccountsApiResourceSwagger
                                        .GetShareAccountsClientIdProductIdResponse.class))))
  })
  public String template(
      @QueryParam("clientId") @Parameter(name = "clientId") final Long clientId,
      @QueryParam("productId") @Parameter(name = "productId") final Long productId,
      @Context final UriInfo uriInfo) {

    validateAppuserClientsMapping(clientId);

    // Offer only the share products the self-service catalogue lists (see
    // SelfShareProductsApiResource): not closed and already started on the business date.
    Collection<ProductData> productOptions = new ArrayList<ProductData>();
    if (productId != null) {
      requireActiveProduct(productId);
      final boolean includeTemplate = true;
      productOptions.add(shareProductReadPlatformService.retrieveOne(productId, includeTemplate));
    } else {
      final Set<Long> activeIds = shareProductAvailability.retrieveActiveShareProductIds();
      for (final ProductData product : shareProductReadPlatformService.retrieveAllForLookup()) {
        if (activeIds.contains(((ShareProductData) product).getId())) {
          productOptions.add(product);
        }
      }
    }

    String clientName = null;

    final Collection<ChargeData> chargeOptions =
        chargeReadPlatformService.retrieveSharesApplicableCharges();
    final ShareAccountData accountData =
        new ShareAccountData(clientId, clientName, productOptions, chargeOptions);

    return toApiJsonSerializer.serialize(accountData);
  }

  @POST
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Submit new share application",
      description =
          "Mandatory fields:\n"
              + "\n"
              + "clientId, productId, submittedDate, savingsAccountId, requestedShares,"
              + " applicationDate\n"
              + "\n"
              + "\n"
              + "Optional Fields\n"
              + "\n"
              + "accountNo, externalId\n"
              + "\n"
              + "\n"
              + "Inherited from Product (if not provided)\n"
              + "\n"
              + "minimumActivePeriod, minimumActivePeriodFrequencyType, lockinPeriodFrequency,"
              + " lockinPeriodFrequencyType.")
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
                                    SelfShareAccountsApiResourceSwagger
                                        .PostNewShareApplicationResponse.class))))
  })
  public CommandProcessingResult createAccount(final AccountRequest apiRequestBodyAsJson) {
    if (apiRequestBodyAsJson == null) {
      throw new InvalidJsonException();
    }
    // Validate the same JSON that AccountsApiResource builds from the request, not the Lombok
    // toString() of the request object.
    HashMap<String, Object> attr =
        selfShareAccountsDataValidator.validateShareAccountApplication(
            toApiJsonSerializer.serialize(apiRequestBodyAsJson));
    final Long clientId = (Long) attr.get(ShareAccountApiConstants.clientid_paramname);
    validateAppuserClientsMapping(clientId);
    final Long savingsAccountId =
        attr.containsKey(ShareAccountApiConstants.savingsaccountid_paramname)
            ? (Long) attr.get(ShareAccountApiConstants.savingsaccountid_paramname)
            : apiRequestBodyAsJson.getSavingsAccountId();
    validateAppuserSavingsAccountMapping(savingsAccountId);
    requireActiveProduct(apiRequestBodyAsJson.getProductId());
    String accountType = ShareAccountApiConstants.shareEntityType;
    return accountsApiResource.createAccount(accountType, apiRequestBodyAsJson);
  }

  @GET
  @Path("{accountId}")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Retrieve a share application/account",
      description = "\n" + "\n" + "\n" + "Example Requests:\n" + "\n" + "self/shareaccounts/12\n")
  public String retrieveShareAccount(
      @PathParam("accountId") final Long accountId, @Context final UriInfo uriInfo) {
    validateAppuserShareAccountMapping(accountId);
    final boolean includeTemplate = false;
    AccountData accountData = readPlatformService.retrieveOne(accountId, includeTemplate);
    final ApiRequestJsonSerializationSettings settings =
        apiRequestParameterHelper.process(uriInfo.getQueryParameters());
    return toApiJsonSerializer.serialize(
        settings, accountData, readPlatformService.getResponseDataParams());
  }

  private void validateAppuserShareAccountMapping(final Long accountId) {
    this.selfServiceOwnershipGuard.validateShareOwnership(accountId);
  }

  private void requireActiveProduct(final Long productId) {
    // A missing productId is left to Fineract, which reports it as a validation error.
    if (productId != null && !shareProductAvailability.isActive(productId)) {
      throw new NotFoundException("Share product not found or inactive");
    }
  }

  private void validateAppuserClientsMapping(final Long clientId) {
    this.selfServiceOwnershipGuard.validateClientOwnership(clientId);
  }

  private void validateAppuserSavingsAccountMapping(final Long savingsAccountId) {
    this.selfServiceOwnershipGuard.validateSavingsOwnership(savingsAccountId);
  }
}
