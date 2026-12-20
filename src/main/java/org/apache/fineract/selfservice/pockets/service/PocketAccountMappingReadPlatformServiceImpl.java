/**
 * Licensed to the Apache Software Foundation (ASF) under one or more contributor license
 * agreements. See the NOTICE file distributed with this work for additional information regarding
 * copyright ownership. The ASF licenses this file to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance with the License. You may obtain a
 * copy of the License at
 *
 * <p>http://www.apache.org/licenses/LICENSE-2.0
 *
 * <p>Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either
 * express or implied. See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.fineract.selfservice.pockets.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.infrastructure.accountnumberformat.domain.EntityAccountType;
import org.apache.fineract.selfservice.pockets.data.PocketAccountMappingData;
import org.apache.fineract.selfservice.pockets.data.PocketAccountMappingDto;
import org.apache.fineract.selfservice.pockets.domain.PocketAccountMapping;
import org.apache.fineract.selfservice.pockets.domain.PocketAccountMappingRepositoryWrapper;
import org.apache.fineract.selfservice.pockets.domain.PocketRepositoryWrapper;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.springframework.jdbc.core.JdbcTemplate;

/** Reads the accounts linked to the authenticated self-service user's pocket. */
@RequiredArgsConstructor
public class PocketAccountMappingReadPlatformServiceImpl
    implements PocketAccountMappingReadPlatformService {

  private final JdbcTemplate jdbcTemplate;
  private final PlatformSelfServiceSecurityContext context;
  private final PocketRepositoryWrapper pocketRepositoryWrapper;
  private final PocketAccountMappingRepositoryWrapper pocketAccountMappingRepositoryWrapper;

  /**
   * The accounts of a pocket that still belong to one of the user's linked clients, as {@code
   * accountType:accountId}. Staff can unlink a client from the user, and the pocket keeps the rows
   * of that client's accounts.
   */
  private static final String OWNED_ACCOUNTS_SQL =
      """
      SELECT pam.account_type, pam.account_id
      FROM m_pocket_accounts_mapping pam
      JOIN m_selfservice_user_client_mapping m ON m.appuser_id = ?
      LEFT JOIN m_loan l ON pam.account_type = ? AND l.id = pam.account_id
      LEFT JOIN m_savings_account s ON pam.account_type = ? AND s.id = pam.account_id
      LEFT JOIN m_share_account sh ON pam.account_type = ? AND sh.id = pam.account_id
      WHERE pam.pocket_id = ? AND m.client_id IN (l.client_id, s.client_id, sh.client_id)
      """;

  @Override
  public PocketAccountMappingData retrieveAll() {
    final Long userId = this.context.authenticatedSelfServiceUser().getId();
    final Long pocketId = this.pocketRepositoryWrapper.findByAppUserId(userId);
    if (pocketId != null) {
      Collection<PocketAccountMapping> pocketAccountMappingList =
          this.pocketAccountMappingRepositoryWrapper.findByPocketId(pocketId);
      if (pocketAccountMappingList != null && !pocketAccountMappingList.isEmpty()) {
        final Set<String> ownedAccounts = retrieveOwnedAccounts(userId, pocketId);
        Collection<PocketAccountMappingDto> loanAccounts = new ArrayList<>();
        Collection<PocketAccountMappingDto> savingsAccounts = new ArrayList<>();
        Collection<PocketAccountMappingDto> shareAccounts = new ArrayList<>();
        for (PocketAccountMapping pocketMapping : pocketAccountMappingList) {
          if (!ownedAccounts.contains(
              key(pocketMapping.getAccountType(), pocketMapping.getAccountId()))) {
            continue;
          }

          if (pocketMapping.getAccountType().equals(EntityAccountType.LOAN.getValue())) {
            loanAccounts.add(PocketAccountMappingDto.from(pocketMapping));
          } else if (pocketMapping.getAccountType().equals(EntityAccountType.SAVINGS.getValue())) {
            savingsAccounts.add(PocketAccountMappingDto.from(pocketMapping));
          } else {
            shareAccounts.add(PocketAccountMappingDto.from(pocketMapping));
          }
        }
        return PocketAccountMappingData.instance(loanAccounts, savingsAccounts, shareAccounts);
      }
    }
    return null;
  }

  private Set<String> retrieveOwnedAccounts(final Long userId, final Long pocketId) {
    return new HashSet<>(
        this.jdbcTemplate.query(
            OWNED_ACCOUNTS_SQL,
            (rs, rowNum) -> key(rs.getInt("account_type"), rs.getLong("account_id")),
            userId,
            EntityAccountType.LOAN.getValue(),
            EntityAccountType.SAVINGS.getValue(),
            EntityAccountType.SHARES.getValue(),
            pocketId));
  }

  private static String key(final Integer accountType, final Long accountId) {
    return accountType + ":" + accountId;
  }

  @Override
  public boolean validatePocketAndAccountMapping(
      Long pocketId, Long accountId, Integer accountType) {
    final String sql =
        "select count(id) from m_pocket_accounts_mapping mapping where pocket_id = ? and account_id"
            + " = ? and account_type = ?";
    Integer count =
        this.jdbcTemplate.queryForObject(sql, Integer.class, pocketId, accountId, accountType);
    return count != null && count > 0;
  }
}
