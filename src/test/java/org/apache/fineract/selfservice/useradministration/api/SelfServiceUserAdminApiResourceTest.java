/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.useradministration.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
import org.apache.fineract.infrastructure.core.exception.UnrecognizedQueryParamException;
import org.apache.fineract.infrastructure.core.serialization.ToApiJsonSerializer;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SelfServiceUserAdminApiResourceTest {

  private PlatformSecurityContext context;
  private AppUser staffUser;
  private AppSelfServiceUserReadPlatformService readPlatformService;
  private ToApiJsonSerializer<CommandProcessingResult> serializer;
  private TotpService totpService;
  private final TransactionPinService pinService = mock(TransactionPinService.class);
  private final TransactionPinNotifier pinNotifier = mock(TransactionPinNotifier.class);
  private SelfServiceUserAdminApiResource resource;

  @BeforeEach
  void setUp() {
    context = mock(PlatformSecurityContext.class);
    staffUser = mock(AppUser.class);
    readPlatformService = mock(AppSelfServiceUserReadPlatformService.class);
    SelfServiceUserAdminWritePlatformService writePlatformService =
        mock(SelfServiceUserAdminWritePlatformService.class);
    serializer = mock(ToApiJsonSerializer.class);
    totpService = mock(TotpService.class);
    when(context.authenticatedUser()).thenReturn(staffUser);
    resource =
        new SelfServiceUserAdminApiResource(
            context,
            readPlatformService,
            writePlatformService,
            serializer,
            totpService,
            pinService,
            pinNotifier,
            mock(org.apache.fineract.infrastructure.core.util.TransactionDateUtil.class));
  }

  @Test
  void administerTransactionPin_checksPermissionAndVisibility_thenTellsTheUser() {
    final AppSelfServiceUser user = mock(AppSelfServiceUser.class);
    final TransactionPinAdminResultData result =
        new TransactionPinAdminResultData("DISABLED", true);
    when(staffUser.getId()).thenReturn(1L);
    when(readPlatformService.retrieveSelfServiceUserDomainForAdmin(10L)).thenReturn(user);
    when(pinService.administer(10L, TransactionPinAdminCommand.DISABLE, 1L)).thenReturn(result);
    when(serializer.serialize(result)).thenReturn("result-json");

    assertEquals("result-json", resource.administerTransactionPin(10L, "disable"));

    verify(staffUser).validateHasUpdatePermission("SELFSERVICEUSER");
    verify(pinNotifier)
        .notify(eq(user), eq(TransactionPinNotifier.Change.DISABLED_BY_STAFF), any(), any(), any());
  }

  @Test
  void administerTransactionPin_isSilentWhenNothingChanged() {
    when(pinService.administer(any(), any(), any()))
        .thenReturn(new TransactionPinAdminResultData("RESET_REQUIRED", false));

    resource.administerTransactionPin(10L, "enable");

    verifyNoInteractions(pinNotifier);
  }

  @Test
  void administerTransactionPin_refusesUnknownCommandsHiddenUsersAndMissingPermission() {
    assertThrows(
        UnrecognizedQueryParamException.class,
        () -> resource.administerTransactionPin(10L, "reveal"));
    assertThrows(
        UnrecognizedQueryParamException.class, () -> resource.administerTransactionPin(10L, null));

    when(readPlatformService.retrieveSelfServiceUserDomainForAdmin(11L))
        .thenThrow(new IllegalArgumentException("not visible"));
    assertThrows(
        IllegalArgumentException.class, () -> resource.administerTransactionPin(11L, "disable"));

    org.mockito.Mockito.doThrow(new SecurityException("no permission"))
        .when(staffUser)
        .validateHasUpdatePermission("SELFSERVICEUSER");
    assertThrows(SecurityException.class, () -> resource.administerTransactionPin(10L, "disable"));

    verifyNoInteractions(pinService, pinNotifier);
  }

  @Test
  void retrieveAll_shouldRequireReadPermissionAndSerializeUsers() {
    List<AppSelfServiceUserData> users =
        List.of(
            AppSelfServiceUserData.adminInstance(
                10L, "reader", null, null, null, null, null, null, true, false, null, null, null,
                null, true));
    when(readPlatformService.retrieveAllSelfServiceUsersForAdmin()).thenReturn(users);
    when(serializer.serialize(users)).thenReturn("users-json");

    String result = resource.retrieveAll();

    assertEquals("users-json", result);
    verify(staffUser).validateHasReadPermission("SELFSERVICEUSER");
    verify(readPlatformService).retrieveAllSelfServiceUsersForAdmin();
  }

  @Test
  void retrieveOne_shouldRequireReadPermissionAndSerializeUser() {
    AppSelfServiceUserData user =
        AppSelfServiceUserData.adminInstance(
            10L, "reader", null, null, null, null, null, null, true, false, null, null, null, null,
            true);
    when(readPlatformService.retrieveSelfServiceUserForAdmin(10L)).thenReturn(user);
    when(serializer.serialize(user)).thenReturn("user-json");

    String result = resource.retrieveOne(10L);

    assertEquals("user-json", result);
    verify(staffUser).validateHasReadPermission("SELFSERVICEUSER");
    verify(readPlatformService).retrieveSelfServiceUserForAdmin(10L);
  }

  @Test
  void resetAuthenticator_shouldRequireUpdatePermissionAndCheckTheUserIsVisible() {
    when(totpService.adminReset(10L)).thenReturn(true);

    String result = resource.resetAuthenticator(10L);

    assertEquals("{\"removed\":true}", result);
    verify(staffUser).validateHasUpdatePermission("SELFSERVICEUSER");
    // same visibility rule (office hierarchy, not deleted) as the other administration calls
    verify(readPlatformService).retrieveSelfServiceUserDomainForAdmin(10L);
    verify(totpService).adminReset(10L);
  }

  @Test
  void resetAuthenticator_reportsWhenThereWasNothingToRemove() {
    when(totpService.adminReset(10L)).thenReturn(false);
    assertEquals("{\"removed\":false}", resource.resetAuthenticator(10L));
  }

  @Test
  void resetAuthenticator_withoutPermission_changesNothing() {
    org.mockito.Mockito.doThrow(new SecurityException("no permission"))
        .when(staffUser)
        .validateHasUpdatePermission("SELFSERVICEUSER");

    org.junit.jupiter.api.Assertions.assertThrows(
        SecurityException.class, () -> resource.resetAuthenticator(10L));

    org.mockito.Mockito.verifyNoInteractions(totpService);
    org.mockito.Mockito.verify(readPlatformService, org.mockito.Mockito.never())
        .retrieveSelfServiceUserDomainForAdmin(10L);
  }

  @Test
  void resetAuthenticator_forAUserTheStaffMemberCannotSee_changesNothing() {
    when(readPlatformService.retrieveSelfServiceUserDomainForAdmin(10L))
        .thenThrow(new IllegalArgumentException("not visible"));

    org.junit.jupiter.api.Assertions.assertThrows(
        IllegalArgumentException.class, () -> resource.resetAuthenticator(10L));

    org.mockito.Mockito.verifyNoInteractions(totpService);
  }
}
