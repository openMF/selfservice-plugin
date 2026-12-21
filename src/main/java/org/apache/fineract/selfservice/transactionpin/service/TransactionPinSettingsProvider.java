/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.service;

import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.fineract.infrastructure.configuration.data.ExternalServiceConfigurationData;
import org.apache.fineract.infrastructure.configuration.service.ExternalServiceConfigurationService;
import org.springframework.stereotype.Component;

/** Reads {@link TransactionPinSettings} for the tenant bound to the calling thread. */
@Component
@RequiredArgsConstructor
@Slf4j
public class TransactionPinSettingsProvider {

  private final ExternalServiceConfigurationService externalServiceConfigurationService;

  /**
   * Current settings. A failed read is thrown, never replaced by the defaults: the defaults have
   * the PIN switched off, and falling back to them silently would remove a protection.
   */
  public TransactionPinSettings current() {
    final ExternalServiceConfigurationData config;
    try {
      config =
          externalServiceConfigurationService.getConfiguration(TransactionPinSettings.SERVICE_NAME);
    } catch (RuntimeException e) {
      log.error(
          "Could not read transaction PIN configuration '{}': {}",
          TransactionPinSettings.SERVICE_NAME,
          e.getClass().getSimpleName());
      throw e;
    }
    if (config == null || config.getProperties() == null) {
      return TransactionPinSettings.defaults();
    }
    final Map<String, String> properties = config.getProperties();
    return TransactionPinSettings.fromProperties(properties);
  }
}
