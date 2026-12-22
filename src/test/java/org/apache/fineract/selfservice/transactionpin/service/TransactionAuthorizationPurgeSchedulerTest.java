/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.fineract.infrastructure.core.config.FineractProperties;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.infrastructure.core.service.tenant.TenantDetailsService;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionAuthorizationChallengeRepository;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionAuthorizationGrantRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** MX-808: old challenges and grants are removed per tenant, grants first. */
class TransactionAuthorizationPurgeSchedulerTest {

  private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 22, 4, 0);

  private final TransactionAuthorizationChallengeRepository challenges =
      mock(TransactionAuthorizationChallengeRepository.class);
  private final TransactionAuthorizationGrantRepository grants =
      mock(TransactionAuthorizationGrantRepository.class);
  private final TransactionPinSettingsProvider settings =
      mock(TransactionPinSettingsProvider.class);
  private final TenantDetailsService tenants = mock(TenantDetailsService.class);
  private final FineractProperties properties = mock(FineractProperties.class);
  private final FineractProperties.FineractModeProperties mode =
      mock(FineractProperties.FineractModeProperties.class);
  private final TransactionDateUtil dates = mock(TransactionDateUtil.class);
  private TransactionAuthorizationPurgeScheduler scheduler;

  @BeforeEach
  void setUp() {
    when(properties.getMode()).thenReturn(mode);
    when(mode.isBatchWorkerEnabled()).thenReturn(true);
    when(dates.getCurrentTenantLocalDateTime()).thenReturn(NOW);
    when(tenants.findAllTenants())
        .thenReturn(
            List.of(mock(FineractPlatformTenant.class), mock(FineractPlatformTenant.class)));
    scheduler =
        new TransactionAuthorizationPurgeScheduler(
            challenges,
            grants,
            settings,
            tenants,
            properties,
            new TransactionTemplate(mock(PlatformTransactionManager.class)),
            dates);
  }

  @Test
  void eachTenantKeepsItsOwnRetention_andGrantsGoFirst() {
    when(settings.current())
        .thenReturn(TransactionPinSettings.defaults())
        .thenReturn(TransactionPinSettings.fromProperties(Map.of("retentionDays", "7")));

    scheduler.purgeOldAuthorizations();

    final InOrder order = inOrder(grants, challenges);
    order.verify(grants).deleteOfChallengesCreatedBefore(NOW.minusDays(30));
    order.verify(challenges).deleteCreatedBefore(NOW.minusDays(30));
    order.verify(grants).deleteOfChallengesCreatedBefore(NOW.minusDays(7));
    order.verify(challenges).deleteCreatedBefore(NOW.minusDays(7));
  }

  @Test
  void aFailureInOneTenant_doesNotStopTheOthers() {
    when(settings.current())
        .thenThrow(new IllegalStateException("tenant database down"))
        .thenReturn(TransactionPinSettings.defaults());

    scheduler.purgeOldAuthorizations();

    verify(challenges).deleteCreatedBefore(NOW.minusDays(30));
  }

  @Test
  void anInstanceThatIsNotABatchInstance_doesNothing() {
    when(mode.isBatchWorkerEnabled()).thenReturn(false);

    scheduler.purgeOldAuthorizations();

    verify(tenants, never()).findAllTenants();
    verify(challenges, never()).deleteCreatedBefore(any());
  }
}
