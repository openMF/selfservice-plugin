/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.products.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Set;
import org.apache.fineract.infrastructure.businessdate.domain.BusinessDateType;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

class SelfShareProductAvailabilityIntegrationTest {

  @Test
  void individualLookupsMatchCatalogueAtBusinessDateBoundaries() {
    try (var postgres = new PostgreSQLContainer<>("postgres:15-alpine")) {
      postgres.start();
      JdbcTemplate jdbc =
          new JdbcTemplate(
              new DriverManagerDataSource(
                  postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
      jdbc.execute(
          "CREATE TABLE m_share_product (id BIGINT PRIMARY KEY, start_date DATE, end_date DATE)");
      jdbc.execute(
          """
          INSERT INTO m_share_product (id, start_date, end_date) VALUES
            (1, NULL, NULL),
            (2, '2026-11-06', NULL),
            (3, NULL, '2026-11-06'),
            (4, '2026-11-06', '2026-11-06'),
            (5, '2026-11-07', NULL),
            (6, NULL, '2026-11-05'),
            (7, '2026-11-01', '2026-11-30')
          """);

      var availability = new SelfShareProductAvailability(jdbc);
      var dates = new HashMap<BusinessDateType, LocalDate>();
      dates.put(BusinessDateType.BUSINESS_DATE, LocalDate.of(2026, 11, 6));
      try {
        ThreadLocalContextUtil.setBusinessDates(dates);
        Set<Long> active = Set.of(1L, 2L, 3L, 4L, 7L);
        assertEquals(active, availability.retrieveActiveShareProductIds());
        for (long id = 1; id <= 7; id++) {
          assertEquals(active.contains(id), availability.isActive(id), "Product " + id);
        }
        assertFalse(availability.isActive(99L));
      } finally {
        ThreadLocalContextUtil.reset();
      }
    }
  }
}
