/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

class OfficeServiceMigrationIntegrationTest {

  private static final String SELF_SERVICE_CREATE =
      "classpath:/db/changelog/tenant/module/selfservice/parts/019-create-selfservice-office-service-table.xml";
  private static final String SELF_SERVICE_NORMALIZE =
      "classpath:/db/changelog/tenant/module/selfservice/parts/091-normalize-office-service-column-lengths.xml";
  private static final String SAVINGS_CREATE =
      "classpath:/db/changelog/tenant/module/savings/parts/045-create-office-services-table.xml";

  @Test
  void officeServiceLengthsConvergeInEitherPluginOrder() throws Exception {
    try (PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine")) {
      postgres.start();
      final DriverManagerDataSource dataSource =
          new DriverManagerDataSource(
              postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
      verifyColumnLengths(
          dataSource,
          "savings_first",
          List.of(SAVINGS_CREATE, SELF_SERVICE_CREATE, SELF_SERVICE_NORMALIZE));
      verifyColumnLengths(
          dataSource,
          "self_service_first",
          List.of(SELF_SERVICE_CREATE, SELF_SERVICE_NORMALIZE, SAVINGS_CREATE));
    }
  }

  private void verifyColumnLengths(
      DriverManagerDataSource dataSource, String schema, List<String> changelogs) throws Exception {
    final JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    jdbc.execute("CREATE SCHEMA " + schema);
    jdbc.execute("CREATE TABLE " + schema + ".m_office (id BIGINT PRIMARY KEY)");
    for (String changelog : changelogs) {
      final SpringLiquibase liquibase = new SpringLiquibase();
      liquibase.setDataSource(dataSource);
      liquibase.setDefaultSchema(schema);
      liquibase.setLiquibaseSchema(schema);
      liquibase.setChangeLog(changelog);
      liquibase.afterPropertiesSet();
    }

    final String lengths =
        """
        SELECT character_maximum_length FROM information_schema.columns
        WHERE table_schema = ? AND table_name = 'm_selfservice_office_service' AND column_name = ?
        """;
    assertThat(jdbc.queryForObject(lengths, Integer.class, schema, "service_name")).isEqualTo(255);
    assertThat(jdbc.queryForObject(lengths, Integer.class, schema, "working_hours")).isEqualTo(500);
  }
}
