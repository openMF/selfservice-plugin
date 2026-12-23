/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import liquibase.integration.spring.SpringLiquibase;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;
import org.apache.fineract.selfservice.stepup.service.StepUpSettingsProvider;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionAuthorizationChallengeRepository;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionAuthorizationGrantRepository;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionPinCredential;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionPinCredentialRepository;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionPinHistoryRepository;
import org.apache.fineract.selfservice.transactionpin.service.TransactionPinBindingResolver;
import org.apache.fineract.selfservice.transactionpin.service.TransactionPinService;
import org.apache.fineract.selfservice.transactionpin.service.TransactionPinSettings;
import org.apache.fineract.selfservice.transactionpin.service.TransactionPinSettingsProvider;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;
import org.springframework.orm.jpa.vendor.EclipseLinkJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;

/** MX-806: the daily total under real row locks, on PostgreSQL and MariaDB. */
class TransactionPinDailyTotalIntegrationTest {

  private static final Long USER = 7L;
  private static final StepUpAction OP = StepUpAction.TPT_TRANSFER;
  private static final BigDecimal AMOUNT = new BigDecimal("600");

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void parallelOperations_cannotBothStayUnderTheThreshold_andARollbackGivesTheAmountBack(
      boolean mariaDb) throws Exception {
    try (GenericContainer<?> database = newDatabase(mariaDb)) {
      database.start();
      final DataSource dataSource = dataSource(database);
      migrate(dataSource, mariaDb);
      try (var context = new AnnotationConfigApplicationContext()) {
        context.registerBean(DataSource.class, () -> dataSource);
        context.register(PersistenceConfig.class);
        context.refresh();
        final var service = context.getBean(TransactionPinService.class);
        final var credentials = context.getBean(TransactionPinCredentialRepository.class);
        final var transaction =
            new TransactionTemplate(context.getBean(PlatformTransactionManager.class));

        // An operation that fails after it was counted leaves nothing behind.
        transaction.executeWithoutResult(
            status -> {
              service.recordAuthorizedAmount(USER, OP, AMOUNT);
              status.setRollbackOnly();
            });
        assertThat(service.status(USER).dailyAmountAuthorized()).isEqualByComparingTo("0");

        // Both transactions have already read the row (as the real flow does) before either locks it.
        final var barrier = new CyclicBarrier(2);
        final java.util.concurrent.Callable<Optional<String>> operation =
            () ->
                transaction.execute(
                    status -> {
                      credentials.findByAppUserId(USER);
                      await(barrier);
                      final Optional<String> reason =
                          service.additionalFactorReason(USER, OP, AMOUNT);
                      if (reason.isEmpty()) {
                        service.recordAuthorizedAmount(USER, OP, AMOUNT);
                      }
                      return reason;
                    });
        try (var executor = Executors.newFixedThreadPool(2)) {
          final var first = executor.submit(operation);
          final var second = executor.submit(operation);
          assertThat(List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS)))
              .containsExactlyInAnyOrder(
                  Optional.empty(), Optional.of("amount.daily.threshold"));
        }
        assertThat(service.status(USER).dailyAmountAuthorized()).isEqualByComparingTo(AMOUNT);
      }
    }
  }

  private static void await(final CyclicBarrier barrier) {
    try {
      barrier.await(20, TimeUnit.SECONDS);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static GenericContainer<?> newDatabase(final boolean mariaDb) {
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

  private static DataSource dataSource(final GenericContainer<?> database) {
    if (database instanceof PostgreSQLContainer<?> postgres) {
      return new DriverManagerDataSource(
          postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }
    return new DriverManagerDataSource(
        "jdbc:mariadb://%s:%d/pins".formatted(database.getHost(), database.getMappedPort(3306)),
        "pins",
        "pin-test");
  }

  private static void migrate(final DataSource dataSource, final boolean mariaDb) throws Exception {
    final var jdbc = new JdbcTemplate(dataSource);
    final String id = mariaDb ? "BIGINT AUTO_INCREMENT PRIMARY KEY" : "BIGSERIAL PRIMARY KEY";
    jdbc.execute("CREATE TABLE c_external_service (id " + id + ", name VARCHAR(50) NOT NULL)");
    jdbc.execute(
        "CREATE TABLE c_external_service_properties (id "
            + id
            + ", name VARCHAR(150) NOT NULL, value VARCHAR(250), external_service_id BIGINT NOT"
            + " NULL)");
    for (final String part :
        List.of("096-transaction-pin.xml", "102-transaction-pin-daily-amount.xml")) {
      final var liquibase = new SpringLiquibase();
      liquibase.setDataSource(dataSource);
      liquibase.setChangeLog(
          "classpath:/db/changelog/tenant/module/selfservice/parts/" + part);
      liquibase.afterPropertiesSet();
    }
    jdbc.update(
        "INSERT INTO m_selfservice_transaction_pin (appuser_id, pin_hash, status, enrolled_at)"
            + " VALUES (7, 'hash', 'ACTIVE', '2026-12-21 10:00:00')");
  }

  @Configuration(proxyBeanMethods = false)
  @EnableTransactionManagement
  @EnableJpaRepositories(
      basePackageClasses = TransactionPinCredentialRepository.class,
      includeFilters =
          @ComponentScan.Filter(
              type = FilterType.ASSIGNABLE_TYPE,
              classes = TransactionPinCredentialRepository.class))
  static class PersistenceConfig {

    @Bean
    LocalContainerEntityManagerFactoryBean entityManagerFactory(final DataSource dataSource) {
      final var factory = new LocalContainerEntityManagerFactoryBean();
      factory.setDataSource(dataSource);
      factory.setJpaVendorAdapter(new EclipseLinkJpaVendorAdapter());
      factory.setManagedTypes(PersistenceManagedTypes.of(TransactionPinCredential.class.getName()));
      factory.setJpaPropertyMap(Map.of("eclipselink.weaving", "false"));
      return factory;
    }

    @Bean
    JpaTransactionManager transactionManager(final EntityManagerFactory factory) {
      return new JpaTransactionManager(factory);
    }

    @Bean
    TransactionPinService pinService(final TransactionPinCredentialRepository credentials) {
      final var settings = mock(TransactionPinSettingsProvider.class);
      when(settings.current())
          .thenReturn(
              TransactionPinSettings.fromProperties(
                  Map.of("enabled", "true", "additionalFactorDailyThreshold", "1000")));
      final var stepUp = mock(StepUpSettingsProvider.class);
      when(stepUp.current())
          .thenReturn(
              org.apache.fineract.selfservice.stepup.service.StepUpSettings.fromProperties(
                  Map.of("enabled", "true")));
      final var dates = mock(TransactionDateUtil.class);
      when(dates.getCurrentTenantLocalDateTime())
          .thenReturn(LocalDateTime.of(2026, 12, 22, 12, 0));
      return new TransactionPinService(
          credentials,
          mock(TransactionPinHistoryRepository.class),
          settings,
          stepUp,
          null, // the PIN itself is not used here
          mock(TransactionPinBindingResolver.class),
          mock(TransactionAuthorizationChallengeRepository.class),
          mock(TransactionAuthorizationGrantRepository.class),
          dates,
          event -> {});
    }
  }
}
