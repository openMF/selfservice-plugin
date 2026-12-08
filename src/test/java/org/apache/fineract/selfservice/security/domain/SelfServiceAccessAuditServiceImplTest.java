/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.security.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.infrastructure.core.service.tenant.TenantDetailsService;
import org.apache.fineract.selfservice.config.SelfServiceRateLimitProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SelfServiceAccessAuditServiceImplTest {

  @Mock private SelfServiceAccessAuditRepository auditRepository;
  @Mock private SelfServiceRateLimitProperties rateLimitProperties;
  @Mock private TenantDetailsService tenantDetailsService;
  @Mock private PlatformTransactionManager transactionManager;

  private SelfServiceAccessAuditServiceImpl service;

  @BeforeEach
  void setUp() {
    service =
        new SelfServiceAccessAuditServiceImpl(
            auditRepository,
            rateLimitProperties,
            tenantDetailsService,
            new TransactionTemplate(transactionManager));
  }

  @AfterEach
  void tearDown() {
    ThreadLocalContextUtil.clearTenant();
  }

  private static FineractPlatformTenant tenant(String identifier) {
    FineractPlatformTenant tenant = mock(FineractPlatformTenant.class);
    when(tenant.getTenantIdentifier()).thenReturn(identifier);
    when(tenant.getTimezoneId()).thenReturn("UTC");
    return tenant;
  }

  @Test
  void purgeCurrentTenant_deletesTheOldRecordsInsideATransaction() {
    ThreadLocalContextUtil.setTenant(tenant("default"));
    when(rateLimitProperties.retentionDays()).thenReturn(1825);
    when(auditRepository.deleteCreatedBefore(any())).thenReturn(39);

    assertEquals(39, service.purgeCurrentTenant());

    // The delete must run between the start and the commit of a transaction
    InOrder order = inOrder(transactionManager, auditRepository);
    order.verify(transactionManager).getTransaction(any());
    order.verify(auditRepository).deleteCreatedBefore(any());
    order.verify(transactionManager).commit(any());
  }

  @Test
  void purgeExpiredAuditRecords_usesTheRetentionDaysOfEachTenant() {
    List<FineractPlatformTenant> tenants = List.of(tenant("default"), tenant("tenant2"));
    when(tenantDetailsService.findAllTenants()).thenReturn(tenants);
    // Each tenant has its own setting, so it can only be read after the tenant is set
    List<String> readFor = new ArrayList<>();
    when(rateLimitProperties.retentionDays())
        .thenAnswer(
            invocation -> {
              String tenantId = ThreadLocalContextUtil.getTenant().getTenantIdentifier();
              readFor.add(tenantId);
              return "default".equals(tenantId) ? 1825 : 2000;
            });

    service.purgeExpiredAuditRecords();

    assertEquals(List.of("default", "tenant2"), readFor);
    ArgumentCaptor<OffsetDateTime> cutoffs = ArgumentCaptor.forClass(OffsetDateTime.class);
    verify(auditRepository, times(2)).deleteCreatedBefore(cutoffs.capture());
    OffsetDateTime now = OffsetDateTime.now();
    assertEquals(1825, ChronoUnit.DAYS.between(cutoffs.getAllValues().get(0), now.plusMinutes(1)));
    assertEquals(2000, ChronoUnit.DAYS.between(cutoffs.getAllValues().get(1), now.plusMinutes(1)));
  }

  @Test
  void purgeCurrentTenant_usesTheTenantsOwnRetentionEvenIfItIsShort() {
    ThreadLocalContextUtil.setTenant(tenant("default"));
    // Each tenant decides how long to keep its records
    when(rateLimitProperties.retentionDays()).thenReturn(365);

    service.purgeCurrentTenant();

    ArgumentCaptor<OffsetDateTime> cutoff = ArgumentCaptor.forClass(OffsetDateTime.class);
    verify(auditRepository).deleteCreatedBefore(cutoff.capture());
    assertEquals(
        365, ChronoUnit.DAYS.between(cutoff.getValue(), OffsetDateTime.now().plusMinutes(1)));
  }

  @Test
  void purgeExpiredAuditRecords_skipsATenantWhoseRetentionCannotBeRead() {
    List<FineractPlatformTenant> tenants = List.of(tenant("default"), tenant("tenant2"));
    when(tenantDetailsService.findAllTenants()).thenReturn(tenants);
    when(rateLimitProperties.retentionDays())
        .thenThrow(new IllegalStateException("tenant database down"))
        .thenReturn(1825);

    service.purgeExpiredAuditRecords();

    // Nothing is deleted for the first tenant, the second one is still cleaned
    verify(auditRepository, times(1)).deleteCreatedBefore(any());
  }

  @Test
  void purgeExpiredAuditRecords_aFailureInOneTenantDoesNotStopTheOthers() {
    List<FineractPlatformTenant> tenants = List.of(tenant("default"), tenant("tenant2"));
    when(tenantDetailsService.findAllTenants()).thenReturn(tenants);
    when(rateLimitProperties.retentionDays()).thenReturn(1825);
    when(auditRepository.deleteCreatedBefore(any()))
        .thenThrow(new IllegalStateException("tenant database down"))
        .thenReturn(5);

    service.purgeExpiredAuditRecords();

    verify(auditRepository, times(2)).deleteCreatedBefore(any());
  }
}
