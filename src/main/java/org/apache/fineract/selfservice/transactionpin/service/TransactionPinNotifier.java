/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.fineract.selfservice.notification.NotificationContext;
import org.apache.fineract.selfservice.notification.NotificationCooldownCache;
import org.apache.fineract.selfservice.notification.SelfServiceNotificationEvent;
import org.apache.fineract.selfservice.stepup.domain.StepUpChannel;
import org.apache.fineract.selfservice.stepup.service.StepUpContact;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Tells the user that their transaction PIN was set, changed or recovered (FR-06, FR-07), so a
 * change they did not make is noticed. The message never contains the PIN. Delivery failures never
 * fail the operation that already committed.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class TransactionPinNotifier {

  /** What happened to the PIN. */
  public enum Change {
    ENROLLED("configuraste tu NIP de transacciones", "you set up your transaction PIN"),
    CHANGED("cambiaste tu NIP de transacciones", "you changed your transaction PIN"),
    RECOVERED("restableciste tu NIP de transacciones", "you reset your transaction PIN"),
    RESET_REQUIRED_BY_STAFF(
        "tu institución pidió que restablezcas tu NIP de transacciones",
        "your institution requires you to reset your transaction PIN"),
    DISABLED_BY_STAFF(
        "tu institución deshabilitó tu NIP de transacciones",
        "your institution disabled your transaction PIN"),
    ENABLED_BY_STAFF(
        "tu institución volvió a habilitar tu NIP de transacciones; restablécelo para usarlo",
        "your institution enabled your transaction PIN again; reset it to use it");

    private final String spanish;
    private final String english;

    Change(final String spanish, final String english) {
      this.spanish = spanish;
      this.english = english;
    }

    String label(final Locale locale) {
      return locale != null && "en".equals(locale.getLanguage()) ? english : spanish;
    }
  }

  private static final SelfServiceNotificationEvent.Type TYPE =
      SelfServiceNotificationEvent.Type.TRANSACTION_PIN_CHANGED;

  private final ApplicationEventPublisher eventPublisher;
  private final NotificationCooldownCache cooldownCache;

  public void notify(
      final AppSelfServiceUser user,
      final Change change,
      final LocalDateTime occurredAt,
      final Locale locale,
      final String ipAddress) {
    try {
      final StepUpContact contact = StepUpContact.from(user);
      final boolean email = contact.supports(StepUpChannel.EMAIL);
      if (!email && !contact.supports(StepUpChannel.SMS)) {
        log.warn("No channel to notify the transaction PIN change of userId={}", user.getId());
        return;
      }
      final Map<String, Object> contextData = new HashMap<>();
      contextData.put("pinEvent", change.label(locale));
      contextData.put("occurredAt", occurredAt == null ? "" : occurredAt.toString());
      final SelfServiceNotificationEvent event =
          SelfServiceNotificationEvent.withTenantContext(
              this,
              TYPE,
              contact.userId(),
              contact.firstName(),
              contact.lastName(),
              contact.username(),
              email ? contact.email() : null,
              email ? null : contact.mobile(),
              email,
              ipAddress,
              locale,
              contextData);
      // Security notices are never swallowed by the per-type cooldown.
      cooldownCache.release(NotificationCooldownCache.keyFor(TYPE, contact.userId()));
      try (NotificationContext.Scope ignored = NotificationContext.bind(TYPE.name())) {
        eventPublisher.publishEvent(event);
      }
    } catch (RuntimeException e) {
      log.error(
          "Transaction PIN notification failed for userId={}: {}",
          user.getId(),
          e.getClass().getSimpleName());
    }
  }
}
