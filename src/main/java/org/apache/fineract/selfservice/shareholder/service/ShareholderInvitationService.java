/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.service.SelfServicePluginEmailService;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.selfservice.shareholder.domain.Shareholder;
import org.apache.fineract.selfservice.support.domain.SupportDelivery;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

/**
 * Sends each shareholder their link. What is pending is in the database: nothing is lost when the
 * mail server is down, when this node restarts, or while the tenant has it switched off.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ShareholderInvitationService {

  private static final int BATCH = 50;
  private static final int MAX_ERROR = 200;
  private static final int KEEP_ABANDONED_DAYS = 30;

  private final ShareholderRepository repository;
  private final ShareholderSettingsProvider settingsProvider;
  private final ObjectProvider<SelfServicePluginEmailService> emailService;
  private final TransactionDateUtil transactionDateUtil;

  /** First attempt, right after a company was activated. The scheduler does the rest. */
  @Async("notificationExecutor")
  public void inviteSoon() {
    inviteDue();
  }

  /** Everything due for the tenant bound to this thread. */
  public int inviteDue() {
    final ShareholderSettings settings = settingsProvider.current();
    if (!settings.enabled()) {
      return 0;
    }
    repository.releaseActivated(now());
    int sent = 0;
    for (final Long id : repository.dueInvitations(now(), BATCH)) {
      if (invite(id, settings)) {
        sent++;
      }
    }
    return sent;
  }

  /** Deletes what people who never finished had captured. */
  public void purgeAbandoned() {
    final int purged = repository.purgeAbandoned(now().minusDays(KEEP_ABANDONED_DAYS));
    if (purged > 0) {
      log.info("Deleted the data of {} shareholders who never finished", purged);
    }
  }

  private boolean invite(final Long id, final ShareholderSettings settings) {
    final String token = ShareholderTokens.next();
    final String hash = ShareholderTokens.hash(token);
    final LocalDateTime utc = now();
    // The wait grows with the attempts; this first one is replaced below.
    final Optional<Integer> attempt =
        repository.claimInvitation(
            id,
            hash,
            utc.plusDays(settings.linkDays()),
            utc,
            utc.plus(SupportDelivery.waitAfter(1)));
    if (attempt.isEmpty()) {
      return false; // another node has it
    }
    try {
      final Shareholder shareholder = repository.findById(id).orElseThrow();
      final SelfServicePluginEmailService service = emailService.getIfAvailable();
      if (service == null) {
        throw new IllegalStateException("The e-mail service is disabled");
      }
      final ShareholderMessages.Email email =
          ShareholderMessages.invitation(shareholder, settings.link(token), settings);
      service.sendTextEmail(shareholder.email(), settings.replyTo(), email.subject(), email.body());
      repository.markInvited(id, hash, transactionDateUtil.getCurrentTenantLocalDateTime());
      return true;
    } catch (Exception e) {
      fail(id, hash, attempt.get(), e);
      return false;
    }
  }

  private void fail(final Long id, final String hash, final int attempt, final Exception e) {
    final boolean last = attempt >= SupportDelivery.MAX_ATTEMPTS;
    final Throwable cause = e.getCause() == null ? e : e.getCause();
    // The message of a mail server can hold addresses: it stays in the database, not in the log.
    log.warn(
        "The invitation of shareholder {} was not sent, attempt {}{}: {}",
        id,
        attempt,
        last ? " (the last one)" : "",
        cause.getClass().getSimpleName());
    repository.markInviteError(
        id,
        hash,
        StringUtils.left(
            ShareholderSettings.OneLine.of(
                cause.getClass().getSimpleName() + ": " + cause.getMessage()),
            MAX_ERROR),
        now().plus(SupportDelivery.waitAfter(attempt)),
        last);
  }

  private static LocalDateTime now() {
    return LocalDateTime.now(ZoneOffset.UTC);
  }
}
