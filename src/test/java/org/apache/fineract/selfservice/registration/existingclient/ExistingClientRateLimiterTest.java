package org.apache.fineract.selfservice.registration.existingclient;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class ExistingClientRateLimiterTest {

  private final AtomicLong millis = new AtomicLong(1_000_000L);

  private final Clock clock =
      new Clock() {
        @Override
        public ZoneOffset getZone() {
          return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
          return this;
        }

        @Override
        public Instant instant() {
          return Instant.ofEpochMilli(millis.get());
        }
      };

  @Test
  void blocksAfterTheMaximumAndReleasesWithTheWindow() {
    ExistingClientRateLimiter limiter = new ExistingClientRateLimiter(clock);
    assertThat(limiter.tryAcquire("ip:1", 2, 60)).isZero();
    assertThat(limiter.tryAcquire("ip:1", 2, 60)).isZero();
    assertThat(limiter.tryAcquire("ip:1", 2, 60)).isEqualTo(60);
    assertThat(limiter.tryAcquire("ip:2", 2, 60)).isZero();

    millis.addAndGet(60_000);
    assertThat(limiter.tryAcquire("ip:1", 2, 60)).isZero();
  }

  @Test
  void disabledWhenMaximumIsZero() {
    ExistingClientRateLimiter limiter = new ExistingClientRateLimiter(clock);
    for (int i = 0; i < 5; i++) {
      assertThat(limiter.tryAcquire("k", 0, 60)).isZero();
    }
  }
}
