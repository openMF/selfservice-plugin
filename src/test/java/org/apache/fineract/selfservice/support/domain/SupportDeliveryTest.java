/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.support.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class SupportDeliveryTest {

  @Test
  void waitsLongerAfterEachAttempt() {
    assertEquals(Duration.ofMinutes(2), SupportDelivery.waitAfter(1));
    for (int attempt = 2; attempt <= SupportDelivery.MAX_ATTEMPTS; attempt++) {
      assertTrue(
          SupportDelivery.waitAfter(attempt).compareTo(SupportDelivery.waitAfter(attempt - 1))
              >= 0);
    }
    assertEquals(
        SupportDelivery.waitAfter(SupportDelivery.MAX_ATTEMPTS), SupportDelivery.waitAfter(99));
  }
}
