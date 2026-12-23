/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.faq.service;

import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Caps the help usage events one user can record per time window, so a buggy or abusive client
 * cannot flood the statistics table. Events over the cap are silently dropped (the help keeps
 * working; only the counting stops). In memory and per node: an approximate guard, not an audit.
 *
 * <p>Pure Java (no Spring) so it can be unit tested without the platform.
 */
public final class FaqEventThrottle {

  /** Events one user may record per window. */
  public static final int MAX_EVENTS = 60;

  /** Window length. */
  public static final long WINDOW_MS = 10 * 60 * 1000L;

  /** Keys kept before stale windows are swept. */
  private static final int SWEEP_AT = 10_000;

  private final ConcurrentHashMap<String, long[]> windows = new ConcurrentHashMap<>();
  private final LongSupplier clock;
  private final int maxEvents;
  private final long windowMs;

  public FaqEventThrottle() {
    this(System::currentTimeMillis, MAX_EVENTS, WINDOW_MS);
  }

  FaqEventThrottle(final LongSupplier clock, final int maxEvents, final long windowMs) {
    this.clock = clock;
    this.maxEvents = maxEvents;
    this.windowMs = windowMs;
  }

  /** True when the event may be recorded (and counts it). */
  public boolean tryAcquire(final String tenant, final Long userId) {
    final long now = clock.getAsLong();
    if (windows.size() > SWEEP_AT) {
      windows.values().removeIf(w -> now - w[0] >= windowMs);
    }
    final String key = tenant + ":" + userId;
    final long[] window =
        windows.compute(
            key,
            (k, w) -> {
              if (w == null || now - w[0] >= windowMs) {
                return new long[] {now, 1};
              }
              w[1]++;
              return w;
            });
    return window[1] <= maxEvents;
  }
}
