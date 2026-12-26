/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.service;

import java.util.concurrent.atomic.AtomicInteger;
import liquibase.integration.spring.SpringLiquibase;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.lifecycle.Startables;

/** PostgreSQL and MariaDB with changelog 113, started once for all the tests that use them. */
final class ShareholderTestDatabase {

  private static final PostgreSQLContainer<?> POSTGRES =
      new PostgreSQLContainer<>("postgres:15-alpine");
  private static final GenericContainer<?> MARIADB =
      new GenericContainer<>("mariadb:11.4")
          .withEnv("MARIADB_ROOT_PASSWORD", "test")
          .withExposedPorts(3306)
          .waitingFor(Wait.forLogMessage(".*ready for connections.*\\n", 2));
  private static final AtomicInteger DATABASES = new AtomicInteger();

  static {
    Startables.deepStart(POSTGRES, MARIADB).join();
  }

  private ShareholderTestDatabase() {}

  /** Only the columns of Fineract that are read, a company of the north office, and 113 twice. */
  static JdbcTemplate prepare(boolean mariaDb) throws Exception {
    final var dataSource = newDatabase(mariaDb);
    final var jdbc = new JdbcTemplate(dataSource);
    jdbc.execute("CREATE TABLE m_office (id BIGINT PRIMARY KEY, hierarchy VARCHAR(100))");
    jdbc.execute(
        "CREATE TABLE m_client (id BIGINT PRIMARY KEY, office_id BIGINT, display_name"
            + " VARCHAR(160))");
    jdbc.execute("CREATE TABLE m_appselfservice_user (id BIGINT PRIMARY KEY, enabled BOOLEAN)");
    jdbc.execute(
        "CREATE TABLE m_selfservice_user_client_mapping (appuser_id BIGINT, client_id BIGINT)");
    final String autoId =
        mariaDb ? "id BIGINT AUTO_INCREMENT PRIMARY KEY" : "id BIGSERIAL PRIMARY KEY";
    jdbc.execute("CREATE TABLE c_external_service (" + autoId + ", name VARCHAR(100))");
    jdbc.execute(
        "CREATE TABLE c_external_service_properties (external_service_id BIGINT, name"
            + " VARCHAR(150), value VARCHAR(250))");
    jdbc.execute(
        "CREATE TABLE m_permission ("
            + autoId
            + ", grouping VARCHAR(45), code VARCHAR(100), entity_name VARCHAR(100), action_name"
            + " VARCHAR(100), can_maker_checker BOOLEAN)");
    jdbc.execute("CREATE TABLE m_role_permission (role_id BIGINT, permission_id BIGINT)");
    jdbc.update("INSERT INTO m_office VALUES (1, '.'), (2, '.2.'), (3, '.3.')");
    jdbc.update("INSERT INTO m_client VALUES (10, 2, 'EMPRESA DE PRUEBA'), (11, 3, 'OTRA')");
    jdbc.update("INSERT INTO m_appselfservice_user VALUES (1, ?)", false);
    jdbc.update("INSERT INTO m_selfservice_user_client_mapping VALUES (1, 10)");
    migrate(dataSource);
    migrate(dataSource);
    return jdbc;
  }

  private static void migrate(DriverManagerDataSource dataSource) throws Exception {
    final var liquibase = new SpringLiquibase();
    liquibase.setDataSource(dataSource);
    liquibase.setChangeLog(
        "classpath:/db/changelog/tenant/module/selfservice/parts/113-shareholders.xml");
    liquibase.afterPropertiesSet();
  }

  /** An empty database of its own for each test. */
  private static DriverManagerDataSource newDatabase(boolean mariaDb) {
    final String name = "test" + DATABASES.incrementAndGet();
    new JdbcTemplate(dataSource(mariaDb, mariaDb ? "" : POSTGRES.getDatabaseName()))
        .execute("CREATE DATABASE " + name);
    return dataSource(mariaDb, name);
  }

  private static DriverManagerDataSource dataSource(boolean mariaDb, String name) {
    return mariaDb
        ? new DriverManagerDataSource(
            "jdbc:mariadb://" + MARIADB.getHost() + ":" + MARIADB.getMappedPort(3306) + "/" + name,
            "root",
            "test")
        : new DriverManagerDataSource(
            "jdbc:postgresql://"
                + POSTGRES.getHost()
                + ":"
                + POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT)
                + "/"
                + name,
            POSTGRES.getUsername(),
            POSTGRES.getPassword());
  }
}
