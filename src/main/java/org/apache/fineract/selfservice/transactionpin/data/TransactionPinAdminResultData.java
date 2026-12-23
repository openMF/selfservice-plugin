/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.data;

/**
 * Answer of {@code PUT /v1/selfservice/users/{userId}/transaction-pin}.
 *
 * @param status state of the PIN after the command
 * @param changed {@code false} when the PIN already was in that state
 */
public record TransactionPinAdminResultData(String status, boolean changed) {}
