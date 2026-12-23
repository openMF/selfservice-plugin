/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.selfservice.office.data.BranchData.Stop;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;

class BranchDirectoryIntegrationTest {
  private static GenericContainer<?> database(boolean mariaDb) {
    if (!mariaDb) return new PostgreSQLContainer<>("postgres:15-alpine");
    return new GenericContainer<>("mariadb:11.4")
        .withEnv("MARIADB_ROOT_PASSWORD", "office-test")
        .withEnv("MARIADB_DATABASE", "offices")
        .withEnv("MARIADB_USER", "offices")
        .withEnv("MARIADB_PASSWORD", "office-test")
        .withExposedPorts(3306)
        .waitingFor(Wait.forListeningPort());
  }

  private static JdbcTemplate jdbcFor(GenericContainer<?> db) {
    if (db instanceof PostgreSQLContainer<?> pg)
      return new JdbcTemplate(
          new DriverManagerDataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()));
    return new JdbcTemplate(
        new DriverManagerDataSource(
            "jdbc:mariadb://%s:%d/offices?allowMultiQueries=true"
                .formatted(db.getHost(), db.getMappedPort(3306)),
            "offices",
            "office-test"));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void standaloneSchemaAndWeeklyStops(boolean mariaDb) {
    try (var db = database(mariaDb)) {
      db.start();
      JdbcTemplate jdbc = jdbcFor(db);
      jdbc.execute(
          """
          CREATE TABLE m_office(id bigint,hierarchy text);
          INSERT INTO m_office VALUES(1,'.1.');
          CREATE TABLE m_selfservice_office_service(id bigint,office_id bigint,service_name text,service_external_id text,working_hours text);
          INSERT INTO m_selfservice_office_service VALUES(1,1,'Cash',null,'Weekdays');
          """);
      var directory = new BranchDirectory(jdbc);
      assertThat(directory.schema()).isEqualTo(BranchDirectory.Schema.LEGACY);
      assertThat(directory.profiles(java.util.List.of(1L))).isEmpty();
      assertThat(directory.offering(java.util.List.of(1L), "Cash")).isEmpty();
      var legacy =
          directory
              .assignments(directory.schema(), ".1.%", java.util.List.of(1L))
              .get(1L)
              .getFirst();
      assertThat(legacy.getName()).isEqualTo("Cash");
      assertThat(legacy.getWorkingHours()).isEqualTo("Weekdays");
      assertThat(legacy.getRequirements()).isEmpty();
      jdbc.execute(
          """
          ALTER TABLE m_selfservice_office_service ADD COLUMN catalog_service_id bigint;
          INSERT INTO m_selfservice_office_service VALUES(2,1,'Linked',null,null,3);
          """);
      var partial = directory.schema();
      assertThat(partial.hasCatalogLink()).isTrue();
      assertThat(partial.canReadLinkedServices()).isFalse();
      assertThat(directory.assignments(partial, ".1.%", java.util.List.of(1L)).get(1L))
          .extracting(service -> service.getName())
          .containsExactly("Cash");
      jdbc.execute(
          "ALTER TABLE m_selfservice_office_service ADD COLUMN is_active boolean DEFAULT true;"
              + " UPDATE m_selfservice_office_service SET is_active=false WHERE id=1;");
      assertThat(directory.assignments(directory.schema(), ".1.%", java.util.List.of(1L)))
          .isEmpty();
      var wednesday = LocalDateTime.of(2026, 1, 7, 10, 0);
      assertThat(directory.nextStops(directory.schema(), ".1.%", java.util.List.of(1L), wednesday))
          .isEmpty();
      jdbc.execute(
          """
          CREATE TABLE m_office_operational_profile(office_id bigint,office_type text,status text,status_reason text,planned_reenable_on date);
          INSERT INTO m_office_operational_profile VALUES(1,'MOBILE','ACTIVE',null,null);
          CREATE TABLE m_office_mobile_stop(id bigint,office_id bigint,stop_name text,weekday smallint,arrival_time time,departure_time time,latitude numeric,longitude numeric,address text,is_active boolean,deleted_on timestamp NULL DEFAULT NULL);
          INSERT INTO m_office_mobile_stop VALUES
          (1,1,'A',2,'09:00','12:00',1,2,null,true,null),
          (2,1,'B',4,'09:00','12:00',2,3,null,true,null),
          (3,1,'Deleted',3,'09:00','12:00',3,4,null,true,now()),
          (4,1,'Inactive',3,'09:00','12:00',4,5,null,false,null);
          """);
      var schema = directory.schema();
      assertThat(directory.stops(schema, ".2.%", 1L, wednesday)).isEmpty();
      assertThat(directory.stops(schema, ".1.%", 1L, wednesday).get(1L))
          .extracting(Stop::name)
          .containsExactly("B", "A");
      assertThat(directory.nextStops(schema, ".1.%", java.util.List.of(2L), wednesday)).isEmpty();
      assertThat(directory.nextStops(schema, ".1.%", java.util.List.of(1L), wednesday).get(1L))
          .extracting(Stop::name)
          .containsExactly("B");
      var thursday = wednesday.plusDays(1);
      assertThat(
              directory
                  .nextStops(schema, ".1.%", java.util.List.of(1L), thursday)
                  .get(1L)
                  .getFirst()
                  .ongoing(thursday))
          .isTrue();
      assertThat(directory.stops(schema, ".1.%", 1L, thursday.plusHours(2)).get(1L))
          .extracting(Stop::name)
          .containsExactly("A", "B");

      jdbc.execute(
          "INSERT INTO m_office_mobile_stop VALUES"
              + " (5,1,'Night',7,'22:00','02:00',1,2,null,true,null)");
      var sunday = LocalDateTime.of(2026, 1, 11, 22, 0);
      var night = directory.stops(schema, ".1.%", 1L, sunday).get(1L).getFirst();
      assertThat(night.ongoing(sunday)).isTrue();
      var monday = sunday.plusHours(3);
      assertThat(directory.nextStops(schema, ".1.%", java.util.List.of(1L), monday).get(1L))
          .containsExactly(night);
      assertThat(night.ongoing(monday)).isTrue();
      var departure = monday.plusHours(1);
      assertThat(night.ongoing(departure)).isFalse();
      assertThat(directory.stops(schema, ".1.%", 1L, departure).get(1L).getFirst().name())
          .isEqualTo("A");
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void catalogHonorsOrderingAndActiveFlags(boolean mariaDb) {
    try (var db = database(mariaDb)) {
      db.start();
      JdbcTemplate jdbc = jdbcFor(db);
      jdbc.execute(
          """
          CREATE TABLE m_service_catalog(id bigint,code text,name text,description text,customer_instructions text,is_active boolean,deleted_on timestamp NULL DEFAULT NULL);
          INSERT INTO m_service_catalog VALUES(1,'REM','Remittance',null,'Instructions',true,null),(2,'INACTIVE','Inactive',null,null,false,null),(3,'OLD','Deleted',null,null,true,now());
          CREATE TABLE m_service_requirement(id bigint,service_id bigint,name text,requirement_type text,description text,is_mandatory boolean,display_order integer,deleted_on timestamp NULL DEFAULT NULL);
          INSERT INTO m_service_requirement VALUES(1,1,'Sign','FORM',null,false,2,null),(2,1,'ID','DOCUMENT',null,true,1,null),(3,1,'Old','DOCUMENT',null,true,0,now());
          CREATE TABLE m_service_requirement_doc_type(requirement_id bigint,code_value_id bigint);
          INSERT INTO m_service_requirement_doc_type VALUES(2,2),(2,1);
          CREATE TABLE m_code_value(id bigint,code_value text);
          INSERT INTO m_code_value VALUES(1,'Passport'),(2,'National ID');
          """);
      var directory = new BranchDirectory(jdbc);
      assertThat(directory.catalog(null)).containsOnlyKeys(1L);
      var requirements = directory.catalog("rem").get(1L).requirements();
      assertThat(requirements).hasSize(2);
      assertThat(requirements.getFirst().name()).isEqualTo("ID");
      assertThat(requirements.getFirst().acceptedDocumentTypes())
          .containsExactly("Passport", "National ID");
      assertThat(requirements.getLast().mandatory()).isFalse();
      assertThat(directory.catalog("OLD")).isEmpty();
      jdbc.execute(
          """
                   CREATE TABLE m_office_operational_profile(office_id bigint);
                   CREATE TABLE m_office_mobile_stop(office_id bigint);
                   CREATE TABLE m_selfservice_office_service(office_id bigint,catalog_service_id bigint,is_active boolean);
          INSERT INTO m_selfservice_office_service VALUES(1,1,true),(2,1,false),(3,2,true),(4,3,true),(501,1,true),(502,1,true);
          """);
      try {
        ThreadLocalContextUtil.setTenant(
            new FineractPlatformTenant(1L, "first", "First", "UTC", null));
        assertThat(directory.schema().canReadLinkedServices()).isTrue();
        assertThat(directory.serviceExists("REM")).isTrue();
        assertThat(directory.serviceExists("OLD")).isFalse();
        assertThat(directory.offering(java.util.List.of(), "REM")).isEmpty();
        var permitted = java.util.stream.LongStream.rangeClosed(1, 501).boxed().toList();
        assertThat(directory.offering(permitted, "rem")).containsExactlyInAnyOrder(1L, 501L);
        jdbc.execute("DROP TABLE m_selfservice_office_service");
        ThreadLocalContextUtil.setTenant(
            new FineractPlatformTenant(2L, "second", "Second", "UTC", null));
        assertThat(directory.schema().canReadLinkedServices()).isFalse();
        jdbc.execute(
            "CREATE TABLE m_selfservice_office_service(catalog_service_id bigint,is_active"
                + " boolean)");
        assertThat(directory.schema().canReadLinkedServices()).isTrue();
      } finally {
        ThreadLocalContextUtil.clearTenant();
      }
    }
  }
}
