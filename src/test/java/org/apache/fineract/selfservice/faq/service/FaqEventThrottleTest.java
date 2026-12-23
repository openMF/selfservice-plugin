/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.faq.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class FaqEventThrottleTest {

  @Test
  void capsEventsPerUserAndWindow() {
    final AtomicLong now = new AtomicLong(1_000);
    final FaqEventThrottle throttle = new FaqEventThrottle(now::get, 3, 100);
    assertTrue(throttle.tryAcquire("default", 7L));
    assertTrue(throttle.tryAcquire("default", 7L));
    assertTrue(throttle.tryAcquire("default", 7L));
    assertFalse(throttle.tryAcquire("default", 7L));
    // Other users and other tenants have their own window.
    assertTrue(throttle.tryAcquire("default", 8L));
    assertTrue(throttle.tryAcquire("other", 7L));
    // A new window starts after windowMs.
    now.addAndGet(100);
    assertTrue(throttle.tryAcquire("default", 7L));
  }
}
