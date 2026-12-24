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
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.time.LocalDateTime;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;
import org.apache.fineract.selfservice.stepup.service.StepUpGuard;
import org.apache.fineract.selfservice.stepup.service.StepUpPayloadHasher;
import org.apache.fineract.selfservice.stepup.service.StepUpRequestSupport;
import org.apache.fineract.selfservice.transactionpin.data.TransactionPinResultData;
import org.apache.fineract.selfservice.transactionpin.service.TransactionPinNotifier;
import org.apache.fineract.selfservice.transactionpin.service.TransactionPinPasswordService;
import org.apache.fineract.selfservice.transactionpin.service.TransactionPinService;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.springframework.stereotype.Component;

/**
 * Transaction PIN of the signed-in self-service user.
 *
 * <p>Flow to set it up: {@code POST /v1/self/stepup/challenges} with {@code
 * action=MANAGE_TRANSACTION_PIN} over SMS, EMAIL or TOTP → verify → {@code POST /enroll} with the
 * grant in {@code X-Step-Up-Token}. Change works the same way and also needs the current PIN.
 * Recovery uses {@code action=RESET_TRANSACTION_PIN} → {@code POST /reset/confirm}.
 *
 * <p>Using it: a protected operation (a transfer) is authorised by a step-up challenge with {@code
 * channel=TRANSACTION_PIN} for that exact operation, verified with {@code {"pin": "..."}}; the
 * resulting single-use grant goes in {@code X-Step-Up-Token}. There is deliberately no endpoint
 * that only checks whether a PIN is correct.
 *
 * <p>Every answer carries {@code Cache-Control: no-store}. No answer ever contains a PIN or a hash.
 */
@Path("/v1/self/transaction-pin")
@Component
@Tag(
    name = "Self Transaction PIN",
    description =
        "6-digit PIN that authorises transfers. Off by default; a tenant switches it on with"
            + " 'enabled' in the SELF_SERVICE_TRANSACTION_PIN external service (step-up must be"
            + " on too).")
@RequiredArgsConstructor
public class SelfTransactionPinApiResource {

  private final PlatformSelfServiceSecurityContext context;
  private final TransactionPinService transactionPinService;
  private final TransactionPinDataValidator dataValidator;
  private final StepUpGuard stepUpGuard;
  private final TransactionPinNotifier notifier;
  private final TransactionPinPasswordService passwordService;

