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
 * Runs the transaction PIN changelogs (096: PIN, history, authorization challenges and grants and
 * the policy seed; 097: notification templates) on PostgreSQL and MariaDB.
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
      assertThat(count(jdbc, "m_selfservice_transaction_authorization_challenge")).isZero();
      assertThat(count(jdbc, "m_selfservice_transaction_authorization_grant")).isZero();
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
  void challengesAndGrants_areBoundTogetherAndUnique(boolean mariaDb) throws Exception {
    try (GenericContainer<?> database = newDatabase(mariaDb)) {
      final var dataSource = prepareDatabase(database, mariaDb);
      final var jdbc = new JdbcTemplate(dataSource);
      migrate(dataSource, "096-transaction-pin.xml");
      final String challenge =
          "INSERT INTO m_selfservice_transaction_authorization_challenge (public_id, appuser_id,"
              + " session_hash, operation_type, payload_hash, status, max_attempts, expires_at,"
              + " created_at) VALUES ('c-1', 7, 's', 'TPT_TRANSFER', 'p', 'PENDING', 5,"
              + " '2026-12-21 10:02:00', '2026-12-21 10:00:00')";
      jdbc.update(challenge);
      final Long challengeId =
          jdbc.queryForObject(
              "SELECT id FROM m_selfservice_transaction_authorization_challenge", Long.class);
      final String grant =
          "INSERT INTO m_selfservice_transaction_authorization_grant (challenge_id, appuser_id,"
              + " session_hash, operation_type, payload_hash, grant_hash, credential_version,"
              + " status, expires_at, created_at) VALUES ("
              + challengeId
              + ", 7, 's', 'TPT_TRANSFER', 'p', 'g-1', 1, 'ISSUED', '2026-12-21 10:01:00',"
              + " '2026-12-21 10:00:00')";

      jdbc.update(grant);

      // The public id and the grant digest are unique, and a grant needs a real challenge.
      assertThatThrownBy(() -> jdbc.update(challenge)).isInstanceOf(DataAccessException.class);
      assertThatThrownBy(() -> jdbc.update(grant)).isInstanceOf(DataAccessException.class);
      assertThatThrownBy(
              () ->
                  jdbc.update(
                      grant
                          .replace("VALUES (" + challengeId, "VALUES (999999")
                          .replace("'g-1'", "'g-2'")))
          .isInstanceOf(DataAccessException.class);
      // Defaults: a grant starts without the additional factor.
      assertThat(
              jdbc.queryForObject(
                  "SELECT additional_factor_verified FROM"
                      + " m_selfservice_transaction_authorization_grant",
                  Boolean.class))
          .isFalse();
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void challengeDetails_areAnOptionalColumnAndTheMigrationIsRepeatable(boolean mariaDb)
      throws Exception {
    try (GenericContainer<?> database = newDatabase(mariaDb)) {
      final var dataSource = prepareDatabase(database, mariaDb);
      final var jdbc = new JdbcTemplate(dataSource);
      migrate(dataSource, "096-transaction-pin.xml");
      jdbc.update(
          "INSERT INTO m_selfservice_transaction_authorization_challenge (public_id, appuser_id,"
              + " session_hash, operation_type, payload_hash, status, max_attempts, expires_at,"
              + " created_at) VALUES ('c-old', 7, 's', 'TPT_TRANSFER', 'p', 'PENDING', 5,"
              + " '2026-12-21 10:02:00', '2026-12-21 10:00:00')");

      migrate(dataSource, "098-transaction-authorization-challenge-details.xml");
      migrate(dataSource, "098-transaction-authorization-challenge-details.xml");

      // Existing challenges keep working and simply have no details.
      assertThat(
              jdbc.queryForObject(
                  "SELECT details_json FROM m_selfservice_transaction_authorization_challenge"
                      + " WHERE public_id = 'c-old'",
                  String.class))
          .isNull();
      jdbc.update(
          "UPDATE m_selfservice_transaction_authorization_challenge SET details_json ="
              + " '{\"amount\":\"1\"}' WHERE public_id = 'c-old'");
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void beneficiaryActions_areAddedToTheStockPolicyOnly(boolean mariaDb) throws Exception {
    final String stock = "TPT_TRANSFER,OWN_TRANSFER,CONFIRM_TRANSFER,APPROVE_SECOND_SIGNATURE";
    final String read =
        "SELECT esp.value FROM c_external_service_properties esp WHERE esp.name ="
            + " 'protectedActions' AND esp.external_service_id = (SELECT id FROM"
            + " c_external_service WHERE name = 'SELF_SERVICE_TRANSACTION_PIN')";
    try (GenericContainer<?> database = newDatabase(mariaDb)) {
      final var dataSource = prepareDatabase(database, mariaDb);
      final var jdbc = new JdbcTemplate(dataSource);
      migrate(dataSource, "096-transaction-pin.xml");
      assertThat(jdbc.queryForObject(read, String.class)).isEqualTo(stock);

      migrate(dataSource, "099-transaction-pin-beneficiary-actions.xml");
      migrate(dataSource, "099-transaction-pin-beneficiary-actions.xml");

      assertThat(jdbc.queryForObject(read, String.class))
          .isEqualTo(stock + ",ADD_BENEFICIARY,UPDATE_BENEFICIARY,DELETE_BENEFICIARY");
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aNarrowedOrCustomPolicy_isLeftAlone(boolean mariaDb) throws Exception {
    try (GenericContainer<?> database = newDatabase(mariaDb)) {
      final var dataSource = prepareDatabase(database, mariaDb);
      final var jdbc = new JdbcTemplate(dataSource);
      migrate(dataSource, "096-transaction-pin.xml");
      jdbc.update(
          "UPDATE c_external_service_properties SET value = 'TPT_TRANSFER' WHERE name ="
              + " 'protectedActions'");

      migrate(dataSource, "099-transaction-pin-beneficiary-actions.xml");

      assertThat(
              jdbc.queryForObject(
                  "SELECT value FROM c_external_service_properties WHERE name ="
                      + " 'protectedActions'",
                  String.class))
          .isEqualTo("TPT_TRANSFER");
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void remittanceAction_isAddedToTheStockPolicyOnly(boolean mariaDb) throws Exception {
    final String read =
        "SELECT esp.value FROM c_external_service_properties esp WHERE esp.name ="
            + " 'protectedActions' AND esp.external_service_id = (SELECT id FROM"
            + " c_external_service WHERE name = 'SELF_SERVICE_TRANSACTION_PIN')";
    try (GenericContainer<?> database = newDatabase(mariaDb)) {
      final var dataSource = prepareDatabase(database, mariaDb);
      final var jdbc = new JdbcTemplate(dataSource);
      migrate(dataSource, "096-transaction-pin.xml");
      migrate(dataSource, "099-transaction-pin-beneficiary-actions.xml");

      migrate(dataSource, "100-transaction-pin-remittance-action.xml");
      migrate(dataSource, "100-transaction-pin-remittance-action.xml");

      assertThat(jdbc.queryForObject(read, String.class))
          .isEqualTo(
              "TPT_TRANSFER,OWN_TRANSFER,CONFIRM_TRANSFER,APPROVE_SECOND_SIGNATURE,"
                  + "ADD_BENEFICIARY,UPDATE_BENEFICIARY,DELETE_BENEFICIARY,SEND_REMITTANCE");

      // A policy the operator narrowed is not touched by either migration.
      jdbc.update(
          "UPDATE c_external_service_properties SET value = 'TPT_TRANSFER,ADD_BENEFICIARY' WHERE"
              + " name = 'protectedActions'");
      migrate(dataSource, "099-transaction-pin-beneficiary-actions.xml");
      migrate(dataSource, "100-transaction-pin-remittance-action.xml");
      assertThat(jdbc.queryForObject(read, String.class)).isEqualTo("TPT_TRANSFER,ADD_BENEFICIARY");
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void passwordAttempts_areOneRowPerUser_startAtZero_andTheMigrationIsRepeatable(boolean mariaDb)
      throws Exception {
    try (GenericContainer<?> database = newDatabase(mariaDb)) {
      final var dataSource = prepareDatabase(database, mariaDb);
      final var jdbc = new JdbcTemplate(dataSource);
      migrate(dataSource, "101-transaction-pin-password-attempt.xml");
      migrate(dataSource, "101-transaction-pin-password-attempt.xml");

      jdbc.update(
          "INSERT INTO m_selfservice_transaction_pin_password_attempt (appuser_id) VALUES (7)");

      assertThat(
              jdbc.queryForObject(
                  "SELECT failed_attempts + version FROM"
                      + " m_selfservice_transaction_pin_password_attempt WHERE appuser_id = 7",
                  Integer.class))
          .isZero();
      assertThatThrownBy(
              () ->
                  jdbc.update(
                      "INSERT INTO m_selfservice_transaction_pin_password_attempt (appuser_id)"
                          + " VALUES (7)"))
          .isInstanceOf(DataAccessException.class);
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void dailyAmount_startsAtZeroForExistingPins_andTheThresholdIsSeededEmptyOnce(boolean mariaDb)
      throws Exception {
    try (GenericContainer<?> database = newDatabase(mariaDb)) {
      final var dataSource = prepareDatabase(database, mariaDb);
      final var jdbc = new JdbcTemplate(dataSource);
      migrate(dataSource, "096-transaction-pin.xml");
      jdbc.update(
          "INSERT INTO m_selfservice_transaction_pin (appuser_id, pin_hash, status, enrolled_at)"
              + " VALUES (7, 'hash', 'ACTIVE', '2026-12-21 10:00:00')");

      migrate(dataSource, "102-transaction-pin-daily-amount.xml");
      migrate(dataSource, "102-transaction-pin-daily-amount.xml");

      assertThat(
              jdbc.queryForObject(
                  "SELECT COUNT(*) FROM m_selfservice_transaction_pin WHERE daily_amount = 0 AND"
                      + " daily_amount_date IS NULL",
                  Integer.class))
          .isEqualTo(1);
      assertThat(property(jdbc, "additionalFactorDailyThreshold")).isEmpty();
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void retention_isSeededOnce_andAnOperatorsValueIsKept(boolean mariaDb) throws Exception {
    try (GenericContainer<?> database = newDatabase(mariaDb)) {
      final var dataSource = prepareDatabase(database, mariaDb);
      final var jdbc = new JdbcTemplate(dataSource);
      migrate(dataSource, "096-transaction-pin.xml");
      migrate(dataSource, "103-transaction-authorization-retention.xml");
      assertThat(property(jdbc, "retentionDays")).isEqualTo("30");

      jdbc.update(
          "UPDATE c_external_service_properties SET value = '90' WHERE name = 'retentionDays'");
      migrate(dataSource, "103-transaction-authorization-retention.xml");

      assertThat(property(jdbc, "retentionDays")).isEqualTo("90");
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
                  "SELECT failed_attempts + pepper_version + credential_version FROM"
                      + " m_selfservice_transaction_pin",
                  Integer.class))
          .isEqualTo(2);
    }
  }

  private static int count(JdbcTemplate jdbc, String table) {
    return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
  }

  private static String property(JdbcTemplate jdbc, String name) {
    return jdbc.queryForObject(
        "SELECT value FROM c_external_service_properties WHERE name = ?", String.class, name);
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

  /** Minimal slice of the Fineract core schema that the changelogs touch. */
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
