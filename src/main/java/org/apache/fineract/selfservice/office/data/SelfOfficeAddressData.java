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

/** Immutable data transfer object representing an office's physical address. */
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public final class SelfOfficeAddressData {

  public static final SelfOfficeAddressData EMPTY = instance(null, null, null, null, null);

  private final String streetAndNumber;
  private final String postalCode;
  private final String municipality;
  private final String state;
  private final String country;
  private final String addressLine1;
  private final String addressLine2;
  private final String addressLine3;
  private final String townVillage;
  private final String countyDistrict;
  private final String addressType;
  private final BigDecimal latitude;
  private final BigDecimal longitude;

  public static SelfOfficeAddressData instance(
      String streetAndNumber,
      String postalCode,
      String municipality,
      String state,
      String country) {
    return new SelfOfficeAddressData(
        streetAndNumber,
        postalCode,
        municipality,
        state,
        country,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  public String getStreetAndNumber() {
    return streetAndNumber;
  }

  public String getPostalCode() {
    return postalCode;
  }

  public String getMunicipality() {
    return municipality;
  }

  public String getState() {
    return state;
  }

  public String getCountry() {
    return country;
  }

  public String getAddressLine1() {
    return addressLine1;
  }

  public String getAddressLine2() {
    return addressLine2;
  }

  public String getAddressLine3() {
    return addressLine3;
  }

  public String getTownVillage() {
    return townVillage;
  }

  public String getCountyDistrict() {
    return countyDistrict;
  }

  public String getAddressType() {
    return addressType;
  }

  public BigDecimal getLatitude() {
    return latitude;
  }

  public BigDecimal getLongitude() {
    return longitude;
  }
}
