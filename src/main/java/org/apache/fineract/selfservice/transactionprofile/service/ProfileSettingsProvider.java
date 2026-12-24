/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.service;

import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.infrastructure.configuration.data.ExternalServiceConfigurationData;
import org.apache.fineract.infrastructure.configuration.service.ExternalServiceConfigurationService;
import org.springframework.stereotype.Component;

/** Reads {@link ProfileSettings} for the tenant bound to the calling thread. Nothing is cached. */
@Component
@RequiredArgsConstructor
public class ProfileSettingsProvider {

  private final ExternalServiceConfigurationService externalServiceConfigurationService;

  public ProfileSettings current() {
    final ExternalServiceConfigurationData config =
        externalServiceConfigurationService.getConfiguration(ProfileSettings.SERVICE_NAME);
    return ProfileSettings.fromProperties(
        config == null || config.getProperties() == null ? Map.of() : config.getProperties());
  }
}
