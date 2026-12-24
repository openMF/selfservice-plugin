/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.useradministration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;

/** Runs changelog 109 (users inactivated by staff) on PostgreSQL and MariaDB. */
class UserInactivatedByStaffMigrationIntegrationTest {

  private static final String ROOT = "classpath:/db/changelog/tenant/module/selfservice/parts/";
  private static final String CHANGELOG = "109-user-inactivated-by-staff.xml";

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void marksOnlyDisabledUsersWhoWereActiveBefore_andIsRepeatable(boolean mariaDb) throws Exception {
    try (GenericContainer<?> database = newDatabase(mariaDb)) {
      database.start();
      final var dataSource = dataSource(database);
      final var jdbc = new JdbcTemplate(dataSource);
      createUserTable(jdbc);
      migrate(dataSource, "085-create-activity-table.xml");
      migrate(dataSource, "068-add-onboarding-workflow.xml");
      jdbc.execute("CREATE TABLE self_service_auth_token (user_id BIGINT NOT NULL)");
      jdbc.execute(
          "CREATE TABLE m_selfservice_device_fingerprint (appuser_id BIGINT NOT NULL,"
              + " first_seen_at TIMESTAMP NOT NULL, last_seen_at TIMESTAMP NOT NULL)");
      addUser(jdbc, 1, true, false); // active, signed in
      addUser(jdbc, 2, false, false); // disabled, recorded login
      addUser(jdbc, 3, false, false); // disabled, session token
      addUser(jdbc, 4, false, false); // disabled, device seen again
      addUser(jdbc, 5, false, false); // never confirmed: only the sign-up device
      addUser(jdbc, 6, false, false); // never confirmed: only a failed login
      addUser(jdbc, 7, false, true); // deleted, signed in
      addUser(jdbc, 8, false, false); // disabled, confirmed, sign-ins already purged
      addUser(jdbc, 9, false, false); // never confirmed: the confirmation step is pending
      addUser(jdbc, 10, true, false); // active, confirmed
      addActivity(jdbc, 1, "LOGIN", "SUCCESS");
      addActivity(jdbc, 2, "LOGIN", "SUCCESS");
      addActivity(jdbc, 6, "LOGIN_FAILED", "FAILURE");
      addActivity(jdbc, 7, "LOGIN", "SUCCESS");
      jdbc.update("INSERT INTO self_service_auth_token (user_id) VALUES (3)");
      addDevice(jdbc, 4, "2026-12-02 10:00:00");
      addDevice(jdbc, 5, "2026-12-01 10:00:00");
      addDevice(jdbc, 8, "2026-12-01 10:00:00");
      addStep(jdbc, 8, "CONFIRMATION_CODE", "COMPLETED");
      addStep(jdbc, 9, "PASSWORD_SETUP", "COMPLETED");
      addStep(jdbc, 9, "CONFIRMATION_CODE", "PENDING");
      addStep(jdbc, 10, "CONFIRMATION_CODE", "COMPLETED");

      migrate(dataSource, CHANGELOG);
      migrate(dataSource, CHANGELOG);

      assertThat(markedUsers(jdbc)).containsExactly(2L, 3L, 4L, 8L);
      // Rows written without the column start unmarked.
      addUser(jdbc, 11, false, false);
      assertThat(markedUsers(jdbc)).containsExactly(2L, 3L, 4L, 8L);
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void addsTheColumnWhenThereIsNoSignInHistory(boolean mariaDb) throws Exception {
    try (GenericContainer<?> database = newDatabase(mariaDb)) {
      database.start();
      final var dataSource = dataSource(database);
      final var jdbc = new JdbcTemplate(dataSource);
      createUserTable(jdbc);
      addUser(jdbc, 1, false, false);

      migrate(dataSource, CHANGELOG);

      assertThat(markedUsers(jdbc)).isEmpty();
    }
  }

  private static List<Long> markedUsers(JdbcTemplate jdbc) {
    return jdbc.queryForList(
        "SELECT id FROM m_appselfservice_user WHERE inactivated_by_staff = true ORDER BY id",
        Long.class);
  }

  /** Only the columns the changelog reads. */
  private static void createUserTable(JdbcTemplate jdbc) {
    jdbc.execute(
        "CREATE TABLE m_appselfservice_user (id BIGINT PRIMARY KEY, enabled BOOLEAN NOT NULL,"
            + " is_deleted BOOLEAN NOT NULL)");
  }

  private static void addUser(JdbcTemplate jdbc, long id, boolean enabled, boolean deleted) {
    jdbc.update(
        "INSERT INTO m_appselfservice_user (id, enabled, is_deleted) VALUES (?, ?, ?)",
        id,
        enabled,
        deleted);
  }

  private static void addActivity(JdbcTemplate jdbc, long userId, String type, String outcome) {
    jdbc.update(
        "INSERT INTO m_selfservice_activity (appuser_id, activity_type, outcome, created_at)"
            + " VALUES (?, ?, ?, '2026-12-01 10:00:00')",
        userId,
        type,
        outcome);
  }

  /** A device first seen at the sign-up, on 1 December at 10:00. */
  private static void addDevice(JdbcTemplate jdbc, long userId, String lastSeenAt) {
    jdbc.update(
        "INSERT INTO m_selfservice_device_fingerprint (appuser_id, first_seen_at, last_seen_at)"
            + " VALUES ("
            + userId
            + ", '2026-12-01 10:00:00', '"
            + lastSeenAt
            + "')");
  }

  private static void addStep(JdbcTemplate jdbc, long userId, String stepCode, String status) {
    jdbc.update(
        "INSERT INTO m_selfservice_onboarding_step (appuser_id, step_def_id, status, created_at,"
            + " updated_at) SELECT ?, id, ?, '2026-12-01 10:00:00', '2026-12-01 10:00:00' FROM"
            + " m_selfservice_onboarding_step_def WHERE step_code = ?",
        userId,
        status,
        stepCode);
  }

  private static GenericContainer<?> newDatabase(boolean mariaDb) {
    if (!mariaDb) {
      return new PostgreSQLContainer<>("postgres:15-alpine");
    }
    return new GenericContainer<>("mariadb:11.4")
        .withEnv("MARIADB_ROOT_PASSWORD", "users-test")
        .withEnv("MARIADB_DATABASE", "users")
        .withEnv("MARIADB_USER", "users")
        .withEnv("MARIADB_PASSWORD", "users-test")
        .withExposedPorts(3306)
        .waitingFor(Wait.forListeningPort());
  }

  private static DriverManagerDataSource dataSource(GenericContainer<?> database) {
    if (database instanceof PostgreSQLContainer<?> postgres) {
      return new DriverManagerDataSource(
          postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }
    return new DriverManagerDataSource(
        "jdbc:mariadb://%s:%d/users".formatted(database.getHost(), database.getMappedPort(3306)),
        "users",
        "users-test");
  }

  private static void migrate(DriverManagerDataSource dataSource, String changelog)
      throws Exception {
    final var liquibase = new SpringLiquibase();
    liquibase.setDataSource(dataSource);
    liquibase.setChangeLog(ROOT + changelog);
    liquibase.afterPropertiesSet();
  }
}
