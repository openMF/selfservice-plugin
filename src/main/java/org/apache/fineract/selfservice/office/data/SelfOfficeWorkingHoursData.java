/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.data;

import java.util.List;

/** Weekly branch schedule with days in Monday-to-Sunday order. */
public record SelfOfficeWorkingHoursData(Long officeId, List<Day> days) {

  /** The opening and closing times for one day, in local HH:mm format. */
  public record Day(String weekday, boolean enabled, String openingTime, String closingTime) {}
}
