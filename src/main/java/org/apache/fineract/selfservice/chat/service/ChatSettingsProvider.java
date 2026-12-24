/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.chat.service;

import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.infrastructure.configuration.data.ExternalServiceConfigurationData;
import org.apache.fineract.infrastructure.configuration.service.ExternalServiceConfigurationService;
import org.springframework.stereotype.Component;

/** Reads {@link ChatSettings} for the tenant bound to the calling thread. Nothing is cached. */
@Component
@RequiredArgsConstructor
public class ChatSettingsProvider {

  private final ExternalServiceConfigurationService externalServiceConfigurationService;

  public ChatSettings current() {
    final ExternalServiceConfigurationData config =
        externalServiceConfigurationService.getConfiguration(ChatSettings.SERVICE_NAME);
    return ChatSettings.fromProperties(
        config == null || config.getProperties() == null ? Map.of() : config.getProperties());
  }
}
