/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import liquibase.integration.spring.SpringLiquibase;
import org.apache.fineract.selfservice.shareholder.domain.DeclaredShareholder;
import org.apache.fineract.selfservice.shareholder.domain.Shareholder;
import org.apache.fineract.selfservice.shareholder.domain.Shareholder.Status;
import org.apache.fineract.selfservice.shareholder.domain.ShareholderDocumentKind;
import org.apache.fineract.selfservice.shareholder.service.ShareholderRepository.StaffAction;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.lifecycle.Startables;

/** Runs changelog 113 and every query of the repository on PostgreSQL and MariaDB. */
class ShareholderRepositoryIntegrationTest {

  private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 26, 10, 0);
  private static final LocalDateTime EXPIRES = NOW.plusDays(7);
  private static final String HEAD = ".";
  private static final String NORTH = ".2.";
  private static final String SOUTH = ".3.";

  private static final PostgreSQLContainer<?> POSTGRES =
      new PostgreSQLContainer<>("postgres:15-alpine");
  private static final GenericContainer<?> MARIADB =
      new GenericContainer<>("mariadb:11.4")
          .withEnv("MARIADB_ROOT_PASSWORD", "test")
          .withExposedPorts(3306)
          .waitingFor(Wait.forLogMessage(".*ready for connections.*\\n", 2));
  private static final AtomicInteger DATABASES = new AtomicInteger();

  @BeforeAll
  static void start() {
    Startables.deepStart(POSTGRES, MARIADB).join();
  }

  @AfterAll
  static void stop() {
    POSTGRES.stop();
    MARIADB.stop();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void followsAShareholderFromTheEnrolmentToTheDecision(boolean mariaDb) throws Exception {
    final var jdbc = prepare(mariaDb);
    final var repository = new ShareholderRepository(jdbc);
    repository.insertOwnership(10L, false, NOW);
    repository.insert(10L, "ACC-1", declared("25", "ana@example.org"), NOW);
    assertThat(repository.findNoMajorShareholders(10L)).contains(false);
    assertThat(repository.findNoMajorShareholders(11L)).isEmpty();

    // nobody is invited before the representative is active
    repository.releaseActivated(NOW);
    assertThat(repository.dueInvitations(NOW, 50)).isEmpty();
    jdbc.update("UPDATE m_appselfservice_user SET enabled = ? WHERE id = 1", true);
    repository.releaseActivated(NOW);
    final List<Long> due = repository.dueInvitations(NOW, 50);
    assertThat(due).hasSize(1);
    final Long id = due.get(0);

    // of two nodes only one gets the invitation, and a failure is tried again later
    assertThat(repository.claimInvitation(id, "t1", EXPIRES, NOW, NOW.plusMinutes(1))).contains(1);
    assertThat(repository.claimInvitation(id, "t2", EXPIRES, NOW, NOW.plusMinutes(1))).isEmpty();
    repository.markInviteError(id, "t1", "refused", NOW.plusMinutes(5), false);
    assertThat(repository.dueInvitations(NOW.plusMinutes(4), 50)).isEmpty();
    final LocalDateTime later = NOW.plusMinutes(5);
    assertThat(repository.claimInvitation(id, "t3", EXPIRES, later, later.plusMinutes(1)))
        .contains(2);
    repository.markInvited(id, "t3", NOW);
    assertThat(repository.findByTokenHash("t1")).isEmpty();
    assertThat(repository.findByTokenHash("t3")).isPresent();
    repository.releaseActivated(later);
    assertThat(repository.dueInvitations(NOW.plusDays(1), 50)).isEmpty();

    // the session of the person
    repository.addPhoneFailure(id);
    assertThat(repository.findById(id).orElseThrow().phoneFailures()).isEqualTo(1);
    assertThat(repository.findConsents(id)).isEmpty();
    repository.openSession(id, "s1", NOW.plusMinutes(15), "{\"privacy\":true}");
    assertThat(repository.findConsents(id)).contains("{\"privacy\":true}");
    assertThat(repository.findBySession("s1", NOW.plusMinutes(15))).isEmpty();
    assertThat(repository.findBySession("s1", NOW.plusMinutes(14)))
        .hasValueSatisfying(found -> assertThat(found.status()).isEqualTo(Status.IN_PROGRESS));

    // the largest file goes in and comes out as it was; what is not sent is deleted
    final byte[] largest = new byte[ShareholderDocumentKind.MAX_BYTES];
    new Random(1).nextBytes(largest); // like a photo: MariaDB escapes some of the bytes
    repository.putDocument(id, ShareholderDocumentKind.ID_FRONT, "image/png", new byte[] {1});
    repository.putDocument(id, ShareholderDocumentKind.ID_FRONT, "image/jpeg", largest);
    repository.putDocument(id, ShareholderDocumentKind.PASSPORT, "image/png", new byte[] {2});
    final var documents = repository.documents(id);
    assertThat(documents).hasSize(2);
    assertThat(documents.get(0).size()).isEqualTo(largest.length);
    assertThat(repository.content(documents.get(0).id())).isEqualTo(largest);
    repository.moveDocument(documents.get(0).id(), 77L);
    repository.removeUnsentDocuments(id);
    assertThat(repository.documents(id))
        .singleElement()
        .satisfies(document -> assertThat(document.documentId()).isEqualTo(77L));
    assertThat(count(jdbc, "m_selfservice_shareholder_document WHERE content IS NOT NULL"))
        .isZero();

    // staff
    repository.saveData(id, "{}");
    repository.markSubmitted(id, "{}", NOW);
    repository.decide(id, Status.IN_PROGRESS, 5L, null, "La foto no se lee", NOW);
    repository.insertAction(id, new StaffAction("RETURN", 5L, NOW, null, "La foto no se lee"));
    repository.inviteAgain(id, "ana.new@example.org", NOW);
    repository.insertAction(id, new StaffAction("RESEND", 6L, NOW, "ana@example.org", null));
    assertThat(repository.findByTokenHash("t3")).isEmpty();
    assertThat(repository.findBySession("s1", NOW)).isEmpty();
    assertThat(repository.actions(id))
        .containsExactly(
            new StaffAction("RETURN", 5L, NOW, null, "La foto no se lee"),
            new StaffAction("RESEND", 6L, NOW, "ana@example.org", null));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void staffOnlySeeTheCompaniesOfTheirOffices(boolean mariaDb) throws Exception {
    final var repository = new ShareholderRepository(prepare(mariaDb));
    repository.insert(10L, "ACC-1", declared("50.5", "ana@example.org"), NOW);

    for (final String allowed : List.of(HEAD, NORTH)) {
      assertThat(repository.isVisible(10L, allowed)).isTrue();
      assertThat(repository.findByFolio("ACC-1", allowed)).isPresent();
      assertThat(repository.findByStatus(Status.DECLARED, allowed, 50, 0))
          .extracting(Shareholder::percentage)
          .containsExactly(new BigDecimal("50.50"));
    }
    assertThat(repository.isVisible(10L, SOUTH)).isFalse();
    assertThat(repository.findByFolio("ACC-1", SOUTH)).isEmpty();
    assertThat(repository.findByStatus(Status.DECLARED, SOUTH, 50, 0)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void deletesOnlyWhatWasNeverSent(boolean mariaDb) throws Exception {
    final var jdbc = prepare(mariaDb);
    final var repository = new ShareholderRepository(jdbc);
    final Long abandoned = started(jdbc, repository, "ACC-1");
    final Long submitted = started(jdbc, repository, "ACC-2");
    repository.markSubmitted(submitted, "{}", NOW);
    final Long returned = started(jdbc, repository, "ACC-3");
    repository.markSubmitted(returned, "{}", NOW);
    repository.decide(returned, Status.IN_PROGRESS, 5L, null, "x", NOW);

    assertThat(repository.purgeAbandoned(EXPIRES)).isZero();
    assertThat(repository.purgeAbandoned(EXPIRES.plusSeconds(1))).isEqualTo(1);
    assertThat(repository.purgeAbandoned(EXPIRES.plusSeconds(1))).isZero();

    assertThat(repository.findById(abandoned).orElseThrow().data()).isNull();
    assertThat(repository.documents(abandoned)).isEmpty();
    for (final Long kept : List.of(submitted, returned)) {
      assertThat(repository.findById(kept).orElseThrow().data()).isEqualTo("{\"a\":1}");
      assertThat(repository.documents(kept)).hasSize(1);
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void startsSwitchedOffAndGivesNobodyThePermissions(boolean mariaDb) throws Exception {
    final var jdbc = prepare(mariaDb); // the changelog ran twice

    assertThat(
            jdbc.queryForObject(
                "SELECT value FROM c_external_service_properties WHERE name = 'enabled'",
                String.class))
        .isEqualTo("false");
    assertThat(count(jdbc, "c_external_service_properties")).isEqualTo(6);
    assertThat(count(jdbc, "m_permission")).isEqualTo(3);
    assertThat(count(jdbc, "m_role_permission")).isZero();
  }

  private static Long started(JdbcTemplate jdbc, ShareholderRepository repository, String folio) {
    repository.insert(10L, folio, declared("25", "ana@example.org"), NOW);
    final Long id =
        jdbc.queryForObject(
            "SELECT id FROM m_selfservice_shareholder WHERE folio = ?", Long.class, folio);
    jdbc.update(
        "UPDATE m_selfservice_shareholder SET token_expires_at = ? WHERE id = ?", EXPIRES, id);
    repository.openSession(id, "session-" + folio, NOW, "{}");
    repository.saveData(id, "{\"a\":1}");
    repository.putDocument(id, ShareholderDocumentKind.ID_FRONT, "image/png", new byte[] {1});
    return id;
  }

  private static DeclaredShareholder declared(String percentage, String email) {
    return new DeclaredShareholder("ANA PRUEBA", new BigDecimal(percentage), "5500000001", email);
  }

  private static int count(JdbcTemplate jdbc, String from) {
    return jdbc.queryForObject("SELECT COUNT(*) FROM " + from, Integer.class);
  }

  /** Only the columns of Fineract that are read, a company of the north office, and 113 twice. */
  private static JdbcTemplate prepare(boolean mariaDb) throws Exception {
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
