/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.domain;

import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TransactionAuthorizationChallengeRepository
    extends JpaRepository<TransactionAuthorizationChallenge, Long> {

  /** Only the owner (same user AND same session) can load a challenge; others see nothing. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      "SELECT c FROM TransactionAuthorizationChallenge c WHERE c.publicId = :publicId AND"
          + " c.appUserId = :userId AND c.sessionHash = :sessionHash")
  Optional<TransactionAuthorizationChallenge> findOwnedForUpdate(
      @Param("publicId") String publicId,
      @Param("userId") Long userId,
      @Param("sessionHash") String sessionHash);

  /** Read-only variant of {@link #findOwnedForUpdate}: same ownership rule, no row lock. */
  @Query(
      "SELECT c FROM TransactionAuthorizationChallenge c WHERE c.publicId = :publicId AND"
          + " c.appUserId = :userId AND c.sessionHash = :sessionHash")
  Optional<TransactionAuthorizationChallenge> findOwned(
      @Param("publicId") String publicId,
      @Param("userId") Long userId,
      @Param("sessionHash") String sessionHash);

  @Query(
      "SELECT c FROM TransactionAuthorizationChallenge c WHERE c.appUserId = :userId AND"
          + " c.status IN :statuses")
  List<TransactionAuthorizationChallenge> findByUserAndStatusIn(
      @Param("userId") Long userId,
      @Param("statuses") Collection<TransactionAuthorizationStatus> statuses);

  @Query(
      "SELECT COUNT(c) FROM TransactionAuthorizationChallenge c WHERE c.appUserId = :userId AND"
          + " c.createdAt > :since")
  long countCreatedSince(@Param("userId") Long userId, @Param("since") LocalDateTime since);

  /** Retention purge. The grants of these challenges must be deleted first (foreign key). */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("DELETE FROM TransactionAuthorizationChallenge c WHERE c.createdAt < :cutoff")
  int deleteCreatedBefore(@Param("cutoff") LocalDateTime cutoff);
}
