/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.api;

import com.google.gson.JsonObject;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.selfservice.shareholder.domain.Shareholder;
import org.apache.fineract.selfservice.shareholder.domain.ShareholderDocumentKind;
import org.apache.fineract.selfservice.shareholder.exception.ShareholderException;
import org.apache.fineract.selfservice.shareholder.service.ShareholderRepository;
import org.apache.fineract.selfservice.shareholder.service.ShareholderSettings;
import org.apache.fineract.selfservice.shareholder.service.ShareholderSettingsProvider;
import org.apache.fineract.selfservice.shareholder.service.ShareholderVerificationService;
import org.apache.fineract.selfservice.stepup.service.StepUpRequestSupport;
import org.springframework.stereotype.Component;

/**
 * Public endpoints of the verification of a shareholder, for the online banking. The person has no
 * user: the link of the e-mail and the last digits of the phone open a session of 15 idle minutes,
 * sent in {@value #SESSION}.
 */
@Path("/v1/self/registration/shareholder")
@Component
@Tag(
    name = "Self Service Registration",
    description = "Identity and anti-money-laundering data of the shareholders of a company")
@RequiredArgsConstructor
public class SelfShareholderApiResource {

  static final String SESSION = "X-Shareholder-Session";

  private final ShareholderVerificationService service;
  private final ShareholderRepository repository;
  private final ShareholderSettingsProvider settingsProvider;

  @GET
  @Path("config")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Settings of the form",
      description = "`noticeVersion` is the version of the privacy notice to show and accept.")
  @ApiResponse(responseCode = "200", description = "OK")
  @ApiResponse(responseCode = "503", description = "Switched off")
  public String config() {
    final ShareholderSettings settings = settingsProvider.current();
    if (!settings.enabled()) {
      throw ShareholderException.disabled();
    }
    return ShareholderResponses.GSON.toJson(
        Map.of(
            "institution",
            settings.institution(),
            "noticeVersion",
            settings.noticeVersion(),
            "maxDocumentBytes",
            ShareholderDocumentKind.MAX_BYTES,
            "idleSeconds",
            ShareholderVerificationService.IDLE.toSeconds()));
  }

  @POST
  @Path("open")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Open the link of the e-mail",
      description =
          "Body {token, phoneDigits (last 4), privacy, financial, noticeVersion}. Five wrong tries"
              + " block the link.")
  @ApiResponse(responseCode = "200", description = "{token, application}")
  @ApiResponse(responseCode = "403", description = "The digits do not match")
  @ApiResponse(responseCode = "410", description = "The link is over, was replaced or is blocked")
  public String open(
      @Parameter(hidden = true) final String body, @Context final HttpServletRequest request) {
    final JsonObject json = ShareholderResponses.object(body);
    final ShareholderVerificationService.Opened opened =
        service.open(
            ShareholderResponses.string(json, "token"),
            ShareholderResponses.string(json, "phoneDigits"),
            json,
            StepUpRequestSupport.clientIp(request));
    final JsonObject out = new JsonObject();
    out.addProperty("token", opened.session());
    out.add("application", view(opened.shareholder()));
    return ShareholderResponses.GSON.toJson(out);
  }

  @GET
  @Path("current")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(summary = "What the person has so far", description = "Keeps the session open.")
  @ApiResponse(responseCode = "200", description = "OK")
  @ApiResponse(responseCode = "401", description = "The session is over")
  public String current(@HeaderParam(SESSION) final String session) {
    return answer(service.current(session));
  }

  @PUT
  @Path("current/sections/{section}")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(summary = "Save a section", description = "persona, domicilio or perfil.")
  @ApiResponse(responseCode = "200", description = "OK")
  @ApiResponse(responseCode = "422", description = "{fields}: what is wrong in each one")
  public String saveSection(
      @HeaderParam(SESSION) final String session,
      @PathParam("section") final String section,
      @Parameter(hidden = true) final String body) {
    return answer(service.saveSection(session, section, ShareholderResponses.object(body)));
  }

  @PUT
  @Path("current/documents/{kind}")
  @Consumes({"application/octet-stream"})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Upload a document",
      description =
          "The file as it is: ine_frente, ine_reverso or pasaporte (JPG, PNG), or"
              + " comprobante_domicilio (also PDF), up to 10 MB.")
  @ApiResponse(responseCode = "200", description = "OK")
  @ApiResponse(responseCode = "422", description = "Not a valid file")
  public String putDocument(
      @HeaderParam(SESSION) final String session,
      @PathParam("kind") final String kind,
      @Parameter(hidden = true) final InputStream body) {
    // Before the file is read: only a person with a session can make the server load it.
    service.current(session);
    return answer(service.putDocument(session, kind, read(body)));
  }

  @DELETE
  @Path("current/documents/{kind}")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(summary = "Remove a document")
  @ApiResponse(responseCode = "200", description = "OK")
  public String removeDocument(
      @HeaderParam(SESSION) final String session, @PathParam("kind") final String kind) {
    return answer(service.removeDocument(session, kind));
  }

  @POST
  @Path("current/submit")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Send it for review",
      description = "Body {truthful, locationConsent, geolocation: {lat, lon, accuracy}}.")
  @ApiResponse(responseCode = "200", description = "OK")
  @ApiResponse(responseCode = "409", description = "Something is missing, or it was already sent")
  public String submit(
      @HeaderParam(SESSION) final String session,
      @Parameter(hidden = true) final String body,
      @Context final HttpServletRequest request) {
    return answer(
        service.submit(
            session, ShareholderResponses.object(body), StepUpRequestSupport.clientIp(request)));
  }

  private String answer(final Shareholder shareholder) {
    return ShareholderResponses.GSON.toJson(view(shareholder));
  }

  private JsonObject view(final Shareholder shareholder) {
    return ShareholderResponses.forPerson(shareholder, repository.documents(shareholder.id()));
  }

  /** One byte more than allowed is enough to know that it is too large. */
  private static byte[] read(final InputStream body) {
    try {
      return body == null ? new byte[0] : body.readNBytes(ShareholderDocumentKind.MAX_BYTES + 1);
    } catch (IOException e) {
      throw ShareholderException.document("No recibimos el archivo completo. Intenta de nuevo.");
    }
  }
}
