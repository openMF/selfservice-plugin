/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;
import org.apache.fineract.selfservice.stepup.service.StepUpGuard;
import org.apache.fineract.selfservice.stepup.service.StepUpPayloadHasher;
import org.apache.fineract.selfservice.stepup.service.StepUpRequestSupport;
import org.apache.fineract.selfservice.transactionpin.service.TransactionAuthorizationGuard;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileCatalog;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileChange;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileField;
import org.apache.fineract.selfservice.transactionprofile.domain.TransactionProfile;
import org.apache.fineract.selfservice.transactionprofile.exception.ProfileException;
import org.apache.fineract.selfservice.transactionprofile.service.ProfileCatalogRepository;
import org.apache.fineract.selfservice.transactionprofile.service.ProfileRepository;
import org.apache.fineract.selfservice.transactionprofile.service.ProfileService;
import org.apache.fineract.selfservice.transactionprofile.service.ProfileSettings;
import org.apache.fineract.selfservice.transactionprofile.service.ProfileSettingsProvider;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserClientMapping;
import org.springframework.stereotype.Component;

/** The operations a client expects to do with the account: read, update and history. */
@Path("/v1/self/transaction-profile")
@Component
@Tag(
    name = "Self Transaction Profile",
    description =
        "The declared transaction profile of the client. Updating it needs the transaction PIN or a"
            + " verification code, keeps the previous values and tells the transaction monitoring.")
@RequiredArgsConstructor
public class SelfTransactionProfileApiResource {

  static final int HISTORY_PAGE = 20;
  static final int ACTIVITIES = 50;
  static final int MAX_SEARCH = 100;

  private static final StepUpAction ACTION = StepUpAction.UPDATE_TRANSACTION_PROFILE;

  private final PlatformSelfServiceSecurityContext context;
  private final ProfileService profileService;
  private final ProfileRepository repository;
  private final ProfileCatalogRepository catalogRepository;
  private final ProfileSettingsProvider settingsProvider;
  private final TransactionAuthorizationGuard authorizationGuard;
  private final StepUpGuard stepUpGuard;

