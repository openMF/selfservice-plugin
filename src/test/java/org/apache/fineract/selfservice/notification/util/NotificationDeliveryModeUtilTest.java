/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.notification.util;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

class NotificationDeliveryModeUtilTest {

  private final MockEnvironment environment = new MockEnvironment();
  private final NotificationDeliveryModeUtil delivery =
      new NotificationDeliveryModeUtil(environment);

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {" ", "unknown", "EMAIL", " email "})
  void defaultsToEmailForInvalidOrEmailPreference(String preference) {
    if (preference != null) {
      environment.setProperty(
          NotificationDeliveryModeUtil.DELIVERY_PREFERENCE_PROPERTY, preference);
    }
    assertTrue(delivery.determineMode("user@example.org", "12345678"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"sms", "SMS", " sms "})
  void respectsSmsPreference(String preference) {
    environment.setProperty(NotificationDeliveryModeUtil.DELIVERY_PREFERENCE_PROPERTY, preference);
    assertFalse(delivery.determineMode("user@example.org", "12345678"));
  }

  @Test
  void overrideUsesTheSamePreferenceValidation() {
    environment.setProperty(NotificationDeliveryModeUtil.DELIVERY_PREFERENCE_PROPERTY, "sms");
    assertTrue(delivery.determineMode("user@example.org", "12345678", "invalid"));
    assertTrue(delivery.determineMode("user@example.org", "12345678", " EMAIL "));
    assertFalse(delivery.determineMode("user@example.org", "12345678", " "));
    assertFalse(delivery.determineMode("user@example.org", "12345678", " SMS "));
    assertFalse(delivery.determineMode("user@example.org", "12345678", "mobile"));
    assertFalse(delivery.determineMode("user@example.org", "12345678", " MOBILE "));
  }

  @Test
  void availableContactTakesPriorityOverPreference() {
    environment.setProperty(NotificationDeliveryModeUtil.DELIVERY_PREFERENCE_PROPERTY, "invalid");
    assertTrue(delivery.determineMode("user@example.org", null));
    assertFalse(delivery.determineMode(null, "12345678"));
    assertTrue(delivery.determineMode("user@example.org", null, "sms"));
    assertFalse(delivery.determineMode(null, "12345678", "email"));
  }
}
