/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.domain;

import java.time.LocalDateTime;
import java.util.Optional;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TransactionAuthorizationGrantRepository
    extends JpaRepository<TransactionAuthorizationGrant, Long> {

  Optional<TransactionAuthorizationGrant> findByGrantHash(String grantHash);

  /**
   * Atomically consumes a grant. The single conditional UPDATE is what makes it one-time: of two
   * concurrent requests presenting the same token exactly one gets {@code 1} (SR-04, AC-13).
   */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "UPDATE TransactionAuthorizationGrant g SET g.status = :consumed, g.consumedAt = :now,"
          + " g.version = g.version + 1 WHERE g.grantHash = :grantHash AND g.status = :issued AND"
          + " g.appUserId = :userId AND g.sessionHash = :sessionHash AND g.operation = :operation"
          + " AND g.payloadHash = :payloadHash AND g.credentialVersion = :credentialVersion AND"
          + " g.expiresAt > :now")
  int consume(
      @Param("grantHash") String grantHash,
      @Param("userId") Long userId,
      @Param("sessionHash") String sessionHash,
      @Param("operation") StepUpAction operation,
      @Param("payloadHash") String payloadHash,
      @Param("credentialVersion") long credentialVersion,
      @Param("issued") TransactionAuthorizationGrant.Status issued,
      @Param("consumed") TransactionAuthorizationGrant.Status consumed,
      @Param("now") LocalDateTime now);

  /** Retention purge: the grants of every challenge created before {@code cutoff}. */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "DELETE FROM TransactionAuthorizationGrant g WHERE g.challengeId IN (SELECT c.id FROM"
          + " TransactionAuthorizationChallenge c WHERE c.createdAt < :cutoff)")
  int deleteOfChallengesCreatedBefore(@Param("cutoff") LocalDateTime cutoff);

  /** Voids every unused grant of a user (PIN changed or recovered). */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "UPDATE TransactionAuthorizationGrant g SET g.status = :revoked, g.version = g.version + 1"
          + " WHERE g.appUserId = :userId AND g.status = :issued")
  int revokeIssued(
      @Param("userId") Long userId,
      @Param("issued") TransactionAuthorizationGrant.Status issued,
      @Param("revoked") TransactionAuthorizationGrant.Status revoked);
}
