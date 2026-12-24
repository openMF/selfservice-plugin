/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.selfservice.support.domain.SupportDelivery;
import org.apache.fineract.selfservice.support.service.CrmWebhookClient;
import org.apache.fineract.selfservice.support.service.SupportSettings;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileChange;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

/**
 * Sends the changes to the transaction monitoring. What is pending is in the database, so nothing
 * is lost when that system is down or this node restarts. It can receive the same event twice,
 * never zero times: the id identifies it.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ProfileSyncService {

  private static final int BATCH = 50;
  private static final int MAX_ERROR = 200;

  private final ProfileRepository repository;
  private final ProfileSettingsProvider settingsProvider;
  private final CrmWebhookClient webhookClient;

  /** First attempt, right after a change was stored. The scheduler does the rest. */
  @Async("notificationExecutor")
  public void syncSoon() {
    syncDue();
  }

  /** Everything due for the tenant bound to this thread. */
  public int syncDue() {
    int sent = 0;
    for (final ProfileRepository.Delivery delivery : repository.due(now(), BATCH)) {
      final int attempt = delivery.attempts() + 1;
      if (!repository.claim(delivery, now().plus(SupportDelivery.waitAfter(attempt)))) {
        continue; // another node has it, or it was decided meanwhile
      }
      try {
        send(delivery);
        repository.markSent(delivery, now());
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

  private void send(final ProfileRepository.Delivery delivery) throws Exception {
    final ProfileChange change = repository.findById(delivery.changeId()).orElseThrow();
    final ProfileSettings settings = settingsProvider.current();
    final SupportSettings.Crm target =
        settings
            .monitoring()
            .orElseThrow(() -> new IllegalStateException("The monitoring is not configured"));
    webhookClient.send(
        target,
        ProfileEvent.id(change),
        ProfileEvent.toJson(
            change, ThreadLocalContextUtil.getTenant().getTenantIdentifier(), settings.currency()));
  }

  private void fail(
      final ProfileRepository.Delivery delivery, final int attempt, final Exception e) {
    final boolean last = attempt >= SupportDelivery.MAX_ATTEMPTS;
    log.warn(
        "Transaction profile change {} was not sent to the monitoring, attempt {}{}: {}",
        delivery.changeId(),
        attempt,
        last ? " (the last one)" : "",
        e.getClass().getSimpleName());
    repository.markError(
        delivery,
        StringUtils.left(e.getClass().getSimpleName() + ": " + e.getMessage(), MAX_ERROR),
        last);
  }

  private static LocalDateTime now() {
    return LocalDateTime.now(ZoneOffset.UTC);
  }
}
