/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.service;

import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.infrastructure.configuration.data.ExternalServiceConfigurationData;
import org.apache.fineract.infrastructure.configuration.service.ExternalServiceConfigurationService;
import org.springframework.stereotype.Component;

/** Reads {@link ShareholderSettings} for the tenant bound to the calling thread, uncached. */
@Component
@RequiredArgsConstructor
public class ShareholderSettingsProvider {

  private final ExternalServiceConfigurationService externalServiceConfigurationService;

  public ShareholderSettings current() {
    final ExternalServiceConfigurationData config =
        externalServiceConfigurationService.getConfiguration(ShareholderSettings.SERVICE_NAME);
    return ShareholderSettings.fromProperties(
        config == null || config.getProperties() == null ? Map.of() : config.getProperties());
  }
}
