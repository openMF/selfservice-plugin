/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.zaxxer.hikari.HikariDataSource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import liquibase.integration.spring.SpringLiquibase;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.selfservice.account.data.AccountTransferPrepareRequest;
import org.apache.fineract.selfservice.account.domain.SelfServiceAccountForFeesRepository;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferAudit;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferAuditRepository;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferFee;
import org.apache.fineract.selfservice.account.domain.SelfServiceTransferFeeRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;
import org.springframework.orm.jpa.vendor.EclipseLinkJpaVendorAdapter;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class SinpeDailyTotalIntegrationTest {
  @Container
  private static final PostgreSQLContainer<?> POSTGRES =
      new PostgreSQLContainer<>("postgres:15-alpine");

  @Test
  void dailyQuoteIncludesAcceptedPrincipalEvenWhenCommissionFailed() throws Exception {
    try (var source = new HikariDataSource()) {
      source.setJdbcUrl(POSTGRES.getJdbcUrl());
      source.setUsername(POSTGRES.getUsername());
      source.setPassword(POSTGRES.getPassword());
      var migration = new SpringLiquibase();
      migration.setDataSource(source);
      migration.setChangeLog(
          "classpath:db/changelog/tenant/module/selfservice/parts/056-create-transfer-audit-table.xml");
      migration.afterPropertiesSet();

      var factory = new LocalContainerEntityManagerFactoryBean();
      factory.setDataSource(source);
      factory.setJpaVendorAdapter(new EclipseLinkJpaVendorAdapter());
      factory.setManagedTypes(PersistenceManagedTypes.of(SelfServiceTransferAudit.class.getName()));
      factory.setJpaPropertyMap(Map.of("eclipselink.weaving", "false"));
      factory.afterPropertiesSet();
      try (var em = factory.getObject().createEntityManager()) {
        ThreadLocalContextUtil.setTenant(
            new FineractPlatformTenant(1L, "default", "Default", "UTC", null));
        var audits =
            new JpaRepositoryFactory(em).getRepository(SelfServiceTransferAuditRepository.class);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        var noon = today.atTime(12, 0).atOffset(ZoneOffset.UTC);
        em.getTransaction().begin();
        em.persist(
            SelfServiceTransferAudit.forProcessedTransfer(
                5L, "SINPE_MOVIL", "CRC", new BigDecimal("90000"), BigDecimal.ZERO, noon, false));
        em.persist(
            SelfServiceTransferAudit.forProcessedTransfer(
                5L,
                "SINPE_MOVIL",
                "CRC",
                new BigDecimal("20000"),
                new BigDecimal("150"),
                noon,
                true));
        em.persist(
            SelfServiceTransferAudit.builder()
                .clientId(5L)
                .transferType("SINPE_MOVIL")
                .currencyCode("CRC")
                .transferAmount(new BigDecimal("30000"))
                .processingDate(noon)
                .status("FAILED")
                .build());
        em.getTransaction().commit();

        assertEquals(
            0, new BigDecimal("110000").compareTo(audits.getDailySinpeMovilTotal(5L, today)));
        assertEquals(0, audits.getDailySinpeMovilTotal(5L, today.minusDays(1)).signum());
        assertEquals(0, audits.getDailySinpeMovilTotal(6L, today).signum());
        assertNextTransferHasFee(audits);
      } finally {
        ThreadLocalContextUtil.reset();
        factory.destroy();
      }
    }
  }

  private static void assertNextTransferHasFee(SelfServiceTransferAuditRepository audits) {
    var settings = mock(SelfServiceAccountForFeesRepository.class);
    when(settings.getProperties("SELF_SERVICE_FEE_CONFIG"))
        .thenReturn(Map.of("transfer_fee_enabled", "true"));
    var fees = mock(SelfServiceTransferFeeRepository.class);
    var fee = new SelfServiceTransferFee();
    fee.setFeeType("FIXED");
    fee.setFeeValue(new BigDecimal("150"));
    fee.setThresholdPeriod("DAILY");
    fee.setThresholdAmount(new BigDecimal("100000"));
    when(fees.findByTransferTypeAndCurrencyCodeAndTransferModeAndIsActiveTrue(
            "SINPE_MOVIL", "CRC", "INSTANT"))
        .thenReturn(Optional.of(fee));
    var client = mock(Client.class);
    when(client.getId()).thenReturn(5L);
    var request = new AccountTransferPrepareRequest();
    request.setTransferType("SINPE_MOVIL");
    request.setCurrencyCode("CRC");
    request.setTransferAmount(new BigDecimal("5000"));
    var quote =
        new AccountTransferQuoteService(fees, null, audits, settings).calculateFee(request, client);
    assertEquals(new BigDecimal("150"), quote.getFeeAmount());
  }
}