  @GET
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "The profile in force",
      description =
          "`profile` is null when nothing was declared yet; `pending` is the update being reviewed."
              + " It also returns the catalogues, the limits of the form and the declaration to"
              + " accept. `authentication` is how an update is confirmed: PIN, CODE, or null when"
              + " both are off and nobody can update it.")
  @ApiResponse(responseCode = "200", description = "OK")
  public String get(
      @Parameter(description = "Language, e.g. es or en") @QueryParam("locale")
          final String locale) {
    final Long clientId = clientIdOf(context.authenticatedSelfServiceUser());
    final ProfileSettings settings = settingsProvider.current();
    final Map<String, Object> body = new LinkedHashMap<>();
    body.put("enabled", settings.enabled());
    if (settings.enabled()) {
      final String language = language(locale);
      final ProfileCatalog catalog = catalogRepository.load();
      final ProfileResponses responses = new ProfileResponses(catalog, language);
      body.put("authentication", authentication());
      body.put("profile", repository.findCurrent(clientId).map(responses::current).orElse(null));
      body.put("pending", repository.findPending(clientId).map(responses::detail).orElse(null));
      body.put("catalogs", responses.catalogs());
      body.put("asksActivity", catalog.asks(ProfileField.ECONOMIC_ACTIVITY));
      body.put("currency", settings.currency());
      body.put("maxAmount", settings.maxAmount());
      body.put(
          "declaration",
          Map.of("version", ProfileDeclaration.VERSION, "text", ProfileDeclaration.text(language)));
    }
    return ProfileResponses.GSON.toJson(body);
  }

  @PUT
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Update the profile",
      description =
          "Every field of `catalogs` and the amounts, lists in alphabetical order, plus requestId,"
              + " channel, declarationAccepted and declarationVersion. Needs"
              + " `X-Transaction-Authorization` (PIN) or `X-Step-Up-Token` for the action"
              + " UPDATE_TRANSACTION_PROFILE and these exact values. `status` is APPLIED, or"
              + " PENDING_REVIEW when a rule of the tenant asks for a review. Repeating requestId"
              + " returns the same change.")
  @ApiResponse(responseCode = "200", description = "{folio, status, channel, createdAt}")
  @ApiResponse(responseCode = "400", description = "Invalid body, unchanged, or off")
  @ApiResponse(responseCode = "403", description = "Missing or invalid authorization")
  @ApiResponse(responseCode = "409", description = "An earlier update is still being reviewed")
  @ApiResponse(responseCode = "429", description = "Too many updates in a day")
  public String update(
      @Parameter(hidden = true) final String body, @Context final HttpServletRequest httpRequest) {
    final AppSelfServiceUser user = context.authenticatedSelfServiceUser();
    final Long clientId = clientIdOf(user);
    final ProfileSettings settings = settingsProvider.current();
    if (!settings.enabled()) {
      throw ProfileException.disabled();
    }
    final ProfileRequestParser.ProfileRequest request =
        ProfileRequestParser.parse(
            body, settings, catalogRepository.load(), "MOBILE", ProfileDeclaration.VERSION);
    final ProfileChange change =
        profileService.update(
            new ProfileService.Sender(
                clientId,
                user.getId(),
                request.channel(),
                StepUpRequestSupport.clientIp(httpRequest)),
            request.requestId(),
            request.profile(),
            request.declarationVersion(),
            () -> authorize(request.profile(), httpRequest));
    return ProfileResponses.GSON.toJson(ProfileResponses.summary(change));
  }

  @GET
  @Path("/history")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Changes of the profile, newest first",
      description = "Date, channel, status, and each field before and after. 20 per page.")
  @ApiResponse(responseCode = "200", description = "{items, hasMore}")
  public String history(
      @QueryParam("offset") final String offset, @QueryParam("locale") final String locale) {
    final Long clientId = clientIdOf(context.authenticatedSelfServiceUser());
    if (!settingsProvider.current().enabled()) {
      throw ProfileException.disabled();
    }
    final var changes = repository.history(clientId, HISTORY_PAGE + 1, parseOffset(offset));
    final ProfileResponses responses =
        new ProfileResponses(catalogRepository.load(), language(locale));
    final Map<String, Object> body = new LinkedHashMap<>();
    body.put("items", changes.stream().limit(HISTORY_PAGE).map(responses::detail).toList());
    body.put("hasMore", changes.size() > HISTORY_PAGE);
    return ProfileResponses.GSON.toJson(body);
  }

  @GET
  @Path("/activities")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Search the economic activities",
      description =
          "By words of the name, the code or the sector, with or without accents. At most 50, each"
              + " one with its sector. Without `q`, the first ones.")
  @ApiResponse(responseCode = "200", description = "{items:[{key, name, sectorKey, sectorName}]}")
  public String activities(
      @QueryParam("q") final String text, @QueryParam("locale") final String locale) {
    context.authenticatedSelfServiceUser();
    if (!settingsProvider.current().enabled()) {
      throw ProfileException.disabled();
    }
    final ProfileResponses responses =
        new ProfileResponses(catalogRepository.load(), language(locale));
    return ProfileResponses.GSON.toJson(
        Map.of(
            "items",
            responses.activities(
                catalogRepository.searchActivities(
                    StringUtils.left(text, MAX_SEARCH), ACTIVITIES))));
  }

  /** How this tenant confirms an update; {@code null} when it cannot. */
  private String authentication() {
    if (authorizationGuard.isProtected(ACTION)) {
      return "PIN";
    }
    return stepUpGuard.isProtected(ACTION) ? "CODE" : null;
  }

  /** Bound to the values that will be stored, so an authorization never works for others. */
  private String authorize(final TransactionProfile profile, final HttpServletRequest httpRequest) {
    final Supplier<String> payloadHash =
        () -> StepUpPayloadHasher.hash(ACTION, profile.toPayload());
    if (authorizationGuard.requireIfProtected(ACTION, httpRequest, payloadHash, null)) {
      return "PIN";
    }
    if (!stepUpGuard.isProtected(ACTION)) {
      throw ProfileException.authenticationUnavailable();
    }
    stepUpGuard.requireIfProtected(ACTION, httpRequest, payloadHash);
    return "CODE";
  }

  static int parseOffset(final String raw) {
    return raw != null && raw.matches("\\d{1,6}") ? Integer.parseInt(raw) : 0;
  }

  static String language(final String locale) {
    return StringUtils.startsWithIgnoreCase(StringUtils.trim(locale), "en") ? "en" : "es";
  }

  private static Long clientIdOf(final AppSelfServiceUser user) {
    if (user.getAppUserClientMappings() == null) {
      throw ProfileException.noClient();
    }
    return user.getAppUserClientMappings().stream()
        .map(AppSelfServiceUserClientMapping::getClient)
        .filter(Objects::nonNull)
        .map(Client::getId)
        .findFirst()
        .orElseThrow(ProfileException::noClient);
  }
}
