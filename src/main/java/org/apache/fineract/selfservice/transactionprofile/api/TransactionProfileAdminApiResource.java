/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.api;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.selfservice.transactionprofile.service.ProfileRepository;
import org.apache.fineract.selfservice.transactionprofile.service.ProfileService;
import org.apache.fineract.selfservice.transactionprofile.service.ProfileSettingsProvider;
import org.springframework.stereotype.Component;

/**
 * Back office of the transaction profiles: consult them with their history, register what a client
 * declared when the account was opened, and decide the updates that need a review.
 */
@Path("/v1/selfservice/transaction-profiles")
@Component
@Tag(
    name = "Self Service transaction profile administration",
    description = "Profiles, their history and the updates waiting for a review.")
@RequiredArgsConstructor
public class TransactionProfileAdminApiResource {

  static final String RESOURCE_NAME_FOR_PERMISSIONS = "SELFSERVICE_TRANSACTION_PROFILE";
  static final int PAGE = 50;
  static final int MAX_NOTE = 500;

  private final PlatformSecurityContext context;
  private final ProfileService profileService;
  private final ProfileRepository repository;
  private final ProfileSettingsProvider settingsProvider;

  @GET
  @Path("/reviews")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Updates waiting for a review, newest first",
      description = "50 per page. Needs READ_SELFSERVICE_TRANSACTION_PROFILE.")
  @ApiResponse(responseCode = "200", description = "OK")
  public String reviews(@QueryParam("offset") final String offset) {
    context.authenticatedUser().validateHasReadPermission(RESOURCE_NAME_FOR_PERMISSIONS);
    return ProfileResponses.GSON.toJson(
        ProfileResponses.staffDetails(
            repository.pending(PAGE, SelfTransactionProfileApiResource.parseOffset(offset))));
  }

  @POST
  @Path("/reviews/{folio}")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Approve or reject an update",
      description =
          "command=approve or command=reject, with an optional {\"note\"} that the client never"
              + " sees. Needs REVIEW_SELFSERVICE_TRANSACTION_PROFILE.")
  @ApiResponse(responseCode = "200", description = "OK")
  @ApiResponse(responseCode = "404", description = "Unknown folio")
  @ApiResponse(responseCode = "409", description = "Already decided")
  public String decide(
      @PathParam("folio") final String folio,
      @QueryParam("command") final String command,
      @Parameter(hidden = true) final String body) {
    context.authenticatedUser().validateHasPermissionTo("REVIEW_" + RESOURCE_NAME_FOR_PERMISSIONS);
    final boolean approve = "approve".equals(command);
    if (!approve && !"reject".equals(command)) {
      throw new PlatformApiDataValidationException(
          List.of(
              ProfileRequestParser.error(
                  "command.invalid", "Use command=approve or command=reject.", "command")));
    }
    return ProfileResponses.GSON.toJson(
        ProfileResponses.staffDetail(
            profileService.decide(
                folio, approve, context.authenticatedUser().getId(), note(body))));
  }

  @GET
  @Path("/{clientId}")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Profile of a client with its history",
      description = "50 changes per page. Needs READ_SELFSERVICE_TRANSACTION_PROFILE.")
  @ApiResponse(responseCode = "200", description = "OK")
  public String get(
      @PathParam("clientId") final Long clientId, @QueryParam("offset") final String offset) {
    context.authenticatedUser().validateHasReadPermission(RESOURCE_NAME_FOR_PERMISSIONS);
    final Map<String, Object> body = new LinkedHashMap<>();
    body.put(
        "profile", repository.findCurrent(clientId).map(ProfileResponses::current).orElse(null));
    body.put(
        "history",
        ProfileResponses.staffDetails(
            repository.history(
                clientId, PAGE, SelfTransactionProfileApiResource.parseOffset(offset))));
    return ProfileResponses.GSON.toJson(body);
  }

  @PUT
  @Path("/{clientId}")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Register what a client declared",
      description =
          "For what was declared when the account was opened, or in a branch: every field, plus"
              + " requestId and channel (ONBOARDING by default). In force at once. Needs"
              + " UPDATE_SELFSERVICE_TRANSACTION_PROFILE.")
  @ApiResponse(responseCode = "200", description = "OK")
  public String register(
      @PathParam("clientId") final Long clientId, @Parameter(hidden = true) final String body) {
    context.authenticatedUser().validateHasPermissionTo("UPDATE_" + RESOURCE_NAME_FOR_PERMISSIONS);
    final ProfileRequestParser.ProfileRequest request =
        ProfileRequestParser.parse(body, settingsProvider.current(), "ONBOARDING", null);
    return ProfileResponses.GSON.toJson(
        ProfileResponses.staffDetail(
            profileService.register(
                clientId,
                context.authenticatedUser().getId(),
                request.channel(),
                request.requestId(),
                request.profile())));
  }

  static String note(final String body) {
    if (StringUtils.isBlank(body)) {
      return null;
    }
    try {
      final JsonObject json = JsonParser.parseString(body).getAsJsonObject();
      return StringUtils.left(
          StringUtils.trimToNull(
              ProfileRequestParser.string(json, "note").replaceAll("\\p{Cntrl}+", " ")),
          MAX_NOTE);
    } catch (JsonParseException | IllegalStateException e) {
      throw new PlatformApiDataValidationException(
          List.of(
              ProfileRequestParser.error(
                  "body.invalid", "The body must be a JSON object.", "body")));
    }
  }
}
