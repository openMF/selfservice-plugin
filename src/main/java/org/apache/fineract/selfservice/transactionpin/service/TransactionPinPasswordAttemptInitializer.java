/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.service;

import lombok.RequiredArgsConstructor;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionPinPasswordAttempt;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionPinPasswordAttemptRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates the per-user attempt row in its own transaction. Two first requests of one user can race
 * on the unique key; on PostgreSQL that aborts the surrounding transaction, so the insert must not
 * share it. The loser's failure is thrown out of this transaction, so that it rolls back cleanly; the
 * caller then finds the row the winner created.
 */
@Component
@RequiredArgsConstructor
public class TransactionPinPasswordAttemptInitializer {

  private final TransactionPinPasswordAttemptRepository repository;

  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void ensureRow(final Long userId) {
    if (repository.findByAppUserId(userId).isPresent()) {
      return;
    }
    repository.saveAndFlush(TransactionPinPasswordAttempt.forUser(userId));
  }
}
