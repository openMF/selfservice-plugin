/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.service;

import java.util.Arrays;
import java.util.Optional;
import org.apache.fineract.selfservice.transactionpin.event.TransactionPinEvent;

/** What staff can do to a user's transaction PIN. None of them reads or sets a PIN. */
public enum TransactionPinAdminCommand {
  /** The PIN stops working until the user recovers it with a one-time code. */
  REQUIRE_RESET(
      "requireReset",
      TransactionPinEvent.Type.RESET_REQUIRED_BY_STAFF,
      TransactionPinNotifier.Change.RESET_REQUIRED_BY_STAFF),
  /** The PIN stops working and the user cannot recover it. */
  DISABLE(
      "disable",
      TransactionPinEvent.Type.DISABLED_BY_STAFF,
      TransactionPinNotifier.Change.DISABLED_BY_STAFF),
  /** Lifts a disable; the user still has to recover the PIN, the old one never works again. */
  ENABLE(
      "enable",
      TransactionPinEvent.Type.ENABLED_BY_STAFF,
      TransactionPinNotifier.Change.ENABLED_BY_STAFF);

  private final String parameter;
  private final TransactionPinEvent.Type event;
  private final TransactionPinNotifier.Change notice;

  TransactionPinAdminCommand(
      final String parameter,
      final TransactionPinEvent.Type event,
      final TransactionPinNotifier.Change notice) {
    this.parameter = parameter;
    this.event = event;
    this.notice = notice;
  }

  /** The command of a {@code ?command=} value. */
  public static Optional<TransactionPinAdminCommand> of(final String parameter) {
    return Arrays.stream(values()).filter(c -> c.parameter.equals(parameter)).findFirst();
  }

  TransactionPinEvent.Type event() {
    return event;
  }

  public TransactionPinNotifier.Change notice() {
    return notice;
  }
}
