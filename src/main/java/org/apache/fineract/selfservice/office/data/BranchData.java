/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/** Customer-visible fields only. Times are local to the tenant. */
public final class BranchData {
  private BranchData() {}

  public record Profile(
      String officeType, String status, String statusReason, String plannedReenableOn) {
    public static final Profile DEFAULT = new Profile("FIXED", "ACTIVE", null, null);
  }

  public record Stop(
      String name,
      String weekday,
      String arrivalTime,
      String departureTime,
      BigDecimal latitude,
      BigDecimal longitude,
      String address) {
    public boolean ongoing(LocalDateTime now) {
      var arrival = LocalTime.parse(arrivalTime);
      var departure = LocalTime.parse(departureTime);
      var time = now.toLocalTime();
      boolean today = now.getDayOfWeek().name().equals(weekday);
      if (departure.isBefore(arrival)) {
        return (today && !time.isBefore(arrival))
            || (now.minusDays(1).getDayOfWeek().name().equals(weekday) && time.isBefore(departure));
      }
      return today && !time.isBefore(arrival) && time.isBefore(departure);
    }
  }

  public record Requirement(
      String type,
      String name,
      String description,
      boolean mandatory,
      List<String> acceptedDocumentTypes) {}

  public record Service(
      String code,
      String name,
      String description,
      String customerInstructions,
      List<Requirement> requirements) {}
}
