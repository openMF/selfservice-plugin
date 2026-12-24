/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.chat.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.selfservice.activity.service.ActivityLogService;
import org.apache.fineract.selfservice.chat.domain.ChatConversation;
import org.apache.fineract.selfservice.chat.exception.ChatException;
import org.apache.fineract.selfservice.support.domain.SupportDelivery.Target;
import org.apache.fineract.selfservice.support.domain.SupportRequest;
import org.apache.fineract.selfservice.support.domain.SupportTopic;
import org.apache.fineract.selfservice.support.service.SupportDeliveryService;
import org.apache.fineract.selfservice.support.service.SupportRequestRepository;
import org.apache.fineract.selfservice.support.service.SupportSettings;
import org.apache.fineract.selfservice.support.service.SupportSettingsProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ChatServiceTest {

  private static final String REQUEST_ID = "11111111-2222-4333-8444-555555555555";
  private static final SupportRequest.Contact PERSON =
      new SupportRequest.Contact("Ana", "Prueba", "ana@example.org", "5500000000", "000000009");
  private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 24, 8, 0);
  private static final ChatConversation OPENED =
      new ChatConversation(77L, "CHAT-20261224-7K3M9Q", "inbox-123", "source-1", 501L, NOW);

  @Mock private ChatwootClient chatwoot;
  @Mock private ChatConversationRepository conversations;
  @Mock private ChatSettingsProvider settingsProvider;
  @Mock private SupportRequestRepository requests;
  @Mock private SupportSettingsProvider supportSettingsProvider;
  @Mock private SupportDeliveryService deliveryService;
  @Mock private ActivityLogService activityLogService;
  @Mock private TransactionDateUtil transactionDateUtil;
  @Mock private PlatformTransactionManager transactionManager;

  private final Map<String, String> supportProperties = new HashMap<>();
  private ChatService service;

  @BeforeEach
  void setUp() throws Exception {
    ThreadLocalContextUtil.setTenant(
        new FineractPlatformTenant(1L, "default", "Default", "UTC", null));
    when(settingsProvider.current())
        .thenReturn(
            ChatSettings.fromProperties(
                Map.of(
                    "enabled", "true",
                    "apiUrl", "https://chat.example.org",
                    "inboxIdentifier", "inbox-123",
                    "maxPerHour", "3")));
    when(supportSettingsProvider.current())
        .thenAnswer(call -> SupportSettings.fromProperties(supportProperties));
    when(transactionDateUtil.getCurrentTenantLocalDateTime()).thenReturn(NOW);
    when(requests.findByRequestId(any(), anyString())).thenReturn(Optional.empty());
    when(requests.insert(any(), any())).thenReturn(77L);
    when(chatwoot.open(any(), anyString(), any(), anyString()))
        .thenReturn(new ChatwootClient.Opened("source-1", 501L));
    service =
        new ChatService(
            chatwoot,
            conversations,
            settingsProvider,
            requests,
            supportSettingsProvider,
            deliveryService,
            activityLogService,
            transactionDateUtil,
            new TransactionTemplate(transactionManager));
  }

  @AfterEach
  void clearTenant() {
    ThreadLocalContextUtil.reset();
  }

  private ChatConversation start() {
    return service.start(5L, 9L, PERSON, REQUEST_ID, "MOBILE", "es");
  }

  private static SupportRequest stored(final SupportTopic topic) {
    return new SupportRequest(
        77L, "x", REQUEST_ID, 5L, 9L, topic, "MOBILE", "es", "", "", PERSON, NOW, NOW);
  }

  @Test
  void storesTheChatBeforeItCallsChatwootAndHoldsNoLockDuringTheCall() throws Exception {
    supportProperties.put("crmEnabled", "true");
    supportProperties.put("crmUrl", "https://crm.example.org/hook");

    final ChatConversation chat = start();

    assertEquals(501L, chat.conversationId());
    final InOrder order = inOrder(transactionManager, requests, conversations, chatwoot);
    order.verify(transactionManager).getTransaction(any());
    order.verify(requests).lockUser(5L);
    order.verify(conversations).countSince(any(), any());
    order.verify(requests).insert(any(), eq(Set.of()));
    order.verify(transactionManager).commit(any());
    order.verify(chatwoot).open(any(), eq("selfservice-default-5"), any(), eq(chat.folio()));
    order.verify(transactionManager).getTransaction(any());
    order.verify(conversations).insert(77L, "inbox-123", "source-1", 501L);
    order.verify(requests).addDeliveries(eq(77L), eq(Set.of(Target.CRM)), any());
    order.verify(transactionManager).commit(any());
    verify(deliveryService).deliverSoon(77L);
  }

  @Test
  void aRepeatWaitsForTheConversationOfTheFirst() {
    when(requests.findByRequestId(5L, REQUEST_ID))
        .thenReturn(Optional.empty())
        .thenReturn(Optional.of(stored(SupportTopic.CHAT)));
    when(requests.findById(77L)).thenReturn(Optional.of(stored(SupportTopic.CHAT)));
    when(conversations.findByRequest(77L))
        .thenReturn(Optional.empty())
        .thenReturn(Optional.of(OPENED));

    assertEquals(OPENED, start());

    verify(requests, never()).insert(any(), any());
    verifyNoInteractions(chatwoot, activityLogService, deliveryService);
  }

  @Test
  void aRepeatOfAFirstThatFailedAnswers503() {
    when(requests.findByRequestId(5L, REQUEST_ID))
        .thenReturn(Optional.empty())
        .thenReturn(Optional.of(stored(SupportTopic.CHAT)));
    when(requests.findById(77L)).thenReturn(Optional.empty());

    assertEquals(503, assertThrows(ChatException.class, this::start).getHttpStatus());
    verifyNoInteractions(chatwoot);
  }

  @Test
  void overTheHourlyLimitAnswers429WithoutCallingChatwoot() {
    when(conversations.countSince(any(), any())).thenReturn(3);

    assertEquals(429, assertThrows(ChatException.class, this::start).getHttpStatus());

    verify(requests, never()).insert(any(), any());
    verifyNoInteractions(chatwoot);
  }

  @Test
  void aChatThatDoesNotOpenIsRemoved() throws Exception {
    when(chatwoot.open(any(), anyString(), any(), anyString())).thenThrow(new IOException("down"));

    assertEquals(503, assertThrows(ChatException.class, this::start).getHttpStatus());

    verify(requests).delete(77L);
    verifyNoInteractions(activityLogService, deliveryService);
  }

  @Test
  void aChatThatCannotBeCompletedIsRemovedAndKeepsItsError() {
    final var error = new DataIntegrityViolationException("no request");
    doThrow(error).when(conversations).insert(any(), any(), any(), eq(501L));
    doThrow(new IllegalStateException("database")).when(requests).delete(77L);

    assertEquals(error, assertThrows(DataIntegrityViolationException.class, this::start));

    assertTrue(error.getSuppressed()[0] instanceof IllegalStateException);
    verifyNoInteractions(activityLogService, deliveryService);
  }
}
