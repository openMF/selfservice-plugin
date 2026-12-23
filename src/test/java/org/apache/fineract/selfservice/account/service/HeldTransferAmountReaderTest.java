/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Optional;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferApproval;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferApproval.Status;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferApprovalRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** MX-806: only an active signatory's pending approval has an amount to look at. */
class HeldTransferAmountReaderTest {

  private final SelfServiceTransferApprovalRepository repository =
      mock(SelfServiceTransferApprovalRepository.class);
  private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
  private final HeldTransferAmountReader reader =
      new HeldTransferAmountReader(repository, jdbcTemplate);

  private void held(final Status status, final int signatories) {
    when(repository.findById(5L))
        .thenReturn(
            Optional.of(
                SelfServiceTransferApproval.builder()
                    .id(5L)
                    .clientId(9L)
                    .status(status)
                    .transferAmount(BigDecimal.TEN)
                    .build()));
    when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), eq(9L), eq(7L), eq(true)))
        .thenReturn(signatories);
  }

  @Test
  void anActiveSignatory_getsTheAmountOfAPendingTransfer() {
    held(Status.PENDING, 1);
    assertEquals(Optional.of(BigDecimal.TEN), reader.amountFor(5L, 7L));
  }

  @Test
  void anyoneElse_aDecidedTransferAndAnUnknownId_getNothing() {
    held(Status.PENDING, 0);
    assertEquals(Optional.empty(), reader.amountFor(5L, 7L));
    held(Status.APPROVED, 1);
    assertEquals(Optional.empty(), reader.amountFor(5L, 7L));
    assertEquals(Optional.empty(), reader.amountFor(6L, 7L));
  }
}
