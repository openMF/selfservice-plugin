/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.fineract.infrastructure.core.config.FineractProperties;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.infrastructure.core.service.tenant.TenantDetailsService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Retries the changes the monitoring did not receive. Batch instances only, each tenant in its own
 * {@code try/finally}, and a failure in one tenant never stops the others.
 */
@Component
@Slf4j
@RequiredArgsConstructor
@ConditionalOnProperty(
    name = "mifos.self.service.transaction-profile.sync.enabled",
    havingValue = "true",
    matchIfMissing = true)
public class ProfileSyncScheduler {

  private final ProfileSyncService syncService;
  private final TenantDetailsService tenantDetailsService;
  private final FineractProperties fineractProperties;

  @Scheduled(
      initialDelayString = "${mifos.self.service.transaction-profile.sync.delay:60000}",
      fixedDelayString = "${mifos.self.service.transaction-profile.sync.delay:60000}")
  public void syncPending() {
    if (!isBatchInstance()) {
      return;
    }
    for (final FineractPlatformTenant tenant : tenantDetailsService.findAllTenants()) {
      try {
        ThreadLocalContextUtil.setTenant(tenant);
        syncService.syncDue();
      } catch (Exception e) {
        log.error("Profile sync failed for tenant: {}", tenant.getTenantIdentifier(), e);
      } finally {
        ThreadLocalContextUtil.clearTenant();
      }
    }
  }

  private boolean isBatchInstance() {
    final FineractProperties.FineractModeProperties mode = fineractProperties.getMode();
    return mode != null && (mode.isBatchWorkerEnabled() || mode.isBatchManagerEnabled());
  }
}
