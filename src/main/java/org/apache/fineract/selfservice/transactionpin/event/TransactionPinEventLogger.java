/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.event;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Writes PIN security events to the audit log; the event has no secret to leak. */
@Component
@Slf4j
public class TransactionPinEventLogger {

  @EventListener
  public void onTransactionPinEvent(final TransactionPinEvent event) {
    log.info(
        "TRANSACTION_PIN {} userId={} challengeId={} reason={} at={} ip={}",
        event.type(),
        event.userId(),
        event.challengeId(),
        event.reason(),
        event.occurredAt(),
        event.ipAddress());
  }
}
