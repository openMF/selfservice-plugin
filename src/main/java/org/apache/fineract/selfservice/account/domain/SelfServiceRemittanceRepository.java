/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.domain;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public interface SelfServiceRemittanceRepository
    extends JpaRepository<SelfServiceRemittance, Long> {

  Optional<SelfServiceRemittance> findByExternalId(String externalId);

  @Query(
      "SELECT r FROM SelfServiceRemittance r WHERE r.pin = :pin AND r.vendor = :vendor"
          + " AND r.canonical = TRUE")
  Optional<SelfServiceRemittance> findByPinAndVendor(
      @Param("pin") String pin, @Param("vendor") String vendor);

  // A competing insert can fail without marking the caller's transaction for rollback.
  @Override
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  <S extends SelfServiceRemittance> S saveAndFlush(S remittance);

  List<SelfServiceRemittance> findByAppSelfServiceUserIdOrderByCreatedOnDesc(
      Long appSelfServiceUserId);

  List<SelfServiceRemittance> findByClientIdOrderByCreatedOnDesc(Long clientId);

  List<SelfServiceRemittance> findByStatus(String status);
}
