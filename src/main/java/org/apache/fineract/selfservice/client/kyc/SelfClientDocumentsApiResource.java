/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.client.kyc;

import com.google.gson.Gson;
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
import jakarta.ws.rs.core.MediaType;
import java.io.InputStream;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Pattern;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.selfservice.config.SelfServiceModuleIsEnabledCondition;
import org.apache.fineract.selfservice.security.guard.SelfServiceOwnershipGuard;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.glassfish.jersey.media.multipart.FormDataBodyPart;
import org.glassfish.jersey.media.multipart.FormDataParam;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

/**
 * Remote identification (KYC) files of the authenticated self-service user: selfie, ID document
 * images, liveness video and liveness / face-match evidence. They are stored as Fineract client
 * documents, so they live in the core banking system with the rest of the client file.
 *
 * <p>Only the owner of the client can upload or list (ownership guard), and the self-service role
 * needs {@code CREATE_DOCUMENT} / {@code READ_DOCUMENT} (changelog 094).
 */
@Path("/v1/self/clients/{clientId}/documents")
@Component
@Tag(
    name = "Self Client KYC Documents",
    description = "Identity documents, selfie, liveness video and evidence")
@Conditional(SelfServiceModuleIsEnabledCondition.class)
public class SelfClientDocumentsApiResource {

  static final String DOCUMENT_PERMISSION = "DOCUMENT";
  private static final int DESCRIPTION_MAX = 1000;
  private static final Pattern DESCRIPTION_SEPARATORS = Pattern.compile("[;=\\p{Cntrl}]");
  private static final DateTimeFormatter STAMP =
      DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
  private static final Gson GSON = new Gson();

  private final PlatformSelfServiceSecurityContext context;
  private final SelfServiceOwnershipGuard ownershipGuard;
  private final KycDocumentValidator validator;
  private final SelfClientDocumentStore store;
  private final Clock clock;

  @Autowired
  public SelfClientDocumentsApiResource(
      final PlatformSelfServiceSecurityContext context,
      final SelfServiceOwnershipGuard ownershipGuard,
      final KycDocumentValidator validator,
      final SelfClientDocumentStore store) {
    this(context, ownershipGuard, validator, store, Clock.systemUTC());
  }

  SelfClientDocumentsApiResource(
      final PlatformSelfServiceSecurityContext context,
      final SelfServiceOwnershipGuard ownershipGuard,
      final KycDocumentValidator validator,
      final SelfClientDocumentStore store,
      final Clock clock) {
    this.context = context;
    this.ownershipGuard = ownershipGuard;
    this.validator = validator;
    this.store = store;
    this.clock = clock;
  }

  @POST
  @Consumes({MediaType.MULTIPART_FORM_DATA})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Upload a KYC file for the authenticated user's client",
      description =
          "Multipart fields: file (required), type (SELFIE | ID_FRONT | ID_BACK | PASSPORT |"
              + " LIVENESS_VIDEO | LIVENESS_EVIDENCE | PROOF_OF_ADDRESS | INCORPORATION_DEED),"
              + " sha256 (optional, hex of the file computed by the app; rejected on mismatch),"
              + " sessionId (optional, groups the files of one onboarding), description"
              + " (optional).")
  @ApiResponse(responseCode = "200", description = "Stored: resourceId, type, sha256, size")
  @ApiResponse(responseCode = "400", description = "Invalid type, media type, content or size")
  @ApiResponse(responseCode = "403", description = "Not the owner of the client / no permission")
  public String upload(
      @PathParam("clientId") @Parameter(description = "clientId") final Long clientId,
      @FormDataParam("file") final InputStream file,
      @FormDataParam("file") final FormDataBodyPart filePart,
      @FormDataParam("type") final String type,
      @FormDataParam("sha256") final String sha256,
      @FormDataParam("sessionId") final String sessionId,
      @FormDataParam("description") final String description) {

    ownershipGuard.validateClientOwnership(clientId);
    context.validateHasCreatePermission(DOCUMENT_PERMISSION);

    // A request without a "file" part has no body part: the validator refuses it with a 400.
    final String mediaType =
        filePart == null || filePart.getMediaType() == null
            ? null
            : filePart.getMediaType().toString();
    final ValidatedKycDocument document =
        validator.validate(type, mediaType, filePart == null ? null : file, sha256);

    final String stamp = STAMP.format(clock.instant());
    final String name = KycDocumentType.NAME_PREFIX + document.type().name() + "_" + stamp;
    final String fileName =
        document.type().name().toLowerCase(Locale.ROOT) + "-" + stamp + "." + document.extension();
    final Long resourceId =
        store.save(clientId, name, fileName, document, describe(document, sessionId, description));

    final JsonObject response = new JsonObject();
    response.addProperty("resourceId", resourceId);
    response.addProperty("clientId", clientId);
    response.addProperty("type", document.type().name());
    response.addProperty("name", name);
    response.addProperty("sha256", document.sha256());
    response.addProperty("size", document.size());
    return GSON.toJson(response);
  }

  @GET
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "List the KYC files of the authenticated user's client",
      description = "Only documents created through this API (name starting with KYC_).")
  @ApiResponse(responseCode = "200", description = "OK")
  public String list(
      @PathParam("clientId") @Parameter(description = "clientId") final Long clientId) {
    ownershipGuard.validateClientOwnership(clientId);
    context.validateHasReadPermission(DOCUMENT_PERMISSION);
    final JsonArray array = new JsonArray();
    store.listKyc(clientId).forEach(array::add);
    return GSON.toJson(array);
  }

  /**
   * Description stored with the document: integrity hash, session and the app's note. The session
   * and note come from the app, so their {@code ;} and {@code =} (and control characters) become
   * spaces: they cannot add a second {@code sha256=} or {@code type=} entry.
   */
  static String describe(
      final ValidatedKycDocument document, final String sessionId, final String note) {
    final StringBuilder text =
        new StringBuilder("sha256=")
            .append(document.sha256())
            .append(";type=")
            .append(document.type());
    final String session = clean(sessionId);
    if (!session.isEmpty()) {
      text.append(";session=").append(StringUtils.left(session, 64));
    }
    final String cleanNote = clean(note);
    if (!cleanNote.isEmpty()) {
      text.append(";note=").append(cleanNote);
    }
    return StringUtils.left(text.toString(), DESCRIPTION_MAX);
  }

  private static String clean(final String value) {
    return value == null ? "" : DESCRIPTION_SEPARATORS.matcher(value).replaceAll(" ").trim();
  }
}
