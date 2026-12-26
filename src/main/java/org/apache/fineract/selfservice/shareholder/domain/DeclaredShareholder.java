/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.domain;

import java.math.BigDecimal;

/**
 * A person with 25 % or more of a company, as its representative declared them.
 *
 * @param phone 10 digits
 */
public record DeclaredShareholder(
    String fullName, BigDecimal percentage, String phone, String email) {

  /** Never prints personal data. */
  @Override
  public String toString() {
    return "DeclaredShareholder";
  }
}
