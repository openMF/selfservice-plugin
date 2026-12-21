/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.data;

import java.util.List;
import java.util.Map;

/**
 * What a client may learn about its own challenge. Never carries the authorization token or the
 * payload digest.
 */
public record TransactionAuthorizationStatusData(
    String challengeId,
    String operationType,
    String status,
    int expiresIn,
    int attemptsRemaining,
    String additionalFactorReason,
    List<String> authorizationMethods,
    Map<String, String> details) {}
