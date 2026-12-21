/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.service;

import lombok.RequiredArgsConstructor;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;
import org.apache.fineract.selfservice.stepup.service.StepUpProtectionExtension;
import org.springframework.stereotype.Component;

/**
 * What the transaction PIN needs from step-up, and nothing else: managing the PIN requires an SMS,
 * e-mail or authenticator grant, and the same factors may be requested as the additional factor of
 * a PIN-protected operation.
 */
@Component
@RequiredArgsConstructor
public class TransactionPinStepUpExtension implements StepUpProtectionExtension {

  private final TransactionPinService transactionPinService;

  @Override
  public boolean enforces(final StepUpAction action) {
    return action.managesTransactionPin() && transactionPinService.isActiveForTenant();
  }

  @Override
  public boolean allowsChallenges(final StepUpAction action) {
    return transactionPinService.protects(action);
  }
}
