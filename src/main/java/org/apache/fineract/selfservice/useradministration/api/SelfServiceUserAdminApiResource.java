/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.useradministration.api;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
import org.apache.fineract.infrastructure.core.exception.UnrecognizedQueryParamException;
import org.apache.fineract.infrastructure.core.serialization.ToApiJsonSerializer;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.selfservice.stepup.service.StepUpRequestSupport;
import org.apache.fineract.selfservice.stepup.totp.TotpService;
import org.apache.fineract.selfservice.transactionpin.data.TransactionPinAdminResultData;
import org.apache.fineract.selfservice.transactionpin.service.TransactionPinAdminCommand;
import org.apache.fineract.selfservice.transactionpin.service.TransactionPinNotifier;
import org.apache.fineract.selfservice.transactionpin.service.TransactionPinService;
import org.apache.fineract.selfservice.useradministration.data.AppSelfServiceUserData;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.service.AppSelfServiceUserReadPlatformService;
import org.apache.fineract.selfservice.useradministration.service.SelfServiceUserAdminWritePlatformService;
import org.apache.fineract.useradministration.domain.AppUser;
import org.springframework.stereotype.Component;

/**
 * Administrative API for managing self-service users. Each operation requires the corresponding
 * {@code SELFSERVICEUSER} permission and service-layer office hierarchy checks.
 */
@Path("/v1/selfservice/users")
@Component
@Tag(name = "Self Service User Administration")
@RequiredArgsConstructor
public class SelfServiceUserAdminApiResource {

  private static final String RESOURCE_NAME_FOR_PERMISSIONS = "SELFSERVICEUSER";

  private final PlatformSecurityContext context;
  private final AppSelfServiceUserReadPlatformService readPlatformService;
  private final SelfServiceUserAdminWritePlatformService writePlatformService;
  private final ToApiJsonSerializer<CommandProcessingResult> toApiJsonSerializer;
  private final TotpService totpService;
  private final TransactionPinService transactionPinService;
  private final TransactionPinNotifier transactionPinNotifier;
  private final TransactionDateUtil transactionDateUtil;

  /**
   * Lists self-service users visible to the authenticated administrator.
   *
   * @return serialized self-service user list; requires {@code READ_SELFSERVICEUSER}
   */
  @GET
  @Produces({MediaType.APPLICATION_JSON})
  public String retrieveAll() {
    context.authenticatedUser().validateHasReadPermission(RESOURCE_NAME_FOR_PERMISSIONS);
    return toApiJsonSerializer.serialize(readPlatformService.retrieveAllSelfServiceUsersForAdmin());
  }

  /**
   * Retrieves one self-service user visible to the authenticated administrator.
   *
   * @param userId self-service user identifier
   * @return serialized self-service user details; requires {@code READ_SELFSERVICEUSER}
   */
  @GET
  @Path("{userId}")
  @Produces({MediaType.APPLICATION_JSON})
  public String retrieveOne(@PathParam("userId") Long userId) {
    context.authenticatedUser().validateHasReadPermission(RESOURCE_NAME_FOR_PERMISSIONS);
    AppSelfServiceUserData user = readPlatformService.retrieveSelfServiceUserForAdmin(userId);
    return toApiJsonSerializer.serialize(user);
  }

  /**
   * Activates a self-service user visible to the authenticated administrator.
   *
   * @param userId self-service user identifier
   * @return serialized command result; requires {@code UPDATE_SELFSERVICEUSER}
   */
  @PUT
  @Path("{userId}/activate")
  @Produces({MediaType.APPLICATION_JSON})
  public String activate(@PathParam("userId") Long userId) {
    context.authenticatedUser().validateHasUpdatePermission(RESOURCE_NAME_FOR_PERMISSIONS);
    return toApiJsonSerializer.serialize(writePlatformService.activate(userId));
  }

  /**
   * Inactivates a self-service user visible to the authenticated administrator.
   *
   * @param userId self-service user identifier
   * @return serialized command result; requires {@code UPDATE_SELFSERVICEUSER}
   */
  @PUT
  @Path("{userId}/inactivate")
  @Produces({MediaType.APPLICATION_JSON})
  public String inactivate(@PathParam("userId") Long userId) {
    context.authenticatedUser().validateHasUpdatePermission(RESOURCE_NAME_FOR_PERMISSIONS);
    return toApiJsonSerializer.serialize(writePlatformService.inactivate(userId));
  }

