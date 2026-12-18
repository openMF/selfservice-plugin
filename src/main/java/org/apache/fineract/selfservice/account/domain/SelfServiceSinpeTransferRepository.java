/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SelfServiceSinpeTransferRepository
    extends JpaRepository<SelfServiceSinpeTransfer, Long> {

  Optional<SelfServiceSinpeTransfer> findByClientReference(String clientReference);

  Optional<SelfServiceSinpeTransfer> findByRequestKey(String requestKey);

  Optional<SelfServiceSinpeTransfer> findByGatewayReference(String gatewayReference);

  List<SelfServiceSinpeTransfer> findByStatusInOrderByIdAsc(
      Collection<SelfServiceSinpeTransfer.Status> statuses);

  Optional<SelfServiceSinpeTransfer>
      findFirstByClientIdAndFromAccountAndDestinationPhoneAndTransferAmountAndStatusInOrderByIdDesc(
          Long clientId,
          String fromAccount,
          String destinationPhone,
          BigDecimal transferAmount,
          Collection<SelfServiceSinpeTransfer.Status> statuses);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "UPDATE SelfServiceSinpeTransfer t SET t.status = :target, t.updatedAt = :updatedAt"
          + " WHERE t.clientReference = :clientReference AND t.status IN :expected")
  int transitionStatus(
      @Param("clientReference") String clientReference,
      @Param("expected") Collection<SelfServiceSinpeTransfer.Status> expected,
      @Param("target") SelfServiceSinpeTransfer.Status target,
      @Param("updatedAt") LocalDateTime updatedAt);
}
