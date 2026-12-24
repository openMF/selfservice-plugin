/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.support.service;

import lombok.RequiredArgsConstructor;
import org.apache.fineract.infrastructure.configuration.data.ExternalServiceConfigurationData;
import org.apache.fineract.infrastructure.configuration.service.ExternalServiceConfigurationService;
import org.springframework.stereotype.Component;

/**
 * Reads {@link SupportSettings} for the tenant bound to the calling thread. Nothing is cached, and
 * a failed read is thrown: a request must not be lost because the mailboxes could not be read.
 */
@Component
@RequiredArgsConstructor
public class SupportSettingsProvider {

  private final ExternalServiceConfigurationService externalServiceConfigurationService;

  public SupportSettings current() {
    final ExternalServiceConfigurationData config =
        externalServiceConfigurationService.getConfiguration(SupportSettings.SERVICE_NAME);
    return config == null || config.getProperties() == null
        ? SupportSettings.defaults()
        : SupportSettings.fromProperties(config.getProperties());
  }
}
