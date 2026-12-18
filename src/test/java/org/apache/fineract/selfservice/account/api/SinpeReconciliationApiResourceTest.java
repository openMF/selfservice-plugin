/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
import org.apache.fineract.infrastructure.core.exception.InvalidJsonException;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.serialization.DefaultToApiJsonSerializer;
import org.apache.fineract.infrastructure.security.exception.NoAuthorizationException;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.selfservice.account.service.SelfAccountTransferWritePlatformService;
import org.apache.fineract.selfservice.account.service.SelfServiceSinpeEnrollmentWritePlatformService;
import org.apache.fineract.useradministration.domain.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SinpeReconciliationApiResourceTest {

  private static final Long STAFF_USER_ID = 42L;

  @Mock private PlatformSecurityContext context;
  @Mock private SelfAccountTransferWritePlatformService transferWritePlatformService;
  @Mock private SelfServiceSinpeEnrollmentWritePlatformService subscriptionWritePlatformService;
  @Mock private DefaultToApiJsonSerializer<Object> toApiJsonSerializer;

  @InjectMocks private SinpeReconciliationApiResource apiResource;

  private AppUser staffUser;

  @BeforeEach
  void setUp() {
    staffUser = mock(AppUser.class);
    when(context.authenticatedUser()).thenReturn(staffUser);
    org.mockito.Mockito.lenient().when(staffUser.getId()).thenReturn(STAFF_USER_ID);
  }

  @Test
  void listPendingTransfers_requiresReadPermissionAndDelegates() {
    List<Map<String, Object>> pending = List.of(Map.of("clientReference", "CLIENT-REF-1"));
    when(transferWritePlatformService.retrievePendingSinpeTransfersForReconciliation())
        .thenReturn(pending);
    when(toApiJsonSerializer.serialize((Object) pending)).thenReturn("[{\"id\":1}]");

    String response = apiResource.listPendingTransfers();

    assertEquals("[{\"id\":1}]", response);
    verify(staffUser).validateHasReadPermission("SINPERECONCILIATION");
    verify(transferWritePlatformService).retrievePendingSinpeTransfersForReconciliation();
  }

  @Test
  void listPendingTransfers_whenUnauthorized_doesNotCallService() {
    doThrow(new NoAuthorizationException("User has no permission"))
        .when(staffUser)
        .validateHasReadPermission("SINPERECONCILIATION");

    assertThrows(NoAuthorizationException.class, () -> apiResource.listPendingTransfers());
    verifyNoInteractions(transferWritePlatformService, subscriptionWritePlatformService);
  }

  @Test
  void reconcileTransfer_withoutGatewaySucceeded_usesGatewayLookupReconciliation() {
    CommandProcessingResult expected = CommandProcessingResult.commandOnlyResult(1L);
    when(transferWritePlatformService.reconcileSinpeTransfer(
            "CLIENT-REF-1", "GW-REF-1", STAFF_USER_ID, "Checked gateway receipt"))
        .thenReturn(expected);
    when(toApiJsonSerializer.serialize(expected)).thenReturn("{\"status\":\"COMPLETED\"}");

    String response =
        apiResource.reconcileTransfer(
            "CLIENT-REF-1",
            "{\"gatewayReferenceNumber\":\"GW-REF-1\",\"notes\":\"Checked gateway receipt\"}");

    assertEquals("{\"status\":\"COMPLETED\"}", response);
    verify(staffUser).validateHasUpdatePermission("SINPERECONCILIATION");
    verify(transferWritePlatformService)
        .reconcileSinpeTransfer(
            "CLIENT-REF-1", "GW-REF-1", STAFF_USER_ID, "Checked gateway receipt");
  }

  @Test
  void reconcileTransfer_withGatewaySucceeded_usesExplicitOutcomeReconciliation() {
    CommandProcessingResult expected = CommandProcessingResult.commandOnlyResult(2L);
    when(transferWritePlatformService.reconcileSinpeTransferOutcome(
            "CLIENT-REF-2",
            true,
            "GW-REF-2",
            "{\"successful\":true}",
            STAFF_USER_ID,
            "Verified on bank portal"))
        .thenReturn(expected);
    when(toApiJsonSerializer.serialize(expected)).thenReturn("{\"status\":\"COMPLETED\"}");

    String response =
        apiResource.reconcileTransfer(
            "CLIENT-REF-2",
            "{\"gatewaySucceeded\":true,\"gatewayReferenceNumber\":\"GW-REF-2\","
                + "\"gatewayResponseJson\":{\"successful\":true},"
                + "\"notes\":\"Verified on bank portal\"}");

    assertEquals("{\"status\":\"COMPLETED\"}", response);
    verify(staffUser).validateHasUpdatePermission("SINPERECONCILIATION");
    verify(transferWritePlatformService)
        .reconcileSinpeTransferOutcome(
            "CLIENT-REF-2",
            true,
            "GW-REF-2",
            "{\"successful\":true}",
            STAFF_USER_ID,
            "Verified on bank portal");
  }

  @Test
  void reconcileTransfer_rejectsMalformedJson() {
    assertThrows(
        InvalidJsonException.class, () -> apiResource.reconcileTransfer("CLIENT-REF-3", "{bad"));
    verify(staffUser).validateHasUpdatePermission("SINPERECONCILIATION");
    verifyNoInteractions(transferWritePlatformService);
  }

  @Test
  void listPendingSubscriptions_requiresReadPermissionAndDelegates() {
    List<Map<String, Object>> pending = List.of(Map.of("operationReference", "OP-REF-1"));
    when(subscriptionWritePlatformService.retrievePendingSubscriptionOperationsForReconciliation())
        .thenReturn(pending);
    when(toApiJsonSerializer.serialize((Object) pending)).thenReturn("[{\"op\":1}]");

    String response = apiResource.listPendingSubscriptions();

    assertEquals("[{\"op\":1}]", response);
    verify(staffUser).validateHasReadPermission("SINPERECONCILIATION");
    verify(subscriptionWritePlatformService)
        .retrievePendingSubscriptionOperationsForReconciliation();
  }

  @Test
  void reconcileSubscription_withVerifyWithGateway_delegatesToVerification() {
    CommandProcessingResult expected = CommandProcessingResult.commandOnlyResult(3L);
    when(subscriptionWritePlatformService.verifyAndReconcileSubscriptionOperation(
            "OP-REF-1", STAFF_USER_ID, "Verify via /phone"))
        .thenReturn(expected);
    when(toApiJsonSerializer.serialize(expected)).thenReturn("{\"status\":\"COMPLETED\"}");

    String response =
        apiResource.reconcileSubscription(
            "OP-REF-1", "{\"verifyWithGateway\":true,\"notes\":\"Verify via /phone\"}");

    assertEquals("{\"status\":\"COMPLETED\"}", response);
    verify(staffUser).validateHasUpdatePermission("SINPERECONCILIATION");
    verify(subscriptionWritePlatformService)
        .verifyAndReconcileSubscriptionOperation("OP-REF-1", STAFF_USER_ID, "Verify via /phone");
  }

  @Test
  void reconcileSubscription_withGatewaySucceeded_delegatesToManualOutcome() {
    CommandProcessingResult expected = CommandProcessingResult.commandOnlyResult(4L);
    when(subscriptionWritePlatformService.reconcileSubscriptionOperation(
            "OP-REF-2", false, STAFF_USER_ID, "Confirmed rejected in SINPE console"))
        .thenReturn(expected);
    when(toApiJsonSerializer.serialize(expected)).thenReturn("{\"status\":\"FAILED\"}");

    String response =
        apiResource.reconcileSubscription(
            "OP-REF-2",
            "{\"gatewaySucceeded\":false,\"notes\":\"Confirmed rejected in SINPE console\"}");

    assertEquals("{\"status\":\"FAILED\"}", response);
    verify(staffUser).validateHasUpdatePermission("SINPERECONCILIATION");
    verify(subscriptionWritePlatformService)
        .reconcileSubscriptionOperation(
            "OP-REF-2", false, STAFF_USER_ID, "Confirmed rejected in SINPE console");
  }

  @Test
  void reconcileSubscription_withoutOutcomeOrVerifyFlag_throwsValidationError() {
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> apiResource.reconcileSubscription("OP-REF-3", "{\"notes\":\"missing mode\"}"));
    verify(staffUser).validateHasUpdatePermission("SINPERECONCILIATION");
    verify(subscriptionWritePlatformService, org.mockito.Mockito.never())
        .reconcileSubscriptionOperation(
            any(), org.mockito.ArgumentMatchers.anyBoolean(), any(), any());
  }
}
