/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import liquibase.exception.LiquibaseException;
import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;

class OfficeGeolocationMigrationIntegrationTest {

  private static final String ROOT = "classpath:/db/changelog/tenant/module/selfservice/parts/";
  private static final String GEOLOCATION = "m_selfservice_office_geolocation";

  private static final String PRECISION_CHANGELOG =
      "092-office-geolocation-coordinate-precision.xml";

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void widensLegacyColumnsAndPreservesExistingCoordinates(boolean mariaDb) throws Exception {
    try (GenericContainer<?> database = newDatabase(mariaDb)) {
      final var dataSource = prepareLegacyDatabase(database);
      final var jdbc = new JdbcTemplate(dataSource);
      jdbc.update(
          "INSERT INTO "
              + GEOLOCATION
              + " (office_id, latitude, longitude) VALUES (1, 22.1234567, -102.292386)");

      migrate(dataSource, PRECISION_CHANGELOG);

      assertCoordinate(jdbc, "latitude", "22.1234567");
      assertCoordinate(jdbc, "longitude", "-102.292386");
      jdbc.update("UPDATE " + GEOLOCATION + " SET longitude = -98.8157849987458");
      migrate(dataSource, PRECISION_CHANGELOG);
      assertCoordinate(jdbc, "longitude", "-98.8157849987458");
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void widensRemainingColumnAfterPartialUpgrade(boolean mariaDb) throws Exception {
    try (GenericContainer<?> database = newDatabase(mariaDb)) {
      final var dataSource = prepareLegacyDatabase(database);
      final var jdbc = new JdbcTemplate(dataSource);
      changeLatitudePrecision(jdbc, mariaDb, "DECIMAL(16,13)");

      migrate(dataSource, PRECISION_CHANGELOG);

      jdbc.update(
          "INSERT INTO "
              + GEOLOCATION
              + " (office_id, latitude, longitude) VALUES (1, 22.1234567890123,"
              + " -98.8157849987458)");
      assertCoordinate(jdbc, "latitude", "22.1234567890123");
      assertCoordinate(jdbc, "longitude", "-98.8157849987458");
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void rejectsNarrowedColumnAfterMigrationWasRecorded(boolean mariaDb) throws Exception {
    try (GenericContainer<?> database = newDatabase(mariaDb)) {
      final var dataSource = prepareLegacyDatabase(database);
      migrate(dataSource, PRECISION_CHANGELOG);
      changeLatitudePrecision(new JdbcTemplate(dataSource), mariaDb, "DECIMAL(10,7)");

      assertThatThrownBy(() -> migrate(dataSource, PRECISION_CHANGELOG))
          .isInstanceOf(LiquibaseException.class)
          .hasStackTraceContaining(
              "coordinate storage still lacks 3 integer and 13 fractional digits");
    }
  }

  @Test
  void rejectsAnIncompatibleMariaDbDefault() throws Exception {
    try (GenericContainer<?> database = newDatabase(true)) {
      final var dataSource = prepareLegacyDatabase(database);
      new JdbcTemplate(dataSource)
          .execute(
              "ALTER TABLE "
                  + GEOLOCATION
                  + " MODIFY COLUMN latitude DECIMAL(10,7) NOT NULL DEFAULT 1");

      assertThatThrownBy(() -> migrate(dataSource, PRECISION_CHANGELOG))
          .isInstanceOf(LiquibaseException.class)
          .hasStackTraceContaining("Review incompatible schemas before upgrading");
    }
  }

  private static void assertCoordinate(JdbcTemplate jdbc, String field, String expected) {
    assertThat(jdbc.queryForObject("SELECT " + field + " FROM " + GEOLOCATION, BigDecimal.class))
        .isEqualByComparingTo(expected);
  }

  private static void changeLatitudePrecision(JdbcTemplate jdbc, boolean mariaDb, String type) {
    final String alteration =
        mariaDb
            ? " MODIFY COLUMN latitude " + type + " NOT NULL"
            : " ALTER COLUMN latitude TYPE " + type;
    jdbc.execute("ALTER TABLE " + GEOLOCATION + alteration);
  }

  private static GenericContainer<?> newDatabase(boolean mariaDb) {
    if (!mariaDb) {
      return new PostgreSQLContainer<>("postgres:15-alpine");
    }
    return new GenericContainer<>("mariadb:11.4")
        .withEnv("MARIADB_ROOT_PASSWORD", "office-test")
        .withEnv("MARIADB_DATABASE", "offices")
        .withEnv("MARIADB_USER", "offices")
        .withEnv("MARIADB_PASSWORD", "office-test")
        .withExposedPorts(3306)
        .waitingFor(Wait.forListeningPort());
  }

  private static DriverManagerDataSource prepareLegacyDatabase(GenericContainer<?> database)
      throws Exception {
    database.start();
    final var dataSource = dataSource(database);
    final var jdbc = new JdbcTemplate(dataSource);
    jdbc.execute("CREATE TABLE m_office (id BIGINT PRIMARY KEY)");
    jdbc.update("INSERT INTO m_office VALUES (1)");
    migrate(dataSource, "020-create-selfservice-office-geolocation-table.xml");
    return dataSource;
  }

  private static DriverManagerDataSource dataSource(GenericContainer<?> database) {
    if (database instanceof PostgreSQLContainer<?> postgres) {
      return new DriverManagerDataSource(
          postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }
    return new DriverManagerDataSource(
        "jdbc:mariadb://%s:%d/offices".formatted(database.getHost(), database.getMappedPort(3306)),
        "offices",
        "office-test");
  }

  private static void migrate(DriverManagerDataSource dataSource, String changelog)
      throws Exception {
    final var liquibase = new SpringLiquibase();
    liquibase.setDataSource(dataSource);
    liquibase.setChangeLog(ROOT + changelog);
    liquibase.afterPropertiesSet();
  }
}
