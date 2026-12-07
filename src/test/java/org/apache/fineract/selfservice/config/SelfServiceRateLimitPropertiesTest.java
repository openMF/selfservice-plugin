/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Map;
import org.apache.fineract.infrastructure.configuration.data.ExternalServiceConfigurationData;
import org.apache.fineract.infrastructure.configuration.service.ExternalServiceConfigurationService;
import org.junit.jupiter.api.Test;

class SelfServiceRateLimitPropertiesTest {

  private final ExternalServiceConfigurationService configurationService =
      mock(ExternalServiceConfigurationService.class);
  private final SelfServiceRateLimitProperties properties =
      new SelfServiceRateLimitProperties(configurationService);

  private void storedProperties(Map<String, String> values) {
    when(configurationService.getConfiguration("SELF_SERVICE_RATE_LIMIT"))
        .thenReturn(
            ExternalServiceConfigurationData.builder()
                .serviceName("SELF_SERVICE_RATE_LIMIT")
                .properties(values)
                .build());
  }

  @Test
  void retentionDays_isFiveYearsWhenNotConfigured() {
    storedProperties(Map.of());

    assertEquals(1825, properties.retentionDays());
  }

  @Test
  void retentionDays_usesTheTenantsOwnValue() {
    storedProperties(Map.of("retentionDays", "3650"));

    assertEquals(3650, properties.retentionDays());
  }

  @Test
  void retentionDays_doesNotHideAFailedRead() {
    // Falling back to 5 years here could delete records the tenant wants to keep
    when(configurationService.getConfiguration("SELF_SERVICE_RATE_LIMIT"))
        .thenThrow(new IllegalStateException("tenant database down"));

    assertThrows(IllegalStateException.class, properties::retentionDays);
  }

  @Test
  void retentionDays_doesNotAcceptABadValue() {
    storedProperties(Map.of("retentionDays", "0"));
    assertThrows(IllegalStateException.class, properties::retentionDays);

    storedProperties(Map.of("retentionDays", "abc"));
    assertThrows(NumberFormatException.class, properties::retentionDays);
  }
}
