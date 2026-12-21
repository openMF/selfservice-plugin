/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.stepup.exception.StepUpException;
import org.apache.fineract.selfservice.stepup.service.StepUpRequestSupport;
import org.apache.fineract.selfservice.stepup.service.StepUpSessionResolver;
import org.apache.fineract.selfservice.transactionpin.exception.TransactionPinException;
import org.apache.fineract.selfservice.transactionpin.service.TransactionAuthorizationService;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.springframework.stereotype.Component;

/**
 * Authorizes one protected operation with the transaction PIN.
 *
 * <p>Flow: {@code POST /challenges} for the operation (type and parameters) → {@code POST
 * /challenges/{id}/verify} with the PIN → a single-use {@code authorizationToken} that goes in
 * {@code X-Transaction-Authorization} on the operation itself. When the amount or a recent PIN
 * recovery needs another factor, verify answers {@code PENDING_ADDITIONAL_FACTOR}: obtain an SMS,
 * e-mail or authenticator grant for the same operation through {@code /v1/self/stepup/challenges}
 * and send it in {@code X-Step-Up-Token} to {@code /challenges/{id}/additional-factor}.
 *
 * <p>There is deliberately no endpoint that only checks a PIN. Every answer is {@code
 * Cache-Control: no-store}.
 */
@Path("/v1/self/transaction-authorizations")
@Component
@Tag(
    name = "Self Transaction Authorization",
    description =
        "Challenge based authorization of protected operations with the transaction PIN. Off by"
            + " default (SELF_SERVICE_TRANSACTION_PIN).")
@RequiredArgsConstructor
public class SelfTransactionAuthorizationApiResource {

  private final PlatformSelfServiceSecurityContext context;
  private final TransactionAuthorizationService authorizationService;
  private final TransactionPinDataValidator dataValidator;
  private final StepUpSessionResolver sessionResolver;

  @POST
  @Path("/challenges")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Create an authorization challenge",
      description =
          "Body {\"operationType\":\"TPT_TRANSFER\",\"payload\":{...}} with the parameters the"
              + " operation will be executed with. The authorization is bound to exactly those"
              + " parameters: changing them later voids it. Replaces an open challenge of the user"
              + " for the same operation.")
  @ApiResponse(responseCode = "201", description = "Challenge created")
  @ApiResponse(
      responseCode = "400",
      description =
          "Validation error / error.msg.selfservice.transaction.authorization.not.required")
  @ApiResponse(
      responseCode = "409",
      description = "error.msg.selfservice.transaction.pin.not.enrolled")
  @ApiResponse(responseCode = "429", description = "Locked or rate limited")
  public Response createChallenge(
      @Parameter(hidden = true) final String apiRequestBodyAsJson,
      @Context final HttpServletRequest httpRequest) {
    final AppSelfServiceUser user = context.authenticatedSelfServiceUser();
    final String sessionHash = sessionHash(httpRequest);
    final TransactionPinDataValidator.ChallengeRequest request =
        dataValidator.validateChallenge(apiRequestBodyAsJson);
    return NoStoreResponses.created(
        authorizationService.createChallenge(
            user.getId(),
            sessionHash,
            request.operation(),
            request.payloadValues(),
            request.details(),
            StepUpRequestSupport.clientIp(httpRequest)));
  }

  @GET
  @Path("/challenges/{challengeId}")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Get the status of an authorization challenge",
      description =
          "Status (PENDING, AWAITING_ADDITIONAL_FACTOR, AUTHORIZED, LOCKED, EXPIRED,"
              + " SUPERSEDED), seconds left, attempts remaining and the display details sent at"
              + " creation. Only the user and session that created the challenge can read it;"
              + " any other id answers error.msg.selfservice.transaction.authorization.invalid."
              + " Never returns the authorization token.")
  @ApiResponse(responseCode = "200", description = "Challenge status")
  @ApiResponse(responseCode = "403", description = "Not your challenge, or unknown")
  public Response challengeStatus(
      @PathParam("challengeId") final String challengeId,
      @Context final HttpServletRequest httpRequest) {
    final AppSelfServiceUser user = context.authenticatedSelfServiceUser();
    return NoStoreResponses.ok(
        authorizationService.status(challengeId, user.getId(), sessionHash(httpRequest)));
  }

  @POST
  @Path("/challenges/{challengeId}/verify")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Verify the transaction PIN",
      description =
          "Body {\"pin\":\"......\"}. A correct PIN returns status AUTHORIZED with a single-use"
              + " authorizationToken, or PENDING_ADDITIONAL_FACTOR when another factor is needed."
              + " A wrong PIN counts against the per-user lockout.")
  @ApiResponse(responseCode = "200", description = "AUTHORIZED or PENDING_ADDITIONAL_FACTOR")
  @ApiResponse(
      responseCode = "403",
      description = "error.msg.selfservice.transaction.pin.invalid (attemptsRemaining)")
  @ApiResponse(responseCode = "429", description = "error.msg.selfservice.transaction.pin.locked")
  public Response verify(
      @PathParam("challengeId") final String challengeId,
      @Parameter(hidden = true) final String apiRequestBodyAsJson,
      @Context final HttpServletRequest httpRequest) {
    final AppSelfServiceUser user = context.authenticatedSelfServiceUser();
    final String sessionHash = sessionHash(httpRequest);
    final String pin = dataValidator.validateVerifyPin(apiRequestBodyAsJson);
    return NoStoreResponses.ok(
        authorizationService.verify(
            challengeId,
            pin,
            user.getId(),
            sessionHash,
            StepUpRequestSupport.clientIp(httpRequest)));
  }

  @POST
  @Path("/challenges/{challengeId}/additional-factor")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Complete the additional factor",
      description =
          "No body. X-Step-Up-Token must carry the grant of an SMS, e-mail or authenticator"
              + " step-up challenge for the same operation and parameters. Returns AUTHORIZED with"
              + " the single-use authorizationToken.")
  @ApiResponse(responseCode = "200", description = "AUTHORIZED")
  @ApiResponse(responseCode = "403", description = "Invalid challenge or step-up token")
  public Response additionalFactor(
      @PathParam("challengeId") final String challengeId,
      @Context final HttpServletRequest httpRequest) {
    final AppSelfServiceUser user = context.authenticatedSelfServiceUser();
    final String sessionHash = sessionHash(httpRequest);
    final String stepUpToken =
        StepUpRequestSupport.grantToken(httpRequest)
            .orElseThrow(TransactionPinException::authorizationInvalid);
    return NoStoreResponses.ok(
        authorizationService.completeAdditionalFactor(
            challengeId,
            stepUpToken,
            user.getId(),
            sessionHash,
            StepUpRequestSupport.clientIp(httpRequest)));
  }

  private String sessionHash(final HttpServletRequest httpRequest) {
    return sessionResolver.sessionHash(httpRequest).orElseThrow(StepUpException::sessionRequired);
  }
}
