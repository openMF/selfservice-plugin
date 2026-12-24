/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.data;

/**
 * Answer of verifying a challenge (or completing its additional factor). Either {@code AUTHORIZED}
 * with a single-use token, or {@code PENDING_ADDITIONAL_FACTOR} without any grant.
 *
 * @param status {@code AUTHORIZED} or {@code PENDING_ADDITIONAL_FACTOR}
 * @param authorizationToken opaque single-use token for {@code X-Transaction-Authorization}; only
 *     when authorized
 * @param expiresIn seconds the token (or the pending challenge) stays valid
 * @param additionalFactorReason {@code amount.threshold}, {@code amount.daily.threshold} or {@code
 *     recent.recovery}; only when pending
 */
public record TransactionAuthorizationResultData(
    String status, String authorizationToken, int expiresIn, String additionalFactorReason) {

  /** Never prints the token. */
  @Override
  public String toString() {
    return "TransactionAuthorizationResultData[status=" + status + "]";
  }
}
