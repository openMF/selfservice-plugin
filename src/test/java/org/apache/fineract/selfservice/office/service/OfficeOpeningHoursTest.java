/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import org.apache.fineract.selfservice.office.data.SelfOfficeWorkingHoursData.Day;
import org.junit.jupiter.api.Test;

class OfficeOpeningHoursTest {

  // 2026-12-07 is a Monday.
  private static LocalDateTime monday(String time) {
    return LocalDateTime.parse("2026-12-07T" + time);
  }

  private static LocalDateTime tuesday(String time) {
    return LocalDateTime.parse("2026-12-08T" + time);
  }

  private static final List<Day> WEEKDAYS_9_TO_5 =
      List.of(
          new Day("MONDAY", true, "09:00", "17:00"),
          new Day("TUESDAY", true, "09:00", "17:00"),
          new Day("SUNDAY", false, null, null));

  @Test
  void noSchedule_isUnknown() {
    assertNull(OfficeOpeningHours.isOpen(List.of(), monday("10:00")));
    assertNull(OfficeOpeningHours.isOpen(null, monday("10:00")));
  }

  @Test
  void duringHours_isOpen() {
    assertEquals(true, OfficeOpeningHours.isOpen(WEEKDAYS_9_TO_5, monday("12:30")));
  }

  @Test
  void openingTime_isOpen_andClosingTime_isClosed() {
    assertEquals(true, OfficeOpeningHours.isOpen(WEEKDAYS_9_TO_5, monday("09:00")));
    assertEquals(false, OfficeOpeningHours.isOpen(WEEKDAYS_9_TO_5, monday("17:00")));
    assertEquals(true, OfficeOpeningHours.isOpen(WEEKDAYS_9_TO_5, monday("16:59:59")));
  }

  @Test
  void storedSecondsArePreservedWhenEvaluatingOfficeHours() {
    final String opening =
        SelfServiceOfficeReadPlatformServiceImpl.formatTime(LocalTime.of(9, 0, 30));
    final String closing =
        SelfServiceOfficeReadPlatformServiceImpl.formatTime(LocalTime.of(17, 0, 45));
    final List<Day> schedule = List.of(new Day("MONDAY", true, opening, closing));

    assertEquals(false, OfficeOpeningHours.isOpen(schedule, monday("09:00:29")));
    assertEquals(true, OfficeOpeningHours.isOpen(schedule, monday("09:00:30")));
    assertEquals(true, OfficeOpeningHours.isOpen(schedule, monday("17:00:44")));
    assertEquals(false, OfficeOpeningHours.isOpen(schedule, monday("17:00:45")));
    assertEquals("09:00", SelfServiceOfficeReadPlatformServiceImpl.formatTime(LocalTime.of(9, 0)));
    assertNull(SelfServiceOfficeReadPlatformServiceImpl.formatTime(null));
  }

  @Test
  void beforeOpening_isClosed() {
    assertEquals(false, OfficeOpeningHours.isOpen(WEEKDAYS_9_TO_5, monday("08:59")));
  }

  @Test
  void disabledOrMissingDay_isClosed() {
    assertEquals(
        false, OfficeOpeningHours.isOpen(WEEKDAYS_9_TO_5, LocalDateTime.parse("2026-12-13T12:00")));
    assertEquals(
        false, OfficeOpeningHours.isOpen(WEEKDAYS_9_TO_5, LocalDateTime.parse("2026-12-09T12:00")));
  }

  @Test
  void enabledDayWithoutTimes_isClosed() {
    assertEquals(
        false,
        OfficeOpeningHours.isOpen(List.of(new Day("MONDAY", true, null, null)), monday("12:00")));
  }

  @Test
  void equalOpeningAndClosing_isClosed() {
    assertEquals(
        false,
        OfficeOpeningHours.isOpen(
            List.of(new Day("MONDAY", true, "09:00", "09:00")), monday("09:00")));
  }

  @Test
  void hoursPastMidnight_areOpenLateAndEarlyNextDay() {
    final List<Day> overnight = List.of(new Day("MONDAY", true, "22:00", "02:00"));

    assertEquals(true, OfficeOpeningHours.isOpen(overnight, monday("23:00")));
    assertEquals(true, OfficeOpeningHours.isOpen(overnight, tuesday("01:00")));
    assertEquals(false, OfficeOpeningHours.isOpen(overnight, tuesday("02:00")));
    assertEquals(false, OfficeOpeningHours.isOpen(overnight, monday("01:00")));
    assertEquals(false, OfficeOpeningHours.isOpen(overnight, monday("21:59")));
  }

  @Test
  void sundayNightHours_carryIntoMonday() {
    final List<Day> sundayNight = List.of(new Day("SUNDAY", true, "20:00", "03:00"));
    assertEquals(true, OfficeOpeningHours.isOpen(sundayNight, monday("02:00")));
  }

  @Test
  void weekdayCaseAndUnknownWeekday_areHandled() {
    assertEquals(
        true,
        OfficeOpeningHours.isOpen(
            List.of(new Day("monday", true, "09:00", "17:00")), monday("10:00")));
    assertEquals(
        false,
        OfficeOpeningHours.isOpen(
            List.of(new Day("LUNES", true, "09:00", "17:00")), monday("10:00")));
  }
}
