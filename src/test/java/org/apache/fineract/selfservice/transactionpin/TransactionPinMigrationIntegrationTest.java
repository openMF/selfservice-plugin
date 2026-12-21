/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;

/**
 * Runs the transaction PIN changelogs (096 tables, policy seed and wider channel column; 097
 * notification templates) on PostgreSQL and MariaDB, on top of the step-up challenge table.
 */
class TransactionPinMigrationIntegrationTest {

  private static final String ROOT = "classpath:/db/changelog/tenant/module/selfservice/parts/";
  private static final String SERVICE = "SELF_SERVICE_TRANSACTION_PIN";

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void createsTablesPolicySeedAndTemplates_andIsRepeatable(boolean mariaDb) throws Exception {
    try (GenericContainer<?> database = newDatabase(mariaDb)) {
      final var dataSource = prepareDatabase(database, mariaDb);
      final var jdbc = new JdbcTemplate(dataSource);

      migrate(dataSource, "096-transaction-pin.xml");
      migrate(dataSource, "097-add-notification-messages-transaction-pin.xml");
      // A second run must change nothing.
      migrate(dataSource, "096-transaction-pin.xml");
      migrate(dataSource, "097-add-notification-messages-transaction-pin.xml");

      assertThat(count(jdbc, "m_selfservice_transaction_pin")).isZero();
      assertThat(count(jdbc, "m_selfservice_transaction_pin_history")).isZero();
      assertThat(
              jdbc.queryForObject(
                  "SELECT COUNT(*) FROM c_external_service WHERE name = ?", Integer.class, SERVICE))
          .isEqualTo(1);
      assertThat(
              jdbc.queryForObject(
                  "SELECT COUNT(*) FROM c_external_service_properties", Integer.class))
          .isEqualTo(9);
      assertThat(property(jdbc, "enabled")).isEqualTo("false");
      assertThat(property(jdbc, "maxAttempts")).isEqualTo("5");
      assertThat(property(jdbc, "protectedActions"))
          .isEqualTo("TPT_TRANSFER,OWN_TRANSFER,CONFIRM_TRANSFER,APPROVE_SECOND_SIGNATURE");
      assertThat(
              jdbc.queryForObject(
                  "SELECT COUNT(*) FROM m_template WHERE name LIKE 'SELF_SERVICE_TRANSACTION_PIN%'",
                  Integer.class))
          .isEqualTo(6);
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void widensTheChannelColumnAndKeepsItMandatory(boolean mariaDb) throws Exception {
    try (GenericContainer<?> database = newDatabase(mariaDb)) {
      final var dataSource = prepareDatabase(database, mariaDb);
      final var jdbc = new JdbcTemplate(dataSource);
      assertThat(channelLength(jdbc)).isEqualTo(10);

      migrate(dataSource, "096-transaction-pin.xml");

      assertThat(channelLength(jdbc)).isEqualTo(20);
      assertThat(
              jdbc.queryForObject(
                  "SELECT is_nullable FROM information_schema.columns WHERE table_name ="
                      + " 'm_selfservice_stepup_challenge' AND column_name = 'channel' AND"
                      + " table_schema = "
                      + (mariaDb ? "DATABASE()" : "current_schema()"),
                  String.class))
          .isEqualTo("NO");
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aUserCanHaveOnlyOnePin(boolean mariaDb) throws Exception {
    try (GenericContainer<?> database = newDatabase(mariaDb)) {
      final var dataSource = prepareDatabase(database, mariaDb);
      final var jdbc = new JdbcTemplate(dataSource);
      migrate(dataSource, "096-transaction-pin.xml");
      final String insert =
          "INSERT INTO m_selfservice_transaction_pin (appuser_id, pin_hash, status, enrolled_at)"
              + " VALUES (7, 'hash', 'ACTIVE', '2026-12-21 10:00:00')";

      jdbc.update(insert);

      assertThatThrownBy(() -> jdbc.update(insert)).isInstanceOf(DataAccessException.class);
      assertThat(
              jdbc.queryForObject(
                  "SELECT failed_attempts + pepper_version FROM m_selfservice_transaction_pin",
                  Integer.class))
          .isEqualTo(1);
    }
  }

  private static int count(JdbcTemplate jdbc, String table) {
    return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
  }

  private static String property(JdbcTemplate jdbc, String name) {
    return jdbc.queryForObject(
        "SELECT value FROM c_external_service_properties WHERE name = ?", String.class, name);
  }

  private static int channelLength(JdbcTemplate jdbc) {
    return jdbc.queryForObject(
        "SELECT character_maximum_length FROM information_schema.columns WHERE table_name ="
            + " 'm_selfservice_stepup_challenge' AND column_name = 'channel'",
        Integer.class);
  }

  private static GenericContainer<?> newDatabase(boolean mariaDb) {
    if (!mariaDb) {
      return new PostgreSQLContainer<>("postgres:15-alpine");
    }
    return new GenericContainer<>("mariadb:11.4")
        .withEnv("MARIADB_ROOT_PASSWORD", "pin-test")
        .withEnv("MARIADB_DATABASE", "pins")
        .withEnv("MARIADB_USER", "pins")
        .withEnv("MARIADB_PASSWORD", "pin-test")
        .withExposedPorts(3306)
        .waitingFor(Wait.forListeningPort());
  }

  /** Minimal slice of the Fineract core schema that the changelogs touch, plus the 082 table. */
  private static DriverManagerDataSource prepareDatabase(
      GenericContainer<?> database, boolean mariaDb) throws Exception {
    database.start();
    final var dataSource = dataSource(database);
    final var jdbc = new JdbcTemplate(dataSource);
    final String id = mariaDb ? "BIGINT AUTO_INCREMENT PRIMARY KEY" : "BIGSERIAL PRIMARY KEY";
    jdbc.execute("CREATE TABLE c_external_service (id " + id + ", name VARCHAR(50) NOT NULL)");
    jdbc.execute(
        "CREATE TABLE c_external_service_properties (id "
            + id
            + ", name VARCHAR(150) NOT NULL, value VARCHAR(250), external_service_id BIGINT NOT"
            + " NULL)");
    jdbc.execute(
        "CREATE TABLE m_template (id "
            + id
            + ", name VARCHAR(255) NOT NULL, text TEXT, entity INT, type INT)");
    migrate(dataSource, "082-create-stepup-challenge-table.xml");
    return dataSource;
  }

  private static DriverManagerDataSource dataSource(GenericContainer<?> database) {
    if (database instanceof PostgreSQLContainer<?> postgres) {
      return new DriverManagerDataSource(
          postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }
    return new DriverManagerDataSource(
        "jdbc:mariadb://%s:%d/pins".formatted(database.getHost(), database.getMappedPort(3306)),
        "pins",
        "pin-test");
  }

  private static void migrate(DriverManagerDataSource dataSource, String changelog)
      throws Exception {
    final var liquibase = new SpringLiquibase();
    liquibase.setDataSource(dataSource);
    liquibase.setChangeLog(ROOT + changelog);
    liquibase.afterPropertiesSet();
  }
}
