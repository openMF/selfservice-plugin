/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManagerFactory;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import liquibase.integration.spring.SpringLiquibase;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.selfservice.account.data.RemittanceConfirmRequest;
import org.apache.fineract.selfservice.account.domain.SelfServiceRemittance;
import org.apache.fineract.selfservice.account.domain.SelfServiceRemittanceRepository;
import org.apache.fineract.selfservice.security.guard.SelfServiceOwnershipGuard;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserClientMapping;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;
import org.springframework.orm.jpa.vendor.EclipseLinkJpaVendorAdapter;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class RemittanceAuditIntegrationTest {

  private static final String CHANGELOG = "classpath:db/changelog/tenant/module/selfservice/parts/";
  private static final String INSERT =
      "INSERT INTO m_selfservice_remittance"
          + " (app_selfservice_user_id, client_id, vendor, operation_type, pin, status)"
          + " VALUES (11, 7, ?, 'PAYOUT', ?, ?)";

  @Container
  private static final PostgreSQLContainer<?> POSTGRES =
      new PostgreSQLContainer<>("postgres:15-alpine");

  private static AnnotationConfigApplicationContext context;
  private static JdbcTemplate jdbc;
  private static SelfServiceRemittanceRepository repository;

  @BeforeAll
  static void createDatabaseAndApplyMigration() throws Exception {
    var dataSource = new HikariDataSource();
    dataSource.setJdbcUrl(POSTGRES.getJdbcUrl());
    dataSource.setUsername(POSTGRES.getUsername());
    dataSource.setPassword(POSTGRES.getPassword());
    dataSource.setMaximumPoolSize(1);
    dataSource.setConnectionTimeout(3000);
    context = new AnnotationConfigApplicationContext();
    context.registerBean(DataSource.class, () -> dataSource);
    context.registerBean(
        RemittanceExternalService.class, () -> mock(RemittanceExternalService.class));
    context.registerBean(
        RemittanceService.class,
        () ->
            service(
                context.getBean(RemittanceExternalService.class),
                context.getBean(SelfServiceRemittanceRepository.class)));
    jdbc = new JdbcTemplate(dataSource);
    migrate(dataSource, "080-create-remittance-table.xml");
    jdbc.update(INSERT, "RIA", "LEGACY", "PENDING");
    jdbc.update(INSERT, "RIA", "LEGACY", "PAID");
    jdbc.update(
        "UPDATE m_selfservice_remittance SET updated_on = CURRENT_TIMESTAMP WHERE status = 'PAID'");
    jdbc.update(INSERT, "RIA", "LEGACY", "AVAILABLE");
    jdbc.update(INSERT, "OTHER", "LEGACY", "AVAILABLE");
    jdbc.update(INSERT, "RIA", null, "PREPARED");
    jdbc.update(INSERT, "RIA", null, "PREPARED");
    migrate(dataSource, "090-enforce-remittance-audit-uniqueness.xml");

    context.register(PersistenceConfig.class);
    context.refresh();
    repository = context.getBean(SelfServiceRemittanceRepository.class);
  }

  @AfterAll
  static void closeContext() {
    if (context != null) {
      context.close();
    }
  }

  @Test
  void migrationRetainsHistoryAndSelectsTheUpdatedRowForPayoutLookup() {
    assertEquals(3, countRows("RIA", "LEGACY"));
    assertEquals("PAID", repository.findByPinAndVendor("LEGACY", "RIA").orElseThrow().getStatus());
    assertEquals(
        "AVAILABLE", repository.findByPinAndVendor("LEGACY", "OTHER").orElseThrow().getStatus());
    assertThrows(
        DuplicateKeyException.class, () -> jdbc.update(INSERT, "RIA", "LEGACY", "PENDING"));
    jdbc.update(INSERT, "RIA", null, "PREPARED");
    assertEquals(
        3,
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM m_selfservice_remittance WHERE pin IS NULL", Integer.class));
  }

  @Test
  void concurrentFirstLookupsBothSucceedAndLeaveOneAuditRow() throws Exception {
    String pin = "CONCURRENT";
    var barrier = new CyclicBarrier(2);
    var reads = new AtomicInteger();
    var synchronizedLookup = mock(SelfServiceRemittanceRepository.class, delegatesTo(repository));
    doAnswer(
            invocation -> {
              var row = repository.findByPinAndVendor(pin, "RIA");
              if (reads.incrementAndGet() <= 2) {
                assertTrue(row.isEmpty());
                barrier.await(10, TimeUnit.SECONDS);
              }
              return row;
            })
        .when(synchronizedLookup)
        .findByPinAndVendor(pin, "RIA");

    var gateway = mock(RemittanceExternalService.class);
    when(gateway.findTransaction("RIA", pin)).thenReturn("{\"status\":\"AVAILABLE\"}");
    var service = service(gateway, synchronizedLookup);

    try (var executor = Executors.newFixedThreadPool(2)) {
      var first = executor.submit(() -> service.findRemittance("RIA", pin));
      var second = executor.submit(() -> service.findRemittance("RIA", pin));
      assertEquals("AVAILABLE", first.get(20, TimeUnit.SECONDS).getStatus());
      assertEquals("AVAILABLE", second.get(20, TimeUnit.SECONDS).getStatus());
    }
    assertEquals(1, countRows("RIA", pin));
    assertEquals("AVAILABLE", service.findRemittance("RIA", pin).getStatus());
    assertEquals(1, countRows("RIA", pin));
  }

  @Test
  void sendConfirmationPreservesItsAuditWithOneConnectionWhenThePinAlreadyHasAPayoutRow() {
    String pin = "SEND-COLLISION";
    jdbc.update(INSERT, "RIA", pin, "READY_FOR_PAYOUT");
    var gateway = context.getBean(RemittanceExternalService.class);
    when(gateway.createRemittance(eq("RIA"), any()))
        .thenAnswer(
            invocation -> {
              // The real gateway reads its configuration from the tenant database before sending.
              jdbc.queryForObject("SELECT 1", Integer.class);
              return "{\"pin\":\"SEND-COLLISION\",\"referenceNumber\":\"SEND-REF\"}";
            });
    var request = new RemittanceConfirmRequest();
    request.setVendor("RIA");
    var response = context.getBean(RemittanceService.class).confirmRemittance(request);

    assertEquals("SEND-REF", response.getReferenceNumber());
    assertEquals(2, countRows("RIA", pin));
    var sendAudit = repository.findById(response.getId()).orElseThrow();
    assertEquals("SEND", sendAudit.getOperationType());
    assertNull(sendAudit.getCanonical());
    assertEquals(
        "READY_FOR_PAYOUT", repository.findByPinAndVendor(pin, "RIA").orElseThrow().getStatus());
  }

  private static int countRows(String vendor, String pin) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM m_selfservice_remittance WHERE vendor = ? AND pin = ?",
        Integer.class,
        vendor,
        pin);
  }

  private static RemittanceService service(
      RemittanceExternalService gateway, SelfServiceRemittanceRepository auditRepository) {
    var client = mock(Client.class);
    when(client.getId()).thenReturn(7L);
    var mapping = mock(AppSelfServiceUserClientMapping.class);
    when(mapping.getClient()).thenReturn(client);
    var user = mock(AppSelfServiceUser.class);
    when(user.getId()).thenReturn(11L);
    when(user.getAppUserClientMappings()).thenReturn(Set.of(mapping));
    var securityContext = mock(PlatformSelfServiceSecurityContext.class);
    when(securityContext.authenticatedSelfServiceUser()).thenReturn(user);
    return new RemittanceService(
        gateway, auditRepository, securityContext, mock(SelfServiceOwnershipGuard.class));
  }

  private static void migrate(DataSource dataSource, String file) throws Exception {
    var liquibase = new SpringLiquibase();
    liquibase.setDataSource(dataSource);
    liquibase.setChangeLog(CHANGELOG + file);
    liquibase.afterPropertiesSet();
  }

  @Configuration(proxyBeanMethods = false)
  @EnableTransactionManagement
  @EnableJpaRepositories(
      basePackageClasses = SelfServiceRemittanceRepository.class,
      includeFilters =
          @ComponentScan.Filter(
              type = FilterType.ASSIGNABLE_TYPE,
              classes = SelfServiceRemittanceRepository.class))
  static class PersistenceConfig {

    @Bean
    LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource dataSource) {
      var factory = new LocalContainerEntityManagerFactoryBean();
      factory.setDataSource(dataSource);
      factory.setJpaVendorAdapter(new EclipseLinkJpaVendorAdapter());
      factory.setManagedTypes(PersistenceManagedTypes.of(SelfServiceRemittance.class.getName()));
      factory.setJpaPropertyMap(Map.of("eclipselink.weaving", "false"));
      return factory;
    }

    @Bean
    JpaTransactionManager transactionManager(EntityManagerFactory factory) {
      return new JpaTransactionManager(factory);
    }
  }
}