  /**
   * Links a visible self-service user to a visible client.
   *
   * @param userId self-service user identifier
   * @param clientId client identifier
   * @return serialized command result; requires {@code UPDATE_SELFSERVICEUSER}
   */
  @PUT
  @Path("{userId}/clients/{clientId}")
  @Produces({MediaType.APPLICATION_JSON})
  public String linkClient(@PathParam("userId") Long userId, @PathParam("clientId") Long clientId) {
    context.authenticatedUser().validateHasUpdatePermission(RESOURCE_NAME_FOR_PERMISSIONS);
    return toApiJsonSerializer.serialize(writePlatformService.linkClient(userId, clientId));
  }

  /**
   * Removes an existing client link from a visible self-service user.
   *
   * @param userId self-service user identifier
   * @param clientId client identifier
   * @return serialized command result; requires {@code UPDATE_SELFSERVICEUSER}
   */
  @DELETE
  @Path("{userId}/clients/{clientId}")
  @Produces({MediaType.APPLICATION_JSON})
  public String delinkClient(
      @PathParam("userId") Long userId, @PathParam("clientId") Long clientId) {
    context.authenticatedUser().validateHasUpdatePermission(RESOURCE_NAME_FOR_PERMISSIONS);
    return toApiJsonSerializer.serialize(writePlatformService.delinkClient(userId, clientId));
  }

  /**
   * Removes the authenticator app and the recovery codes of a visible self-service user who lost
   * the phone and the recovery codes. The user falls back to SMS or e-mail codes and can pair a new
   * app. The change shows in the user's activity history (without the address of the staff member).
   *
   * @param userId self-service user identifier
   * @return {@code {"removed": true|false}}; requires {@code UPDATE_SELFSERVICEUSER}
   */
  @DELETE
  @Path("{userId}/totp")
  @Produces({MediaType.APPLICATION_JSON})
  public String resetAuthenticator(@PathParam("userId") Long userId) {
    context.authenticatedUser().validateHasUpdatePermission(RESOURCE_NAME_FOR_PERMISSIONS);
    // Same visibility rule as the other administration calls (office hierarchy, not deleted).
    readPlatformService.retrieveSelfServiceUserDomainForAdmin(userId);
    return "{\"removed\":" + totpService.adminReset(userId) + "}";
  }

  /**
   * Changes the state of the transaction PIN of a visible self-service user: {@code
   * command=requireReset} (unusable until the user recovers it), {@code disable} (the user cannot
   * recover it either) or {@code enable} (lifts a disable; the user must still recover it). The
   * user is told about every change. Staff can never see or set a PIN.
   *
   * @param userId self-service user identifier
   * @param command {@code requireReset}, {@code disable} or {@code enable}
   * @return {@code {"status": "...", "changed": true|false}}; requires {@code
   *     UPDATE_SELFSERVICEUSER}
   */
  @PUT
  @Path("{userId}/transaction-pin")
  @Produces({MediaType.APPLICATION_JSON})
  public String administerTransactionPin(
      @PathParam("userId") Long userId, @QueryParam("command") String command) {
    final AppUser staff = context.authenticatedUser();
    staff.validateHasUpdatePermission(RESOURCE_NAME_FOR_PERMISSIONS);
    final TransactionPinAdminCommand pinCommand =
        TransactionPinAdminCommand.of(command)
            .orElseThrow(() -> new UnrecognizedQueryParamException("command", command));
    // Same visibility rule as the other administration calls (office hierarchy, not deleted).
    final AppSelfServiceUser user =
        readPlatformService.retrieveSelfServiceUserDomainForAdmin(userId);
    final TransactionPinAdminResultData result =
        transactionPinService.administer(userId, pinCommand, staff.getId());
    if (result.changed()) {
      // The request is the staff member's: neither its language nor its address is the user's.
      transactionPinNotifier.notify(
          user,
          pinCommand.notice(),
          transactionDateUtil.getCurrentTenantLocalDateTime(),
          StepUpRequestSupport.locale(null),
          null);
    }
    return toApiJsonSerializer.serialize(result);
  }

  /**
   * Soft-deletes a visible self-service user and releases its unique username.
   *
   * @param userId self-service user identifier
   * @return serialized command result; requires {@code DELETE_SELFSERVICEUSER}
   */
  @DELETE
  @Path("{userId}")
  @Produces({MediaType.APPLICATION_JSON})
  public String delete(@PathParam("userId") Long userId) {
    context.authenticatedUser().validateHasDeletePermission(RESOURCE_NAME_FOR_PERMISSIONS);
    return toApiJsonSerializer.serialize(writePlatformService.delete(userId));
  }
}