  @GET
  @Path("/status")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Transaction PIN status and policy",
      description =
          "NOT_ENROLLED, ACTIVE, TEMPORARILY_LOCKED, RESET_REQUIRED or DISABLED, with the policy"
              + " the client needs (protected actions, attempts left, amount threshold of the"
              + " additional factor).")
  @ApiResponse(responseCode = "200", description = "OK")
  public Response status() {
    final AppSelfServiceUser user = context.authenticatedSelfServiceUser();
    return ok(transactionPinService.status(user.getId()));
  }

  @POST
  @Path("/enroll")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Set up the transaction PIN",
      description =
          "Body {\"pin\":\"......\",\"confirmPin\":\"......\",\"password\":\"...\"}. The"
              + " account password is required unless the tenant switched that off (a wrong one is"
              + " error.msg.selfservice.transaction.pin.password.invalid, 403, and counts toward"
              + " password.locked, 429). Needs X-Step-Up-Token from a"
              + " MANAGE_TRANSACTION_PIN challenge verified over SMS, EMAIL or TOTP.")
  @ApiResponse(responseCode = "200", description = "Enrolled")
  @ApiResponse(
      responseCode = "400",
      description =
          "error.msg.selfservice.transaction.pin.format / weak / confirmation.mismatch /"
              + " feature.disabled")
  @ApiResponse(
      responseCode = "409",
      description = "error.msg.selfservice.transaction.pin.already.enrolled")
  public Response enroll(
      @Parameter(hidden = true) final String apiRequestBodyAsJson,
      @Context final HttpServletRequest httpRequest) {
    final AppSelfServiceUser user = context.authenticatedSelfServiceUser();
    final TransactionPinDataValidator.NewPinRequest request =
        dataValidator.validateEnroll(apiRequestBodyAsJson);
    final String ip = StepUpRequestSupport.clientIp(httpRequest);
    // Before the one-time grant is consumed, so a mistyped password does not burn the user's code.
    passwordService.requireIfEnabled(user, request.password(), ip);
    final TransactionPinResultData result =
        transactionPinService.enroll(
            user.getId(),
            request.pin(),
            request.confirmation(),
            ip,
            () -> authorize(StepUpAction.MANAGE_TRANSACTION_PIN, httpRequest));
    notifier.notify(
        user,
        TransactionPinNotifier.Change.ENROLLED,
        LocalDateTime.parse(result.changedAt()),
        StepUpRequestSupport.locale(httpRequest),
        ip);
    return ok(result);
  }

  @POST
  @Path("/change")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Change the transaction PIN",
      description =
          "Body {\"currentPin\",\"newPin\",\"confirmPin\",\"password\"}. The account password"
              + " is required unless the tenant switched that off. Needs X-Step-Up-Token from a"
              + " MANAGE_TRANSACTION_PIN challenge verified over SMS, EMAIL or TOTP. A wrong"
              + " current PIN counts against the same lockout as a transfer.")
  @ApiResponse(responseCode = "200", description = "Changed")
  @ApiResponse(
      responseCode = "403",
      description = "error.msg.selfservice.transaction.pin.invalid (attemptsRemaining)")
  @ApiResponse(responseCode = "429", description = "error.msg.selfservice.transaction.pin.locked")
  public Response change(
      @Parameter(hidden = true) final String apiRequestBodyAsJson,
      @Context final HttpServletRequest httpRequest) {
    final AppSelfServiceUser user = context.authenticatedSelfServiceUser();
    final TransactionPinDataValidator.ChangePinRequest request =
        dataValidator.validateChange(apiRequestBodyAsJson);
    final String ip = StepUpRequestSupport.clientIp(httpRequest);
    passwordService.requireIfEnabled(user, request.password(), ip);
    final TransactionPinResultData result =
        transactionPinService.change(
            user.getId(),
            request.currentPin(),
            request.newPin(),
            request.confirmation(),
            ip,
            () -> authorizeChange(httpRequest));
    notifier.notify(
        user,
        TransactionPinNotifier.Change.CHANGED,
        LocalDateTime.parse(result.changedAt()),
        StepUpRequestSupport.locale(httpRequest),
        ip);
    return ok(result);
  }

  @POST
  @Path("/reset/confirm")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Recover a forgotten transaction PIN",
      description =
          "Start with POST /v1/self/stepup/challenges {action: RESET_TRANSACTION_PIN, channel:"
              + " SMS|EMAIL|TOTP}, verify it, then send {\"newPin\",\"confirmPin\"} with the"
              + " grant in X-Step-Up-Token. Clears the lock and cancels open PIN authorisations.")
  @ApiResponse(responseCode = "200", description = "Recovered")
  public Response resetConfirm(
      @Parameter(hidden = true) final String apiRequestBodyAsJson,
      @Context final HttpServletRequest httpRequest) {
    final AppSelfServiceUser user = context.authenticatedSelfServiceUser();
    final TransactionPinDataValidator.NewPinRequest request =
        dataValidator.validateReset(apiRequestBodyAsJson);
    final String ip = StepUpRequestSupport.clientIp(httpRequest);
    final TransactionPinResultData result =
        transactionPinService.recover(
            user.getId(),
            request.pin(),
            request.confirmation(),
            ip,
            () -> authorize(StepUpAction.RESET_TRANSACTION_PIN, httpRequest));
    notifier.notify(
        user,
        TransactionPinNotifier.Change.RECOVERED,
        LocalDateTime.parse(result.changedAt()),
        StepUpRequestSupport.locale(httpRequest),
        ip);
    return ok(result);
  }

  /** The change already needs the current PIN; the tenant may also insist on the authenticator. */
  private void authorizeChange(final HttpServletRequest httpRequest) {
    if (transactionPinService.requiresAuthenticator()) {
      stepUpGuard.requireAuthenticatorGrant(StepUpAction.MANAGE_TRANSACTION_PIN, httpRequest);
    }
    authorize(StepUpAction.MANAGE_TRANSACTION_PIN, httpRequest);
  }

  private void authorize(final StepUpAction action, final HttpServletRequest httpRequest) {
    stepUpGuard.requireIfProtected(
        action, httpRequest, () -> StepUpPayloadHasher.hash(action, Map.of()));
  }

  private static Response ok(final Object body) {
    return NoStoreResponses.ok(body);
  }
}
