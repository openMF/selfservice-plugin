/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.domain;

import java.math.BigDecimal;

/**
 * One option of a catalogue.
 *
 * @param nameEn {@code null} to show the Spanish name
 * @param parentKey only for the economic activities: their sector
 * @param min smallest number of a range; for the income periods, how many there are in a year
 * @param max largest number of a range, {@code null} when it has no end
 * @param active an option that is off cannot be chosen, but still has a name in the history
 */
public record ProfileOption(
    ProfileField field,
    String key,
    String name,
    String nameEn,
    String parentKey,
    BigDecimal min,
    BigDecimal max,
    boolean active) {

  public String label(final String language) {
    return "en".equals(language) && nameEn != null ? nameEn : name;
  }
}
