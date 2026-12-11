/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.data;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import lombok.AllArgsConstructor;

/** Immutable data transfer object representing an office's geographic coordinates. */
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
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
  public enum Source {
    OFFICE_GEOLOCATION,
    OFFICE_ADDRESS
  }

  public static final OfficeGeolocationData EMPTY = new OfficeGeolocationData(null, null, null);

  private final BigDecimal latitude;
  private final BigDecimal longitude;
  private final Source source;

  public static OfficeGeolocationData instance(
      final BigDecimal latitude, final BigDecimal longitude) {
    return new OfficeGeolocationData(latitude, longitude, Source.OFFICE_GEOLOCATION);
  }

  public BigDecimal getLatitude() {
    return latitude;
  }

  public BigDecimal getLongitude() {
    return longitude;
  }

  public String getSource() {
  public Source getSource() {
    return source;
  }
}
