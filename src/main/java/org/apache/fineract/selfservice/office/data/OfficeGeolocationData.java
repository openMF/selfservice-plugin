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

  public enum Source {
    OFFICE_GEOLOCATION,
    OFFICE_ADDRESS,
    MOBILE_STOP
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

  public Source getSource() {
    return source;
  }
}
