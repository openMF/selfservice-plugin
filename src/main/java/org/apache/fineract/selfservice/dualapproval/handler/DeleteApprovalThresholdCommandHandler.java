/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.dualapproval.handler;

import lombok.RequiredArgsConstructor;
import org.apache.fineract.commands.annotation.CommandType;
import org.apache.fineract.commands.handler.NewCommandSourceHandler;
import org.apache.fineract.infrastructure.core.api.JsonCommand;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
import org.apache.fineract.selfservice.dualapproval.service.DualApprovalSettingsService;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@CommandType(entity = "SSAPPROVALTHRESHOLD", action = "DELETE")
public class DeleteApprovalThresholdCommandHandler implements NewCommandSourceHandler {

  private final DualApprovalSettingsService dualApprovalSettingsService;

  @Override
  public CommandProcessingResult processCommand(final JsonCommand command) {
    return this.dualApprovalSettingsService.deleteThreshold(command);
  }
}
