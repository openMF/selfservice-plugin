/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.service;

import lombok.RequiredArgsConstructor;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;
import org.apache.fineract.selfservice.stepup.service.StepUpProtectionExtension;
import org.springframework.stereotype.Component;

/**
 * Updating the profile always needs a verification: tenants saved their list of protected actions
 * before this one existed, so the list cannot decide it.
 */
@Component
@RequiredArgsConstructor
public class ProfileStepUpExtension implements StepUpProtectionExtension {

  private final ProfileSettingsProvider settingsProvider;

  @Override
  public boolean enforces(final StepUpAction action) {
    return action == StepUpAction.UPDATE_TRANSACTION_PROFILE
        && settingsProvider.current().enabled();
  }

  @Override
  public boolean allowsChallenges(final StepUpAction action) {
    return enforces(action);
  }
}
