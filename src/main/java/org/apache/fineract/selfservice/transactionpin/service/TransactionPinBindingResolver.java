/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.service;

import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.springframework.stereotype.Component;

/**
 * The Argon2 associated data of a user's PIN hash: tenant and user. A hash copied to another row or
 * another tenant schema never verifies (SR-03).
 */
@Component
public class TransactionPinBindingResolver {

  /**
   * @throws IllegalStateException when no tenant is bound to the thread (never hash without one)
   */
  public String forUser(final Long appUserId) {
    final FineractPlatformTenant tenant = ThreadLocalContextUtil.getTenant();
    if (tenant == null || tenant.getTenantIdentifier() == null) {
      throw new IllegalStateException("No tenant bound to the current thread");
    }
    return "fineract-selfservice-transaction-pin;tenant="
        + tenant.getTenantIdentifier()
        + ";user="
        + appUserId;
  }
}
