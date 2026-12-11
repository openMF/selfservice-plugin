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

import java.util.Collection;
import java.util.List;

/** Immutable data transfer object representing an office's 7-day weekly working hours schedule. */
public final class SelfOfficeWorkingHoursData {

  private final Long officeId;
  private final Collection<SelfOfficeWorkingHoursDayData> days;

  private SelfOfficeWorkingHoursData(
      final Long officeId, final Collection<SelfOfficeWorkingHoursDayData> days) {
    this.officeId = officeId;
    this.days = days != null ? List.copyOf(days) : List.of();
  }

  /**
   * Creates a new instance.
   *
   * @param officeId the office identifier
   * @param days the ordered days of the weekly schedule (Monday to Sunday); empty if unconfigured
   * @return a new {@code SelfOfficeWorkingHoursData}
   */
  public static SelfOfficeWorkingHoursData instance(
      final Long officeId, final Collection<SelfOfficeWorkingHoursDayData> days) {
    return new SelfOfficeWorkingHoursData(officeId, days);
  }

  public Long getOfficeId() {
    return officeId;
  }

  public Collection<SelfOfficeWorkingHoursDayData> getDays() {
    return days;
  }
}
