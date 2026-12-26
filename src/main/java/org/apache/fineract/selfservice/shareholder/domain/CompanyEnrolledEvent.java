/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.domain;

/**
 * A company has just been created by its own enrolment, in the same transaction. The listener
 * stores its owners, and the whole enrolment fails when it cannot.
 */
public record CompanyEnrolledEvent(Long clientId, OwnershipDeclaration ownership) {}
