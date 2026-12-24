/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.support.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.selfservice.activity.domain.ActivityOutcome;
import org.apache.fineract.selfservice.activity.domain.ActivityType;
import org.apache.fineract.selfservice.activity.service.ActivityLogService;
import org.apache.fineract.selfservice.support.SupportRequests;
import org.apache.fineract.selfservice.support.domain.SupportDelivery.Target;
import org.apache.fineract.selfservice.support.domain.SupportRequest;
import org.apache.fineract.selfservice.support.domain.SupportTopic;
import org.apache.fineract.selfservice.support.exception.SupportException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SupportRequestServiceTest {

  private static final SupportRequestService.Draft DRAFT =
      new SupportRequestService.Draft(
          "11111111-2222-4333-8444-555555555555",
          SupportTopic.UNE,
          "MOBILE",
          "es",
          "Cargo",
          "No lo reconozco");

  @Mock private SupportRequestRepository repository;
  @Mock private SupportSettingsProvider settingsProvider;
  @Mock private SupportDeliveryService deliveryService;
  @Mock private ActivityLogService activityLogService;
  @Mock private TransactionDateUtil transactionDateUtil;
  @Mock private PlatformTransactionManager transactionManager;

  private final Map<String, String> properties = new HashMap<>();
  private SupportRequestService service;

  @BeforeEach
  void setUp() {
    properties.put("enabled", "true");
    properties.put("uneEmail", "une@example.org");
    when(settingsProvider.current()).thenAnswer(call -> SupportSettings.fromProperties(properties));
    when(transactionDateUtil.getCurrentTenantLocalDateTime())
        .thenReturn(LocalDateTime.of(2026, 12, 24, 0, 39));
    when(repository.findByRequestId(any(), anyString())).thenReturn(Optional.empty());
    when(repository.insert(any(), any())).thenReturn(77L);
    service =
        new SupportRequestService(
            repository,
            settingsProvider,
            deliveryService,
            activityLogService,
            transactionDateUtil,
            new TransactionTemplate(transactionManager));
  }

  private SupportRequest submit(final String email) {
    return service.submit(
        5L,
        9L,
        new SupportRequest.Contact("Ana", "Prueba", email, "5500000000", "000000009"),
        DRAFT);
  }

  @Test
  void storesTheRequestWritesTheActivityAndSendsIt() {
    final SupportRequest request = submit("ana@example.org");
    assertTrue(request.folio().startsWith("UNE-20261224-"));
    verify(repository).insert(any(), eq(Set.of(Target.AREA_EMAIL, Target.CUSTOMER_EMAIL)));
    verify(activityLogService)
        .record(
            ActivityType.SUPPORT_REQUEST_SENT,
            ActivityOutcome.SUCCESS,
            5L,
            9L,
            Map.of("folio", request.folio(), "topic", "UNE"));
    verify(deliveryService).deliverSoon(77L);
  }

  @Test
  void theCrmGetsTheEventOnlyWhenItIsConfigured() {
    properties.put("crmEnabled", "true");
    properties.put("crmUrl", "https://crm.example.org/hook");
    submit(null);
    verify(repository).insert(any(), eq(Set.of(Target.AREA_EMAIL, Target.CRM)));
  }

  @Test
  void aRepeatedRequestReturnsTheSameFolio() {
    final SupportRequest first = SupportRequests.sample(null, "es", "Cargo", "No lo reconozco");
    when(repository.findByRequestId(5L, DRAFT.requestId())).thenReturn(Optional.of(first));
    assertEquals(first.folio(), submit(null).folio());
    verify(repository, never()).insert(any(), any());
    verifyNoInteractions(activityLogService, deliveryService);
  }

  @Test
  void anAreaThatIsOffAnswersUnavailable() {
    properties.put("enabled", "false");
    assertEquals(400, assertThrows(SupportException.class, () -> submit(null)).getHttpStatus());
    verify(repository, never()).insert(any(), any());
  }

  @Test
  void overTheHourlyLimitAnswers429() {
    when(repository.countSince(any(), any())).thenReturn(5);
    assertEquals(429, assertThrows(SupportException.class, () -> submit(null)).getHttpStatus());
    verify(repository, never()).insert(any(), any());
  }

  @Test
  void countsAndStoresUnderTheLockOfTheUser() {
    submit(null);
    final InOrder order = inOrder(transactionManager, repository);
    order.verify(transactionManager).getTransaction(any());
    order.verify(repository).lockUser(5L);
    order.verify(repository).countSince(any(), any());
    order.verify(repository).insert(any(), any());
    order.verify(transactionManager).commit(any());
  }

  @Test
  void aRepeatThatArrivesAtTheSameTimeReturnsTheFirstOneEvenAtTheLimit() {
    final SupportRequest first = SupportRequests.sample(null, "es", "Cargo", "No lo reconozco");
    when(repository.findByRequestId(5L, DRAFT.requestId()))
        .thenReturn(Optional.empty())
        .thenReturn(Optional.of(first));
    when(repository.countSince(any(), any())).thenReturn(5);
    assertEquals(first.folio(), submit(null).folio());
    verify(repository, never()).insert(any(), any());
    verifyNoInteractions(activityLogService, deliveryService);
  }

  @Test
  void anUnknownFolioIsNotFound() {
    when(repository.findByFolio(any(), anyString())).thenReturn(Optional.empty());
    for (final String folio : new String[] {null, "x", "UNE-20261224-7K3M9Q"}) {
      assertEquals(
          404, assertThrows(SupportException.class, () -> service.find(5L, folio)).getHttpStatus());
    }
  }
}
