/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.service;

import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.fineract.infrastructure.core.config.FineractProperties;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.infrastructure.core.service.tenant.TenantDetailsService;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionAuthorizationChallengeRepository;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionAuthorizationGrantRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Deletes transaction authorization challenges older than the tenant's {@code retentionDays},
 * together with their grants. The rows are the audit trail of the authorizations, so they are kept
 * for a while and not removed as soon as they expire; by then no grant can still be usable (it
 * lives minutes, the shortest retention is a day).
 *
 * <p>Follows the pattern of {@code StepUpPurgeScheduler}: batch instances only, every tenant in its
 * own {@code try/finally} that sets and clears the tenant context.
 */
@Component
@Slf4j
@RequiredArgsConstructor
@ConditionalOnProperty(
    name = "mifos.self.service.transaction-pin.purge.enabled",
    havingValue = "true",
    matchIfMissing = true)
public class TransactionAuthorizationPurgeScheduler {

  private final TransactionAuthorizationChallengeRepository challengeRepository;
  private final TransactionAuthorizationGrantRepository grantRepository;
  private final TransactionPinSettingsProvider settingsProvider;
  private final TenantDetailsService tenantDetailsService;
  private final FineractProperties fineractProperties;
  private final TransactionTemplate transactionTemplate;
  private final TransactionDateUtil transactionDateUtil;

  @Scheduled(cron = "${mifos.self.service.transaction-pin.purge.cron:0 0 4 * * *}")
  public void purgeOldAuthorizations() {
    if (!isBatchInstance()) {
      log.debug("Skipping transaction authorization purge: this instance is not batch-enabled");
      return;
    }
    final List<FineractPlatformTenant> tenants = tenantDetailsService.findAllTenants();
    for (final FineractPlatformTenant tenant : tenants) {
      try {
        ThreadLocalContextUtil.setTenant(tenant);
        final int days = settingsProvider.current().retentionDays();
        final LocalDateTime cutoff =
            transactionDateUtil.getCurrentTenantLocalDateTime().minusDays(days);
        final Integer deleted =
            transactionTemplate.execute(
                status -> {
                  // Grants first: they reference their challenge.
                  grantRepository.deleteOfChallengesCreatedBefore(cutoff);
                  return challengeRepository.deleteCreatedBefore(cutoff);
                });
        log.info(
            "Transaction authorization purge for tenant {}: {} challenge(s) older than {} day(s)"
                + " removed",
            tenant.getTenantIdentifier(),
            deleted,
            days);
      } catch (Exception e) {
        log.error(
            "Transaction authorization purge failed for tenant: {}",
            tenant.getTenantIdentifier(),
            e);
      } finally {
        ThreadLocalContextUtil.clearTenant();
      }
    }
  }

  boolean isBatchInstance() {
    final FineractProperties.FineractModeProperties mode = fineractProperties.getMode();
    return mode != null && (mode.isBatchWorkerEnabled() || mode.isBatchManagerEnabled());
  }
}
