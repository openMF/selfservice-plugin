/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.onboarding.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

class SelfServiceOnboardingStepTest {

  private static final LocalDateTime START = LocalDateTime.of(2026, 1, 1, 10, 0);

  @Test
  void reopeningClearsCompletionAndFailureState() {
    SelfServiceOnboardingStep step = SelfServiceOnboardingStep.builder().build();
    step.markCompleted(START, null);
    step.markInProgress(START.plusMinutes(1));
    assertEquals(OnboardingStepStatus.IN_PROGRESS, step.getStatus());
    assertNull(step.getCompletedAt());
    assertEquals(START.plusMinutes(1), step.getStartedAt());

    step.markFailed(START.plusMinutes(2), "retry");
    step.markSkipped(START.plusMinutes(3));
    assertNull(step.getFailureReason());
    assertEquals(START.plusMinutes(3), step.getCompletedAt());
  }

  @Test
  void resettingToPendingClearsPreviousAttemptTimestamps() {
    SelfServiceOnboardingStep step = SelfServiceOnboardingStep.builder().build();
    step.markInProgress(START);
    step.markCompleted(START.plusMinutes(1), null);
    step.markPending(START.plusMinutes(2));
    assertEquals(OnboardingStepStatus.PENDING, step.getStatus());
    assertNull(step.getStartedAt());
    assertNull(step.getCompletedAt());
    assertNull(step.getFailureReason());
    assertEquals(START.plusMinutes(2), step.getUpdatedAt());
  }

  @Test
  void failureAfterCompletionDoesNotKeepCompletionTime() {
    SelfServiceOnboardingStep step = SelfServiceOnboardingStep.builder().build();
    step.markCompleted(START, null);
    step.markFailed(START.plusMinutes(1), "retry");
    assertNull(step.getCompletedAt());
    assertEquals("retry", step.getFailureReason());
  }
}
