/**
 * Licensed to the Apache Software Foundation (ASF) under one or more contributor license
 * agreements. See the NOTICE file distributed with this work for additional information regarding
 * copyright ownership. The ASF licenses this file to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance with the License. You may obtain a
 * copy of the License at
 *
 * <p>http://www.apache.org/licenses/LICENSE-2.0
 *
 * <p>Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either
 * express or implied. See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.fineract.selfservice.registration.existingclient;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Sliding-window limiter for the public lookup, per key (client IP, external id). It lives in the
 * memory of one node: it slows down enumeration from one address, while the gateway keeps the
 * limit that covers every node.
 */
@Component
public class ExistingClientRateLimiter {

  private static final int MAX_KEYS = 50_000;

  private final Map<String, Deque<Long>> hits = new ConcurrentHashMap<>();
  private final Clock clock;

  public ExistingClientRateLimiter() {
    this(Clock.systemUTC());
  }

  ExistingClientRateLimiter(Clock clock) {
    this.clock = clock;
  }

  /**
   * Records one hit for the key.
   *
   * @return 0 when allowed, otherwise the seconds to wait before the next hit is allowed
   */
  public long tryAcquire(String key, int maxHits, long windowSeconds) {
    if (maxHits <= 0 || windowSeconds <= 0) {
      return 0;
    }
    final long now = clock.millis();
    final long windowMillis = windowSeconds * 1000L;
    if (hits.size() > MAX_KEYS) {
      hits.entrySet().removeIf(e -> isStale(e.getValue(), now, windowMillis));
    }
    final Deque<Long> deque = hits.computeIfAbsent(key, k -> new ArrayDeque<>());
    synchronized (deque) {
      while (!deque.isEmpty() && now - deque.peekFirst() >= windowMillis) {
        deque.pollFirst();
      }
      if (deque.size() >= maxHits) {
        long waitMillis = windowMillis - (now - deque.peekFirst());
        return Math.max(1, (waitMillis + 999) / 1000);
      }
      deque.addLast(now);
      return 0;
    }
  }

  private static boolean isStale(Deque<Long> deque, long now, long windowMillis) {
    synchronized (deque) {
      Long last = deque.peekLast();
      return last == null || now - last >= windowMillis;
    }
  }
}
