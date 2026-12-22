/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.domain;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TransactionPinPasswordAttemptRepository
    extends JpaRepository<TransactionPinPasswordAttempt, Long> {

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT a FROM TransactionPinPasswordAttempt a WHERE a.appUserId = :userId")
  Optional<TransactionPinPasswordAttempt> findByAppUserIdForUpdate(@Param("userId") Long userId);

  Optional<TransactionPinPasswordAttempt> findByAppUserId(Long appUserId);
}
