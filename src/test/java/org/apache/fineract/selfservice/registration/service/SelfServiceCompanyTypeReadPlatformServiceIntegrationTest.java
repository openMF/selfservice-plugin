/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.registration.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.apache.fineract.selfservice.registration.data.CompanyTypeData;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;

/** MX-814: the company type query on the code tables of Apache Fineract. */
class SelfServiceCompanyTypeReadPlatformServiceIntegrationTest {

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void listsOnlyTheActiveConstitutionValuesInOrder(boolean mariaDb) {
    try (GenericContainer<?> database = newDatabase(mariaDb)) {
      database.start();
      final JdbcTemplate jdbc = new JdbcTemplate(dataSource(database));
      // Only the columns the query reads, as Fineract names them.
      jdbc.execute("CREATE TABLE m_code (id INT PRIMARY KEY, code_name VARCHAR(100))");
      jdbc.execute(
          "CREATE TABLE m_code_value (id INT PRIMARY KEY, code_id INT, code_value VARCHAR(100),"
              + " order_position INT, is_active BOOLEAN)");
      jdbc.execute("INSERT INTO m_code VALUES (1, 'Constitution'), (2, 'Gender')");
      jdbc.execute(
          "INSERT INTO m_code_value VALUES (10, 1, 'S.C.', 2, TRUE), (11, 1, 'S.A.', 1, TRUE),"
              + " (12, 1, 'Retired', 0, FALSE), (13, 2, 'Other', 0, TRUE)");

      assertThat(new SelfServiceCompanyTypeReadPlatformService(jdbc).retrieveCompanyTypes())
          .containsExactly(
              new CompanyTypeData(11L, "S.A.", 1), new CompanyTypeData(10L, "S.C.", 2));
    }
  }

  private static GenericContainer<?> newDatabase(boolean mariaDb) {
    return mariaDb
        ? new GenericContainer<>("mariadb:11.4")
            .withEnv("MARIADB_ROOT_PASSWORD", "test")
            .withEnv("MARIADB_DATABASE", "test")
            .withExposedPorts(3306)
            .waitingFor(Wait.forLogMessage(".*ready for connections.*\\n", 2))
        : new PostgreSQLContainer<>("postgres:15-alpine");
  }

  private static DriverManagerDataSource dataSource(GenericContainer<?> database) {
    return database instanceof PostgreSQLContainer<?> postgres
        ? new DriverManagerDataSource(
            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
        : new DriverManagerDataSource(
            "jdbc:mariadb://" + database.getHost() + ":" + database.getMappedPort(3306) + "/test",
            "root",
            "test");
  }
}
