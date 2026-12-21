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
 * Answer of {@code POST /v1/self/transaction-authorizations/challenges}.
 *
 * @param challengeId opaque identifier of the challenge
 * @param operationType the operation being authorized
 * @param authorizationMethods how the client can authorize it ({@code TRANSACTION_PIN})
 * @param expiresIn seconds left to verify the challenge
 * @param status {@code PENDING}
 */
public record TransactionAuthorizationChallengeData(
    String challengeId,
    String operationType,
    List<String> authorizationMethods,
    int expiresIn,
    String status,
    Map<String, String> details) {}
