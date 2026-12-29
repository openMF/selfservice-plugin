package org.apache.fineract.selfservice.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.fineract.infrastructure.configuration.data.ExternalServiceConfigurationData;
import org.apache.fineract.infrastructure.configuration.service.ExternalServiceConfigurationService;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads rate-limit settings through a separate Spring bean so the transaction interceptor runs even
 * when called from a property accessor.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class SelfServiceRateLimitPropertyReader {
  private final ExternalServiceConfigurationService configurationService;

  /**
   * Reads a positive rate-limit setting in an independent read-only transaction.
   *
   * Missing or non-positive values use the default. Configuration read failures and malformed
   * integers propagate to the caller.
   *
   * @param key property to read
   * @param defaultValue value returned when the property is missing or non-positive
   * @return the configured value or the supplied default
   * @throws NumberFormatException if the configured value is not an integer
   */
  @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
  public int getIntProperty(String key, int defaultValue) {
    ExternalServiceConfigurationData config =
        configurationService.getConfiguration("SELF_SERVICE_RATE_LIMIT");
    if (config != null
        && config.getProperties() != null
        && config.getProperties().containsKey(key)) {
      int parsedValue = Integer.parseInt(config.get(key));
      if (parsedValue > 0) {
        return parsedValue;
      }
      log.warn(
          "Rate limit property '{}' must be > 0 but was {}. Falling back to default {}",
          key,
          parsedValue,
          defaultValue);
    }
    return defaultValue;
  }
}
