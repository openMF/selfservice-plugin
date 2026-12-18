/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.domain;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SelfServiceSinpeSubscriptionOperationRepository
    extends JpaRepository<SelfServiceSinpeSubscriptionOperation, Long> {

  Optional<SelfServiceSinpeSubscriptionOperation> findByOperationReference(
      String operationReference);

  List<SelfServiceSinpeSubscriptionOperation> findByStatusInOrderByIdAsc(
      Collection<SelfServiceSinpeSubscriptionOperation.Status> statuses);

  Optional<SelfServiceSinpeSubscriptionOperation>
      findFirstByAppSelfServiceUserIdAndPhoneNumberAndStatusInOrderByIdDesc(
          Long appSelfServiceUserId,
          String phoneNumber,
          Collection<SelfServiceSinpeSubscriptionOperation.Status> statuses);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "UPDATE SelfServiceSinpeSubscriptionOperation o SET o.status = :target, o.updatedAt ="
          + " :updatedAt WHERE o.operationReference = :operationReference AND o.status IN"
          + " :expected")
  int transitionStatus(
      @Param("operationReference") String operationReference,
      @Param("expected") Collection<SelfServiceSinpeSubscriptionOperation.Status> expected,
      @Param("target") SelfServiceSinpeSubscriptionOperation.Status target,
      @Param("updatedAt") LocalDateTime updatedAt);
}
