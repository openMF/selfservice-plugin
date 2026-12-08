/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.products.service;

import java.sql.Date;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.infrastructure.core.service.DateUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Decides which share products a self-service user may see and apply for: a product is active when
 * the business date is on or after its start date and on or before its close date.
 */
@Component
@RequiredArgsConstructor
public class SelfShareProductAvailability {

  private final JdbcTemplate jdbcTemplate;

  public Set<Long> retrieveActiveShareProductIds() {
    final Date businessDate = Date.valueOf(DateUtils.getBusinessLocalDate());

    return jdbcTemplate
        .queryForList(
            "SELECT id FROM m_share_product "
                + "WHERE (start_date IS NULL OR start_date <= ?) "
                + "AND (end_date IS NULL OR end_date >= ?)",
            Long.class,
            businessDate,
            businessDate)
        .stream()
        .collect(Collectors.toSet());
  }

  public boolean isActive(final Long productId) {
    return productId != null && retrieveActiveShareProductIds().contains(productId);
  }
}
