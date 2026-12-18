/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
import org.apache.fineract.infrastructure.core.exception.InvalidJsonException;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.serialization.DefaultToApiJsonSerializer;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.selfservice.account.service.SelfAccountTransferWritePlatformService;
import org.apache.fineract.selfservice.account.service.SelfServiceSinpeEnrollmentWritePlatformService;
import org.apache.fineract.useradministration.domain.AppUser;
import org.springframework.stereotype.Component;

/**
 * Back-office staff API for inspecting and reconciling SINPE transfers and subscription operations
 * whose external gateway outcome is uncertain.
 */
@Path("/v1/selfservice/sinpe/reconciliation")
@Component
@Tag(
    name = "SINPE Reconciliation",
    description =
        "Back-office endpoints to list and reconcile SINPE transfers and subscription operations"
            + " awaiting reconciliation.")
@RequiredArgsConstructor
public class SinpeReconciliationApiResource {

  private static final String ENTITY_NAME = "SINPERECONCILIATION";

  private final PlatformSecurityContext context;
  private final SelfAccountTransferWritePlatformService transferWritePlatformService;
  private final SelfServiceSinpeEnrollmentWritePlatformService subscriptionWritePlatformService;
  private final DefaultToApiJsonSerializer<Object> toApiJsonSerializer;

  @GET
  @Path("/transfers")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "List pending SINPE transfers for reconciliation",
      description =
          "Returns SINPE transfers in DISPATCHING, PENDING_RECONCILIATION, or RECONCILING state"
              + " together with candidate local ledger debit transaction references.")
  public String listPendingTransfers() {
    context.authenticatedUser().validateHasReadPermission(ENTITY_NAME);
    List<Map<String, Object>> pending =
        transferWritePlatformService.retrievePendingSinpeTransfersForReconciliation();
    return toApiJsonSerializer.serialize((Object) pending);
  }

  @POST
  @Path("/transfers/{clientReference}/reconcile")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Reconcile a SINPE transfer",
      description =
          "When gatewaySucceeded is omitted, looks up the provided gatewayReferenceNumber against"
              + " GET /transfer/data/{referenceNumber}. When gatewaySucceeded is provided, applies"
              + " staff-confirmed outcome with required audit notes.")
  public String reconcileTransfer(
      @PathParam("clientReference") final String clientReference,
      final String apiRequestBodyAsJson) {
    AppUser staffUser = context.authenticatedUser();
    staffUser.validateHasUpdatePermission(ENTITY_NAME);

    JsonObject body = parseJsonObject(apiRequestBodyAsJson);
    Boolean gatewaySucceeded = optionalBoolean(body, "gatewaySucceeded");
    String gatewayReferenceNumber = optionalString(body, "gatewayReferenceNumber");
    String gatewayResponseJson = optionalJsonStringOrElement(body, "gatewayResponseJson");
    String notes = optionalString(body, "notes");

    final Object result;
    if (gatewaySucceeded == null) {
      result =
          transferWritePlatformService.reconcileSinpeTransfer(
              clientReference, gatewayReferenceNumber, staffUser.getId(), notes);
    } else {
      result =
          transferWritePlatformService.reconcileSinpeTransferOutcome(
              clientReference,
              gatewaySucceeded,
              gatewayReferenceNumber,
              gatewayResponseJson,
              staffUser.getId(),
              notes);
    }
    return toApiJsonSerializer.serialize(result);
  }

  @GET
  @Path("/subscriptions")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "List pending SINPE subscription operations for reconciliation",
      description =
          "Returns SINPE subscription CREATE, EDIT, and DELETE operations awaiting or undergoing"
              + " reconciliation.")
  public String listPendingSubscriptions() {
    context.authenticatedUser().validateHasReadPermission(ENTITY_NAME);
    List<Map<String, Object>> pending =
        subscriptionWritePlatformService.retrievePendingSubscriptionOperationsForReconciliation();
    return toApiJsonSerializer.serialize((Object) pending);
  }

  @POST
  @Path("/subscriptions/{operationReference}/reconcile")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Reconcile a SINPE subscription operation",
      description =
          "Supports non-mutating gateway verification via verifyWithGateway=true or explicit"
              + " staff-confirmed resolution via gatewaySucceeded + notes.")
  public String reconcileSubscription(
      @PathParam("operationReference") final String operationReference,
      final String apiRequestBodyAsJson) {
    AppUser staffUser = context.authenticatedUser();
    staffUser.validateHasUpdatePermission(ENTITY_NAME);

    JsonObject body = parseJsonObject(apiRequestBodyAsJson);
    Boolean verifyWithGateway = optionalBoolean(body, "verifyWithGateway");
    Boolean gatewaySucceeded = optionalBoolean(body, "gatewaySucceeded");
    String notes = optionalString(body, "notes");

    final CommandProcessingResult result;
    if (Boolean.TRUE.equals(verifyWithGateway) && gatewaySucceeded == null) {
      result =
          subscriptionWritePlatformService.verifyAndReconcileSubscriptionOperation(
              operationReference, staffUser.getId(), notes);
    } else if (gatewaySucceeded != null) {
      result =
          subscriptionWritePlatformService.reconcileSubscriptionOperation(
              operationReference, gatewaySucceeded, staffUser.getId(), notes);
    } else {
      throw new PlatformApiDataValidationException(
          List.of(
              ApiParameterError.parameterError(
                  "validation.msg.sinpe.reconcile.outcome.required",
                  "Either `gatewaySucceeded` or `verifyWithGateway=true` must be supplied.",
                  "gatewaySucceeded")));
    }
    return toApiJsonSerializer.serialize(result);
  }

  private static JsonObject parseJsonObject(String apiRequestBodyAsJson) {
    if (StringUtils.isBlank(apiRequestBodyAsJson)) {
      throw new InvalidJsonException();
    }
    try {
      JsonElement element = JsonParser.parseString(apiRequestBodyAsJson);
      if (element == null || !element.isJsonObject()) {
        throw new InvalidJsonException();
      }
      return element.getAsJsonObject();
    } catch (RuntimeException e) {
      if (e instanceof InvalidJsonException invalidJson) {
        throw invalidJson;
      }
      throw new InvalidJsonException(e);
    }
  }

  private static String optionalString(JsonObject body, String field) {
    if (!body.has(field) || body.get(field).isJsonNull()) {
      return null;
    }
    JsonElement element = body.get(field);
    if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
      throw new InvalidJsonException();
    }
    return element.getAsString();
  }

  private static Boolean optionalBoolean(JsonObject body, String field) {
    if (!body.has(field) || body.get(field).isJsonNull()) {
      return null;
    }
    JsonElement element = body.get(field);
    if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
      throw new InvalidJsonException();
    }
    return element.getAsBoolean();
  }

  private static String optionalJsonStringOrElement(JsonObject body, String field) {
    if (!body.has(field) || body.get(field).isJsonNull()) {
      return null;
    }
    JsonElement element = body.get(field);
    if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
      return element.getAsString();
    }
    return element.toString();
  }
}
