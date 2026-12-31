/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.selfservice.shareholder.domain.Shareholder;
import org.apache.fineract.selfservice.shareholder.exception.ShareholderException;
import org.apache.fineract.selfservice.shareholder.service.ShareholderRepository;
import org.apache.fineract.selfservice.shareholder.service.ShareholderReviewService;
import org.apache.fineract.selfservice.shareholder.service.ShareholderReviewService.Command;
import org.apache.fineract.selfservice.shareholder.service.ShareholderReviewService.Details;
import org.springframework.stereotype.Component;

/** Back office of the shareholders: consult them, send the link again and review what they sent. */
@Path("/v1/selfservice/shareholders")
@Component
@Tag(
    name = "Self Service shareholder administration",
    description = "Declared shareholders of the companies and the review of their verification.")
@RequiredArgsConstructor
public class ShareholderAdminApiResource {

  static final String RESOURCE_NAME_FOR_PERMISSIONS = "SELFSERVICE_SHAREHOLDER";
  static final int PAGE = 50;
  static final int MAX_NOTE = 500;

  private final PlatformSecurityContext context;
  private final ShareholderRepository repository;
  private final ShareholderReviewService reviewService;

  @GET
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Shareholders by status, oldest first",
      description =
          "status: SUBMITTED by default (waiting for a review), DECLARED, IN_PROGRESS, APPROVED or"
              + " REJECTED. 50 per page. Needs READ_SELFSERVICE_SHAREHOLDER.")
  @ApiResponse(responseCode = "200", description = "OK")
  public String list(
      @QueryParam("status") final String status, @QueryParam("offset") final String offset) {
    context.authenticatedUser().validateHasReadPermission(RESOURCE_NAME_FOR_PERMISSIONS);
    final Shareholder.Status wanted =
        Arrays.stream(Shareholder.Status.values())
            .filter(value -> value.name().equals(StringUtils.defaultIfBlank(status, "SUBMITTED")))
            .findFirst()
            .orElseThrow(ShareholderException::notFound);
    return summaries(
        repository.findByStatus(
            wanted,
            hierarchy(),
            PAGE,
            offset != null && offset.matches("\\d{1,6}") ? Integer.parseInt(offset) : 0));
  }

  @GET
  @Path("/clients/{clientId}")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Owners of a company",
      description =
          "`declared` is false when it was never asked. Needs READ_SELFSERVICE_SHAREHOLDER.")
  @ApiResponse(responseCode = "200", description = "{declared, noMajorShareholders, shareholders}")
  @ApiResponse(responseCode = "404", description = "Not a client of the offices of the user")
  public String ofClient(@PathParam("clientId") final Long clientId) {
    context.authenticatedUser().validateHasReadPermission(RESOURCE_NAME_FOR_PERMISSIONS);
    if (!repository.isVisible(clientId, hierarchy())) {
      throw ShareholderException.notFound();
    }
    final var none = repository.findNoMajorShareholders(clientId);
    final JsonObject out = new JsonObject();
    out.addProperty("declared", none.isPresent());
    out.addProperty("noMajorShareholders", none.orElse(null));
    out.add("shareholders", array(repository.findByClient(clientId)));
    return ShareholderResponses.GSON.toJson(out);
  }

  @GET
  @Path("/{folio}")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "One shareholder with what they sent",
      description =
          "The files are documents of the client: `documents[].documentId`. `nameMatches` compares"
              + " the declared name with the captured one, and `history` is what staff did. Needs"
              + " READ_SELFSERVICE_SHAREHOLDER.")
  @ApiResponse(responseCode = "200", description = "OK")
  public String get(@PathParam("folio") final String folio) {
    context.authenticatedUser().validateHasReadPermission(RESOURCE_NAME_FOR_PERMISSIONS);
    return detail(
        repository.findByFolio(folio, hierarchy()).orElseThrow(ShareholderException::notFound));
  }

  @POST
  @Path("/{folio}")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Send the link again, or decide the review",
      description =
          "command=resend with an optional {email} that replaces the address (needs"
              + " UPDATE_SELFSERVICE_SHAREHOLDER); command=return with a {note} the person reads;"
              + " command=approve or command=reject with an optional {note} only for staff (need"
              + " REVIEW_SELFSERVICE_SHAREHOLDER). Send submission.version from the detail as"
              + " submissionVersion (legacy fallback: submittedAt). The review is"
              + " refused when the person sent it again since. Without READ_SELFSERVICE_SHAREHOLDER"
              + " the answer only has the folio and the states.")
  @ApiResponse(responseCode = "200", description = "OK")
  @ApiResponse(responseCode = "409", description = "Not possible in its state, or it changed")
  public String command(
      @PathParam("folio") final String folio,
      @QueryParam("command") final String command,
      @Parameter(hidden = true) final String body) {
    final Command wanted =
        Arrays.stream(Command.values())
            .filter(value -> value.name().toLowerCase(Locale.ROOT).equals(command))
            .findFirst()
            .orElseThrow(ShareholderException::notFound);
    context
        .authenticatedUser()
        .validateHasPermissionTo(
            (wanted == Command.RESEND ? "UPDATE_" : "REVIEW_") + RESOURCE_NAME_FOR_PERMISSIONS);
    final JsonObject json =
        StringUtils.isBlank(body) ? new JsonObject() : ShareholderResponses.object(body);
    final String email =
        StringUtils.trimToNull(ShareholderResponses.string(json, "email").toLowerCase(Locale.ROOT));
    if (email != null
        && !email.matches("[^\\s@<>,;:\"]{1,64}@[^\\s@<>,;:\"]+\\.[^\\s@<>,;:\".]{2,}")) {
      throw ShareholderException.invalid(Map.of("email", "Escribe un correo válido."));
    }
    final String note =
        StringUtils.left(
            StringUtils.trimToNull(
                ShareholderResponses.string(json, "note").replaceAll("\\p{Cntrl}+", " ")),
            MAX_NOTE);
    if (wanted == Command.RETURN && note == null) {
      throw ShareholderException.invalid(Map.of("note", "Escribe qué debe corregir."));
    }
    final Shareholder changed =
        reviewService.run(
            folio,
            hierarchy(),
            wanted,
            context.authenticatedUser().getId(),
            new Details(
                email,
                note,
                StringUtils.trimToNull(ShareholderResponses.string(json, "submittedAt")),
                StringUtils.trimToNull(ShareholderResponses.string(json, "submissionVersion"))));
    // To run a command does not give access to the personal data.
    return context
            .authenticatedUser()
            .hasNotPermissionForAnyOf(
                "ALL_FUNCTIONS", "ALL_FUNCTIONS_READ", "READ_" + RESOURCE_NAME_FOR_PERMISSIONS)
        ? ShareholderResponses.GSON.toJson(ShareholderResponses.states(changed))
        : detail(changed);
  }

  /** Staff see the companies of their office and of the ones below it. */
  private String hierarchy() {
    return context.authenticatedUser().getOffice().getHierarchy();
  }

  private String detail(final Shareholder shareholder) {
    return ShareholderResponses.GSON.toJson(
        ShareholderResponses.detail(
            shareholder,
            repository.documents(shareholder.id()),
            repository.findConsents(shareholder.id()).orElse(null),
            repository.actions(shareholder.id())));
  }

  private static String summaries(final List<Shareholder> shareholders) {
    return ShareholderResponses.GSON.toJson(array(shareholders));
  }

  private static JsonArray array(final List<Shareholder> shareholders) {
    final JsonArray out = new JsonArray();
    shareholders.stream().map(ShareholderResponses::summary).forEach(out::add);
    return out;
  }
}
