/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.service;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import org.apache.fineract.selfservice.office.data.SelfOfficeWorkingHoursData;

/** Decides whether an office is open at a local date and time from its weekly schedule. */
final class OfficeOpeningHours {

  private OfficeOpeningHours() {}

  /**
   * Returns whether the office is open at {@code now}.
   *
   * <p>A day is open from its opening time (inclusive) to its closing time (exclusive). When the
   * closing time is earlier than the opening time, the hours run past midnight into the next day.
   * Equal times, disabled days, missing times and missing days count as closed.
   *
   * @return {@code null} when the office has no schedule at all
   */
  static Boolean isOpen(List<SelfOfficeWorkingHoursData.Day> days, LocalDateTime now) {
    if (days == null || days.isEmpty()) {
      return null;
    }
    final DayOfWeek today = now.getDayOfWeek();
    final DayOfWeek yesterday = today.minus(1);
    final LocalTime time = now.toLocalTime();

    for (SelfOfficeWorkingHoursData.Day day : days) {
      final DayOfWeek weekday = weekday(day.weekday());
      if (!day.enabled() || weekday == null || (weekday != today && weekday != yesterday)) {
        continue;
      }
      final LocalTime opening = time(day.openingTime());
      final LocalTime closing = time(day.closingTime());
      if (opening == null || closing == null) {
        continue;
      }

      if (opening.isBefore(closing)) {
        if (weekday == today && !time.isBefore(opening) && time.isBefore(closing)) {
          return true;
        }
      } else if (opening.isAfter(closing)) {
        if (weekday == today && !time.isBefore(opening)) {
          return true;
        }
        if (weekday == yesterday && time.isBefore(closing)) {
          return true;
        }
      }
    }
    return false;
  }

  private static DayOfWeek weekday(String value) {
    if (value == null) {
      return null;
    }
    try {
      return DayOfWeek.valueOf(value.strip().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  private static LocalTime time(String value) {
    if (value == null) {
      return null;
    }
    try {
      return LocalTime.parse(value);
    } catch (DateTimeParseException e) {
      return null;
    }
  }
}
