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

  private static final String ACTIVE_ON_BUSINESS_DATE =
      "(start_date IS NULL OR start_date <= ?) AND (end_date IS NULL OR end_date >= ?)";

  private final JdbcTemplate jdbcTemplate;

  public Set<Long> retrieveActiveShareProductIds() {
    final Date businessDate = Date.valueOf(DateUtils.getBusinessLocalDate());

    return jdbcTemplate
        .queryForList(
            "SELECT id FROM m_share_product WHERE " + ACTIVE_ON_BUSINESS_DATE,
            Long.class,
            businessDate,
            businessDate)
        .stream()
        .collect(Collectors.toSet());
  }

  public boolean isActive(final Long productId) {
    if (productId == null) {
      return false;
    }

    final Date businessDate = Date.valueOf(DateUtils.getBusinessLocalDate());
    return Boolean.TRUE.equals(
        jdbcTemplate.queryForObject(
            "SELECT EXISTS (SELECT 1 FROM m_share_product WHERE id = ? AND "
                + ACTIVE_ON_BUSINESS_DATE
                + ")",
            Boolean.class,
            productId,
            businessDate,
            businessDate));
  }
}
