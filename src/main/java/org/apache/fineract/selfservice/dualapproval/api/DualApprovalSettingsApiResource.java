/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.dualapproval.api;

import com.google.gson.Gson;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.commands.domain.CommandWrapper;
import org.apache.fineract.commands.service.PortfolioCommandSourceWritePlatformService;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
import org.apache.fineract.infrastructure.core.serialization.DefaultToApiJsonSerializer;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.selfservice.commands.service.CommandWrapperBuilderSelfService;
import org.apache.fineract.selfservice.dualapproval.service.DualApprovalSettingsService;
import org.springframework.stereotype.Component;

/**
 * Back-office API to set up dual approval for an ENTITY client (MX-504). Reads check {@code
 * READ_SSSIGNATORY} / {@code READ_SSAPPROVALTHRESHOLD}; writes go through the command pipeline,
 * which checks {@code <ACTION>_SSSIGNATORY} / {@code <ACTION>_SSAPPROVALTHRESHOLD} and applies
 * maker-checker when the tenant enables it.
 */
@Path("/v1/dualapproval/clients/{clientId}")
@Component
@Tag(
    name = "Dual Approval Settings",
    description = "Signatories and approval thresholds of ENTITY clients (back office)")
@RequiredArgsConstructor
public class DualApprovalSettingsApiResource {

  private final PlatformSecurityContext context;
  private final DualApprovalSettingsService dualApprovalSettingsService;
  private final PortfolioCommandSourceWritePlatformService commandsSourceWritePlatformService;
  private final DefaultToApiJsonSerializer<CommandProcessingResult> toApiJsonSerializer;
  private final Gson gson = new Gson();

  @GET
  @Path("/signatories")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "List signatories",
      description = "Active and revoked signatories of the client.")
  public String retrieveSignatories(
      @PathParam("clientId") @Parameter(description = "clientId") final Long clientId) {
    context.authenticatedUser().validateHasReadPermission("SSSIGNATORY");
    return toJson(dualApprovalSettingsService.retrieveSignatories(clientId));
  }

  @POST
  @Path("/signatories")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Add a signatory",
      description = "Body {\"appUserId\": 12}: a self-service user who may approve transfers.")
  public String createSignatory(
      @PathParam("clientId") @Parameter(description = "clientId") final Long clientId,
      @Parameter(hidden = true) final String apiRequestBodyAsJson) {
    return run(
        new CommandWrapperBuilderSelfService().createSignatory(clientId), apiRequestBodyAsJson);
  }

  @PUT
  @Path("/signatories/{signatoryId}")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Revoke or restore a signatory",
      description =
          "Body {\"active\": false} revokes, true restores. The response reports"
              + " pendingApprovalsWithoutApprover: held transfers nobody can decide any more.")
  public String updateSignatory(
      @PathParam("clientId") @Parameter(description = "clientId") final Long clientId,
      @PathParam("signatoryId") @Parameter(description = "signatoryId") final Long signatoryId,
      @Parameter(hidden = true) final String apiRequestBodyAsJson) {
    return run(
        new CommandWrapperBuilderSelfService().updateSignatory(clientId, signatoryId),
        apiRequestBodyAsJson);
  }

  @GET
  @Path("/thresholds")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(summary = "List approval thresholds", description = "One row per currency.")
  public String retrieveThresholds(
      @PathParam("clientId") @Parameter(description = "clientId") final Long clientId) {
    context.authenticatedUser().validateHasReadPermission("SSAPPROVALTHRESHOLD");
    return toJson(dualApprovalSettingsService.retrieveThresholds(clientId));
  }

  @POST
  @Path("/thresholds")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Add an approval threshold",
      description =
          "Body {\"currencyCode\": \"USD\", \"amount\": 1000}. Transfers of at least this amount"
              + " (fee excluded) in that currency need a second signature.")
  public String createThreshold(
      @PathParam("clientId") @Parameter(description = "clientId") final Long clientId,
      @Parameter(hidden = true) final String apiRequestBodyAsJson) {
    return run(
        new CommandWrapperBuilderSelfService().createApprovalThreshold(clientId),
        apiRequestBodyAsJson);
  }

  @PUT
  @Path("/thresholds/{thresholdId}")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(summary = "Change an approval threshold", description = "Body {\"amount\": 2000}.")
  public String updateThreshold(
      @PathParam("clientId") @Parameter(description = "clientId") final Long clientId,
      @PathParam("thresholdId") @Parameter(description = "thresholdId") final Long thresholdId,
      @Parameter(hidden = true) final String apiRequestBodyAsJson) {
    return run(
        new CommandWrapperBuilderSelfService().updateApprovalThreshold(clientId, thresholdId),
        apiRequestBodyAsJson);
  }

  @DELETE
  @Path("/thresholds/{thresholdId}")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Remove an approval threshold",
      description = "Transfers in that currency no longer need a second signature.")
  public String deleteThreshold(
      @PathParam("clientId") @Parameter(description = "clientId") final Long clientId,
      @PathParam("thresholdId") @Parameter(description = "thresholdId") final Long thresholdId) {
    return run(
        new CommandWrapperBuilderSelfService().deleteApprovalThreshold(clientId, thresholdId),
        "{}");
  }

  private String run(CommandWrapperBuilderSelfService builder, String json) {
    CommandWrapper command = builder.withJson(json).build();
    return toApiJsonSerializer.serialize(
        commandsSourceWritePlatformService.logCommandSource(command));
  }

  /** JDBC timestamps as ISO local date-times; Gson would otherwise write a locale-format date. */
  private String toJson(List<Map<String, Object>> rows) {
    rows.forEach(
        row ->
            row.replaceAll(
                (key, value) ->
                    value instanceof Timestamp ts ? ts.toLocalDateTime().toString() : value));
    return gson.toJson(rows);
  }
}
