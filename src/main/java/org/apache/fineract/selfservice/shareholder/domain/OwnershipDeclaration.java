/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.domain;

import java.util.List;

/**
 * Who owns a company, as declared when it enrolled: the shareholders with 25 % or more, or the
 * statement that nobody reaches that share.
 *
 * @param shareholders empty only when {@code none} is true
 */
public record OwnershipDeclaration(boolean none, List<DeclaredShareholder> shareholders) {}
