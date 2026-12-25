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

  private record Window(long startedAt, long count) {}

  private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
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
      windows.values().removeIf(w -> now - w.startedAt() >= windowMs);
    }
    final String key = tenant + ":" + userId;
    final Window window =
        windows.compute(
            key,
            (k, w) -> {
              if (w == null || now - w.startedAt() >= windowMs) {
                return new Window(now, 1);
              }
              // Each caller must observe its own count even when other callers acquire
              // concurrently. Saturate after the limit so a long-running window cannot overflow.
              return new Window(w.startedAt(), Math.min(w.count() + 1, (long) maxEvents + 1));
            });
    return window.count() <= maxEvents;
  }
}
