/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.faq.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.fineract.selfservice.faq.data.FaqCatalogData;
import org.apache.fineract.selfservice.faq.data.FaqEventType;
import org.apache.fineract.selfservice.faq.data.FaqStatsData;
import org.apache.fineract.template.domain.Template;
import org.apache.fineract.template.domain.TemplateEntity;
import org.apache.fineract.template.domain.TemplateRepository;
import org.apache.fineract.template.domain.TemplateType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

class SelfServiceFaqServiceTest {

  private TemplateRepository templates;
  private FaqEventRepository events;
  private SelfServiceFaqService service;

  private static Template template(final String name, final String text) {
    final Template template = mock(Template.class);
    when(template.getName()).thenReturn(name);
    when(template.getText()).thenReturn(text);
    return template;
  }

  @BeforeEach
  void setUp() {
    templates = mock(TemplateRepository.class);
    events = mock(FaqEventRepository.class);
    final List<Template> rows =
        List.of(
            template("SELF_SERVICE_MOBILE_FAQ_QUESTION_1", "¿Cómo descargo la app?"),
            template("SELF_SERVICE_MOBILE_FAQ_RESPONSE_1", "Desde la tienda."),
            template("SELF_SERVICE_MOBILE_FAQ_QUESTION_1_EN", "How do I download the app?"),
            template("SELF_SERVICE_TRANSACTION_PIN_CHANGED_SMS", "not a question"));
    when(templates.findByEntityAndType(TemplateEntity.CLIENT, TemplateType.SMS)).thenReturn(rows);
    service = new SelfServiceFaqService(templates, events, new FaqEventThrottle(() -> 0L, 2, 1000));
  }

  @Test
  void catalogReadsTheTenantTemplatesInTheAskedLanguage() {
    final FaqCatalogData en = service.catalog("MOBILE", "en-US");
    assertEquals("MOBILE", en.getChannel());
    assertEquals("EN", en.getLanguage());
    assertEquals(1, en.getItems().size());
    assertEquals("How do I download the app?", en.getItems().get(0).getQuestion());
    assertEquals("Desde la tienda.", en.getItems().get(0).getAnswer());
    assertTrue(service.catalog("WEB", "es").getItems().isEmpty());
  }

  @Test
  void viewOfAPublishedQuestionIsStoredWithItsNumberOnly() {
    assertTrue(
        service.record("default", 5L, "MOBILE", FaqEventType.VIEW, "MOBILE_1", null, null, "es"));
    verify(events)
        .insert(
            eq("MOBILE"),
            eq(FaqEventType.VIEW),
            eq(1),
            isNull(),
            isNull(),
            eq("ES"),
            any(LocalDateTime.class));
  }

  @Test
  void unknownQuestionsAreNotStored() {
    assertFalse(
        service.record("default", 5L, "MOBILE", FaqEventType.VIEW, "MOBILE_9", null, null, "es"));
    assertFalse(
        service.record("default", 5L, "MOBILE", FaqEventType.HELPFUL, "WEB_1", null, null, "es"));
    assertFalse(
        service.record("default", 5L, "MOBILE", FaqEventType.VIEW, "MOBILE_x", null, null, "es"));
    verify(events, never()).insert(any(), any(), any(), any(), any(), any(), any());
  }

  @Test
  void searchesAreNormalizedAndAnonymized() {
    assertTrue(
        service.record(
            "default",
            5L,
            "MOBILE",
            FaqEventType.SEARCH,
            null,
            "¿Transferir a 5512345678?",
            0,
            "es"));
    verify(events)
        .insert(
            eq("MOBILE"),
            eq(FaqEventType.SEARCH),
            isNull(),
            eq("transferir a #"),
            eq(0),
            eq("ES"),
            any(LocalDateTime.class));
    assertFalse(service.record("default", 5L, "MOBILE", FaqEventType.SEARCH, null, "??", 0, "es"));
  }

