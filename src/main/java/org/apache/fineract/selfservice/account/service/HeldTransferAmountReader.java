/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.service;

import java.math.BigDecimal;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferApproval;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferApprovalRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Amount of a transfer held for a second signature. The authorization challenge of the second
 * signature only names the approval, so the server looks the amount up itself.
 */
@Component
@RequiredArgsConstructor
public class HeldTransferAmountReader {

  private final SelfServiceTransferApprovalRepository approvalRepository;
  private final JdbcTemplate jdbcTemplate;

  /**
   * The amount, or empty when the transfer is unknown, already decided, or {@code userId} is not an
   * active signatory of its client. The caller cannot tell these apart, so ids cannot be probed.
   */
  public Optional<BigDecimal> amountFor(final Long approvalId, final Long userId) {
    return approvalRepository
        .findById(approvalId)
        .filter(a -> a.getStatus() == SelfServiceTransferApproval.Status.PENDING)
        .filter(a -> isActiveSignatory(a.getClientId(), userId))
        .map(SelfServiceTransferApproval::getTransferAmount);
  }

  private boolean isActiveSignatory(final Long clientId, final Long userId) {
    final Integer count =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM m_selfservice_entity_signatory"
                + " WHERE client_id = ? AND appuser_id = ? AND is_active = ?",
            Integer.class,
            clientId,
            userId,
            true);
    return count != null && count > 0;
  }
}
