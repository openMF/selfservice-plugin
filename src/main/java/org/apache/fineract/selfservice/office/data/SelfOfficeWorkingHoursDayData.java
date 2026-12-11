/**
 * Licensed to the Apache Software Foundation (ASF) under one or more contributor license
 * agreements. See the NOTICE file distributed with this work for additional information regarding
 * copyright ownership. The ASF licenses this file to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance with the License. You may obtain a
 * copy of the License at
 *
 * <p>http://www.apache.org/licenses/LICENSE-2.0
 *
 * <p>Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either
 * express or implied. See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.fineract.selfservice.office.data;

/** Immutable data transfer object representing a single day in an office's weekly schedule. */
public final class SelfOfficeWorkingHoursDayData {

  private final String weekday;
  private final Boolean enabled;
  private final String openingTime;
  private final String closingTime;

  private SelfOfficeWorkingHoursDayData(
      final String weekday,
      final Boolean enabled,
      final String openingTime,
      final String closingTime) {
    this.weekday = weekday;
    this.enabled = enabled;
    this.openingTime = openingTime;
    this.closingTime = closingTime;
  }

  /**
   * Creates a new instance.
   *
   * @param weekday the day of week (MONDAY through SUNDAY)
   * @param enabled whether the office is open on this day
   * @param openingTime opening time formatted as ISO {@code HH:mm}, or {@code null} when closed
   * @param closingTime closing time formatted as ISO {@code HH:mm}, or {@code null} when closed
   * @return a new {@code SelfOfficeWorkingHoursDayData}
   */
  public static SelfOfficeWorkingHoursDayData instance(
      final String weekday,
      final Boolean enabled,
      final String openingTime,
      final String closingTime) {
    return new SelfOfficeWorkingHoursDayData(weekday, enabled, openingTime, closingTime);
  }

  public String getWeekday() {
    return weekday;
  }

  public Boolean getEnabled() {
    return enabled;
  }

  public String getOpeningTime() {
    return openingTime;
  }

  public String getClosingTime() {
    return closingTime;
  }
}
