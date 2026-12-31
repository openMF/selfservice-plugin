package org.apache.fineract.selfservice.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.fineract.infrastructure.configuration.data.ExternalServiceConfigurationData;
import org.apache.fineract.infrastructure.configuration.service.ExternalServiceConfigurationService;
import org.springframework.stereotype.Component;

/**
 * Configuration properties for self-service rate limiting. Fetches values dynamically from the
 * c_external_service tables when available, otherwise falls back to safe defaults. All lookups are
 * performed in a completely independent transaction so a missing table can never abort the caller’s
 * transaction.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class SelfServiceRateLimitProperties {

  private final ExternalServiceConfigurationService externalServiceConfigurationService;
  private final SelfServiceRateLimitPropertyReader propertyReader;
  private static final String SERVICE_NAME = "SELF_SERVICE_RATE_LIMIT";

  public int perResource() {
    return readIntProperty("perResource", 10);
  }

  public int global() {
    return readIntProperty("global", 25);
  }

  public int windowMinutes() {
    return readIntProperty("windowMinutes", 15);
  }

  /**
   * How long access audit records are kept. Each tenant can set its own value in
   * c_external_service_properties; if it is not set, 5 years is used. Only the nightly purge uses
   * it, so a failed read or a bad value is not hidden: the purge then skips the tenant instead of
   * deleting with the default.
   */
  public int retentionDays() {
    ExternalServiceConfigurationData config =
        externalServiceConfigurationService.getConfiguration(SERVICE_NAME);
    String value =
        config == null || config.getProperties() == null
            ? null
            : config.getProperties().get("retentionDays");
    if (value == null) {
      return 1825;
    }
    int days = Integer.parseInt(value.trim());
    if (days <= 0) {
      throw new IllegalStateException("retentionDays must be greater than 0 but was " + days);
    }
    return days;
  }

  private int readIntProperty(String key, int defaultValue) {
    try {
      return propertyReader.getIntProperty(key, defaultValue);
    } catch (RuntimeException e) {
      // Catch outside the transactional proxy so the failed transaction is rolled back first.
      log.warn(
          "Failed to fetch rate-limit property '{}' (falling back to default {}). Cause: {}",
          key,
          defaultValue,
          e.getMessage());
      return defaultValue;
    }
  }
}
