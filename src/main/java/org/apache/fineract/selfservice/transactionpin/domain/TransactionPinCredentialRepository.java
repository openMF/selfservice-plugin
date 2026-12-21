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

public interface TransactionPinCredentialRepository
    extends JpaRepository<TransactionPinCredential, Long> {

  Optional<TransactionPinCredential> findByAppUserId(Long appUserId);

  /**
   * The PIN of a user under a pessimistic write lock: concurrent guesses are serialised so no
   * failure is lost to a race and the attempt limit cannot be exceeded.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT p FROM TransactionPinCredential p WHERE p.appUserId = :userId")
  Optional<TransactionPinCredential> findByAppUserIdForUpdate(@Param("userId") Long userId);
}