  @Test
  void eventsOverTheThrottleAreDropped() {
    assertTrue(service.record("t", 1L, "MOBILE", FaqEventType.VIEW, "MOBILE_1", null, null, null));
    assertTrue(service.record("t", 1L, "MOBILE", FaqEventType.VIEW, "MOBILE_1", null, null, null));
    assertFalse(service.record("t", 1L, "MOBILE", FaqEventType.VIEW, "MOBILE_1", null, null, null));
    verify(events, times(2)).insert(any(), any(), any(), any(), any(), any(), any());
  }

  @Test
  void oldEventsArePurgedOncePerDayAndTenant() {
    service.record("t", 1L, "MOBILE", FaqEventType.VIEW, "MOBILE_1", null, null, null);
    service.record("t", 2L, "MOBILE", FaqEventType.VIEW, "MOBILE_1", null, null, null);
    verify(events, times(1)).deleteOlderThan(any(LocalDateTime.class));
  }

  @Test
  void failedPurgeIsRetriedOnTheNextEvent() {
    when(events.deleteOlderThan(any(LocalDateTime.class)))
        .thenThrow(new IllegalStateException("database unavailable"))
        .thenReturn(0);

    assertThrows(
        IllegalStateException.class,
        () -> service.record("t", 1L, "MOBILE", FaqEventType.VIEW, "MOBILE_1", null, null, null));
    assertTrue(service.record("t", 2L, "MOBILE", FaqEventType.VIEW, "MOBILE_1", null, null, null));
    verify(events, times(2)).deleteOlderThan(any(LocalDateTime.class));
  }

  @Test
  void rolledBackPurgeIsRetriedAndCommittedPurgeIsRemembered() {
    TransactionSynchronizationManager.initSynchronization();
    try {
      service.record("t", 1L, "MOBILE", FaqEventType.VIEW, "MOBILE_1", null, null, null);
      // No afterCommit callback runs for a rollback.
      TransactionSynchronizationUtils.triggerAfterCompletion(
          TransactionSynchronization.STATUS_ROLLED_BACK);
    } finally {
      TransactionSynchronizationManager.clearSynchronization();
    }
    TransactionSynchronizationManager.initSynchronization();
    try {
      service.record("t", 2L, "MOBILE", FaqEventType.VIEW, "MOBILE_1", null, null, null);
      TransactionSynchronizationUtils.triggerAfterCommit();
      TransactionSynchronizationUtils.triggerAfterCompletion(
          TransactionSynchronization.STATUS_COMMITTED);
    } finally {
      TransactionSynchronizationManager.clearSynchronization();
    }
    service.record("t", 3L, "MOBILE", FaqEventType.VIEW, "MOBILE_1", null, null, null);
    verify(events, times(2)).deleteOlderThan(any(LocalDateTime.class));
  }

  @Test
  void statsJoinTheQuestionTextAndKeepRetiredNumbers() {
    when(events.questionCounts(eq("MOBILE"), any(LocalDateTime.class), eq(10)))
        .thenReturn(
            List.of(
                new FaqEventRepository.QuestionCounts(1, 12, 3, 1),
                new FaqEventRepository.QuestionCounts(4, 2, 0, 0)));
    when(events.searches(eq("MOBILE"), any(LocalDateTime.class), anyInt(), anyBoolean()))
        .thenReturn(List.of(new FaqStatsData.SearchUsage("credito", 4, 4)));
    final FaqStatsData stats = service.stats("MOBILE", 30, 10);
    assertEquals(30, stats.getDays());
    assertEquals("¿Cómo descargo la app?", stats.getQuestions().get(0).getQuestion());
    assertEquals(12, stats.getQuestions().get(0).getViews());
    assertNull(stats.getQuestions().get(1).getQuestion());
    assertEquals("MOBILE_4", stats.getQuestions().get(1).getKey());
    assertEquals("credito", stats.getUnanswered().get(0).getQuery());
  }
}
