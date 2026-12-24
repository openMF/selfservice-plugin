/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.support.domain;

import java.time.Duration;
import java.util.List;

/**
 * One thing to send for a request. Each target has its own row, attempts and result, so a CRM that
 * is down never delays or repeats an e-mail.
 */
public record SupportDelivery(Long id, Long requestId, Target target, int attempts) {

  public enum Target {
    /** The message, to the mailbox of the area. */
    AREA_EMAIL,
    /** The acknowledgement with the folio, to the person. */
    CUSTOMER_EMAIL,
    /** The event, to the CRM webhook. */
    CRM
  }

  public enum Status {
    PENDING,
    SENT,
    /** Every attempt failed: somebody has to look at it. */
    FAILED
  }

  /** Wait after each attempt; about two and a half days in total. */
  private static final List<Duration> WAITS =
      List.of(
          Duration.ofMinutes(2),
          Duration.ofMinutes(5),
          Duration.ofMinutes(15),
          Duration.ofHours(1),
          Duration.ofHours(4),
          Duration.ofHours(12),
          Duration.ofHours(24),
          Duration.ofHours(24));

  public static final int MAX_ATTEMPTS = WAITS.size();

  /** How long to wait before trying again after attempt number {@code attempt} (from 1). */
  public static Duration waitAfter(final int attempt) {
    return WAITS.get(Math.max(1, Math.min(attempt, MAX_ATTEMPTS)) - 1);
  }
}
