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

import java.math.BigDecimal;

/** Immutable data transfer object representing an office's geographic coordinates. */
public final class OfficeGeolocationData {

  public static final String SOURCE_OFFICE_GEOLOCATION = "OFFICE_GEOLOCATION";
  public static final String SOURCE_OFFICE_ADDRESS = "OFFICE_ADDRESS";

  private final BigDecimal latitude;
  private final BigDecimal longitude;
  private final String source;

  private OfficeGeolocationData(
      final BigDecimal latitude, final BigDecimal longitude, final String source) {
    this.latitude = latitude;
    this.longitude = longitude;
    this.source = source;
  }

  /**
   * Creates a new instance defaulting to {@link #SOURCE_OFFICE_GEOLOCATION}.
   *
   * @param latitude the latitude in decimal degrees
   * @param longitude the longitude in decimal degrees
   * @return a new {@code OfficeGeolocationData}
   */
  public static OfficeGeolocationData instance(
      final BigDecimal latitude, final BigDecimal longitude) {
    return new OfficeGeolocationData(latitude, longitude, SOURCE_OFFICE_GEOLOCATION);
  }

  /**
   * Creates a new instance with an explicit coordinate source.
   *
   * @param latitude the latitude in decimal degrees
   * @param longitude the longitude in decimal degrees
   * @param source the coordinate source ({@code OFFICE_GEOLOCATION} or {@code OFFICE_ADDRESS})
   * @return a new {@code OfficeGeolocationData}
   */
  public static OfficeGeolocationData instance(
      final BigDecimal latitude, final BigDecimal longitude, final String source) {
    return new OfficeGeolocationData(latitude, longitude, source);
  }

  /**
   * Returns an empty geolocation object that serializes as {@code {}} when no coordinates are
   * configured.
   */
  public static OfficeGeolocationData empty() {
    return new OfficeGeolocationData(null, null, null);
  }

  public BigDecimal getLatitude() {
    return latitude;
  }

  public BigDecimal getLongitude() {
    return longitude;
  }

  public String getSource() {
    return source;
  }
}
