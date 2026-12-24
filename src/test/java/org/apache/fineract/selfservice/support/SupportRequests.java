/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.support;

import java.time.LocalDateTime;
import org.apache.fineract.selfservice.support.domain.SupportRequest;
import org.apache.fineract.selfservice.support.domain.SupportTopic;

/** A made-up request for the tests. */
public final class SupportRequests {

  private SupportRequests() {}

  public static SupportRequest sample(
      final String email, final String language, final String subject, final String message) {
    return new SupportRequest(
        1L,
        "UNE-20261224-7K3M9Q",
        "11111111-2222-4333-8444-555555555555",
        5L,
        9L,
        SupportTopic.UNE,
        "MOBILE",
        language,
        subject,
        message,
        new SupportRequest.Contact("Ana", "Prueba", email, "5500000000", "000000009"),
        LocalDateTime.of(2026, 12, 24, 0, 39),
        LocalDateTime.of(2026, 12, 24, 6, 39));
  }
}
