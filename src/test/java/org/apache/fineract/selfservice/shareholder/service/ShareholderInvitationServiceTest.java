/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.apache.fineract.infrastructure.core.service.SelfServicePluginEmailService;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.selfservice.shareholder.domain.Shareholder;
import org.apache.fineract.selfservice.support.domain.SupportDelivery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

class ShareholderInvitationServiceTest {

  private static final String EMAIL = "ana@example.org";

  private final ShareholderRepository repository = mock(ShareholderRepository.class);
  private final ShareholderSettingsProvider settings = mock(ShareholderSettingsProvider.class);
  private final SelfServicePluginEmailService mail = mock(SelfServicePluginEmailService.class);

  @SuppressWarnings("unchecked")
  private final ObjectProvider<SelfServicePluginEmailService> mailProvider =
      mock(ObjectProvider.class);

  private final ShareholderInvitationService service =
      new ShareholderInvitationService(
          repository, settings, mailProvider, mock(TransactionDateUtil.class));

  @BeforeEach
  void setUp() {
    useSettings("true");
    when(mailProvider.getIfAvailable()).thenReturn(mail);
    when(repository.dueInvitations(any(), anyInt())).thenReturn(List.of(1L));
    when(repository.findById(1L)).thenReturn(Optional.of(shareholder()));
    claimed(1);
  }

  @Test
  void sendsTheLinkAndStoresOnlyItsHash() {
    assertEquals(1, service.inviteDue());

    final ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
    verify(mail).sendTextEmail(eq(EMAIL), any(), anyString(), body.capture());
    final ArgumentCaptor<String> hash = ArgumentCaptor.forClass(String.class);
    verify(repository).markInvited(eq(1L), hash.capture(), any());
    final String token = body.getValue().split("#accionista/")[1].split("\\s")[0];
    assertEquals(ShareholderTokens.hash(token), hash.getValue());
  }

  @Test
  void switchedOffItLeavesEverythingWaiting() {
    useSettings("false");

    assertEquals(0, service.inviteDue());

    verifyNoInteractions(repository, mail);
  }

  @Test
  void whatAnotherNodeTookIsNotSentAgain() {
    when(repository.claimInvitation(anyLong(), anyString(), any(), any(), any()))
        .thenReturn(Optional.empty());

    assertEquals(0, service.inviteDue());

    verifyNoInteractions(mail);
  }

  @Test
  void aFailureWaitsForTheNextAttemptUntilTheLastOne() {
    doThrow(new IllegalStateException("mail server down"))
        .when(mail)
        .sendTextEmail(anyString(), any(), anyString(), anyString());

    service.inviteDue();
    verify(repository)
        .markInviteError(eq(1L), anyString(), contains("mail server down"), any(), eq(false));

    claimed(SupportDelivery.MAX_ATTEMPTS);
    service.inviteDue();
    verify(repository).markInviteError(eq(1L), anyString(), anyString(), any(), eq(true));
    verify(repository, never()).markInvited(anyLong(), anyString(), any());
  }

  @Test
  void whatWasAbandonedIsDeletedThirtyDaysAfterTheLink() {
    service.purgeAbandoned();

    final ArgumentCaptor<LocalDateTime> before = ArgumentCaptor.forClass(LocalDateTime.class);
    verify(repository).purgeAbandoned(before.capture());
    final LocalDateTime limit = LocalDateTime.now(java.time.ZoneOffset.UTC).minusDays(30);
    assertTrue(!before.getValue().isAfter(limit));
    assertTrue(before.getValue().isAfter(limit.minusMinutes(5)));
  }

  private void claimed(final int attempt) {
    when(repository.claimInvitation(anyLong(), anyString(), any(), any(), any()))
        .thenReturn(Optional.of(attempt));
  }

  private void useSettings(final String enabled) {
    when(settings.current())
        .thenReturn(
            ShareholderSettings.fromProperties(
                Map.of(
                    "enabled", enabled,
                    "portalUrl", "https://portal.example.org/",
                    "institutionName", "Banco de Prueba")));
  }

  private static Shareholder shareholder() {
    return new Shareholder(
        1L,
        "ACC-1",
        10L,
        "EMPRESA DE PRUEBA",
        "ANA PRUEBA",
        new BigDecimal("50.50"),
        "5500001234",
        EMAIL,
        Shareholder.Status.DECLARED,
        LocalDateTime.of(2026, 12, 26, 10, 0),
        "PENDING",
        null,
        null,
        0,
        null,
        null,
        null,
        null,
        null,
        null,
        null);
  }
}
