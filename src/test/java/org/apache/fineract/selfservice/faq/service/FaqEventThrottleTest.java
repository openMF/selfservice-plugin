/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.faq.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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

  @Test
  void concurrentRequestsObserveTheirOwnAcquisitionCount() throws Exception {
    final FaqEventThrottle throttle = new FaqEventThrottle(() -> 1_000L, 60, 100);
    final CountDownLatch start = new CountDownLatch(1);
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      final var requests = new ArrayList<Future<Boolean>>();
      for (int i = 0; i < 300; i++) {
        requests.add(
            executor.submit(
                () -> {
                  start.await();
                  return throttle.tryAcquire("default", 7L);
                }));
      }
      start.countDown();
      int accepted = 0;
      for (final Future<Boolean> request : requests) {
        if (request.get()) {
          accepted++;
        }
      }
      assertEquals(60, accepted);
    }
  }
}
