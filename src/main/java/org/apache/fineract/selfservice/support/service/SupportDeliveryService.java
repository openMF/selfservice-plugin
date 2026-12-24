/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.support.service;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.service.SelfServicePluginEmailService;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.selfservice.chat.domain.ChatConversation;
import org.apache.fineract.selfservice.chat.service.ChatConversationRepository;
import org.apache.fineract.selfservice.support.domain.SupportDelivery;
import org.apache.fineract.selfservice.support.domain.SupportRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

/**
 * Sends what a request still owes: the e-mail to the area, the acknowledgement and the CRM event.
 * Everything pending is in the database, so nothing is lost when a mail server or the CRM is down,
 * or when this node restarts. A target can receive the same thing twice (never zero times): the
 * folio identifies it.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class SupportDeliveryService {

  private static final int BATCH = 50;
  private static final int MAX_ERROR = 200;

  private final SupportRequestRepository repository;
  private final SupportSettingsProvider settingsProvider;
  private final ObjectProvider<SelfServicePluginEmailService> emailService;
  private final CrmWebhookClient crmClient;
  private final ChatConversationRepository conversations;

  /** First attempt, right after the request was stored. The scheduler does the rest. */
  @Async("notificationExecutor")
  public void deliverSoon(final Long requestId) {
    deliver(repository.dueOf(requestId, now()));
  }

  /** Everything due for the tenant bound to this thread. */
  public int deliverDue() {
    return deliver(repository.due(now(), BATCH));
  }

  private int deliver(final List<SupportDelivery> deliveries) {
    int sent = 0;
    for (final SupportDelivery delivery : deliveries) {
      final int attempt = delivery.attempts() + 1;
      if (!repository.claim(delivery, now().plus(SupportDelivery.waitAfter(attempt)))) {
        continue; // another node has it
      }
      try {
        send(delivery);
        repository.markSent(delivery.id(), now());
        sent++;
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return sent;
      } catch (Exception e) {
        fail(delivery, attempt, e);
      }
    }
    return sent;
  }

  private void send(final SupportDelivery delivery) throws IOException, InterruptedException {
    final SupportRequest request =
        repository
            .findById(delivery.requestId())
            .orElseThrow(() -> new IllegalStateException("The request no longer exists"));
    final SupportSettings settings = settingsProvider.current();
    switch (delivery.target()) {
      case AREA_EMAIL ->
          email(
              areaEmail(settings, request),
              request.contact().email(),
              SupportMessages.forArea(request));
      case CUSTOMER_EMAIL ->
          email(
              request.contact().email(),
              areaEmail(settings, request),
              SupportMessages.forCustomer(request));
      case CRM -> {
        final SupportSettings.Crm crm =
            settings
                .crm()
                .orElseThrow(() -> new IllegalStateException("The CRM is not configured"));
        crmClient.send(
            crm,
            request.folio(),
            CrmEvent.toJson(
                request,
                ThreadLocalContextUtil.getTenant().getTenantIdentifier(),
                crm.includeMessage(),
                conversations
                    .findByRequest(request.id())
                    .map(ChatConversation::conversationId)
                    .orElse(null)));
      }
    }
  }

  private static String areaEmail(final SupportSettings settings, final SupportRequest request) {
    return settings
        .emailOf(request.topic())
        .orElseThrow(() -> new IllegalStateException("The area has no mailbox"));
  }

  private void email(final String to, final String replyTo, final SupportMessages.Email email) {
    final SelfServicePluginEmailService service = emailService.getIfAvailable();
    if (service == null) {
      throw new IllegalStateException("The e-mail service is disabled");
    }
    service.sendTextEmail(to, replyTo, email.subject(), email.body());
  }

  private void fail(final SupportDelivery delivery, final int attempt, final Exception e) {
    final boolean last = attempt >= SupportDelivery.MAX_ATTEMPTS;
    final Throwable cause = e.getCause() == null ? e : e.getCause();
    final String error =
        StringUtils.left(
            SupportMessages.oneLine(cause.getClass().getSimpleName() + ": " + cause.getMessage()),
            MAX_ERROR);
    // The message of a mail server can hold addresses: it stays in the database, not in the log.
    if (last) {
      log.error(
          "Support delivery {} ({}) failed for good after {} attempts: {}",
          delivery.id(),
          delivery.target(),
          attempt,
          cause.getClass().getSimpleName());
    } else {
      log.warn(
          "Support delivery {} ({}) failed, attempt {}: {}",
          delivery.id(),
          delivery.target(),
          attempt,
          cause.getClass().getSimpleName());
    }
    repository.markError(delivery.id(), error, last);
  }

  private static LocalDateTime now() {
    return LocalDateTime.now(ZoneOffset.UTC);
  }
}
