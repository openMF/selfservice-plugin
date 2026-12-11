/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.data;

import java.math.BigDecimal;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import lombok.AllArgsConstructor;

/** Immutable data transfer object representing an office's physical address. */
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public final class SelfOfficeAddressData {

  public static final SelfOfficeAddressData EMPTY = instance(null, null, null, null, null);

  private final String streetAndNumber;
  private final String addressLine1;
  private final String addressLine2;
  private final String addressLine3;
  private final String townVillage;
  private final String countyDistrict;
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

  private SelfOfficeAddressData(
      final String streetAndNumber,
      final String addressLine1,
      final String addressLine2,
      final String addressLine3,
      final String townVillage,
      final String countyDistrict,
      final String postalCode,
      final String municipality,
      final String state,
      final String country,
      final String addressType,
      final BigDecimal latitude,
      final BigDecimal longitude) {
    this.streetAndNumber = streetAndNumber;
    this.addressLine1 = addressLine1;
    this.addressLine2 = addressLine2;
    this.addressLine3 = addressLine3;
    this.townVillage = townVillage;
    this.countyDistrict = countyDistrict;
    this.postalCode = postalCode;
    this.municipality = municipality;
    this.state = state;
    this.country = country;
    this.addressType = addressType;
    this.latitude = latitude;
    this.longitude = longitude;
  }

  /**
   * Creates a new instance with the legacy core address fields.
   *
   * @param streetAndNumber the street name and building number
   * @param postalCode the postal or ZIP code
   * @param municipality the city or municipality
   * @param state the state or province
   * @param country the country name
   * @return a new {@code SelfOfficeAddressData}
   */
  public static SelfOfficeAddressData instance(
      final String streetAndNumber,
      final String postalCode,
      final String municipality,
      final String state,
      final String country) {
    return new SelfOfficeAddressData(
        streetAndNumber,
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
        postalCode,
        municipality,
        state,
        country,
        null,
        null,
        null);
  }

  /** Creates a new instance with all address fields. */
  public static SelfOfficeAddressData instance(
      final String streetAndNumber,
      final String addressLine1,
      final String addressLine2,
      final String addressLine3,
      final String townVillage,
      final String countyDistrict,
      final String postalCode,
      final String municipality,
      final String state,
      final String country,
      final String addressType,
      final BigDecimal latitude,
      final BigDecimal longitude) {
    return new SelfOfficeAddressData(
        streetAndNumber,
        addressLine1,
        addressLine2,
        addressLine3,
        townVillage,
        countyDistrict,
        postalCode,
        municipality,
        state,
        country,
        addressType,
        latitude,
        longitude);
  }

  /**
   * Returns an empty address object that serializes as {@code {}} when no address is configured.
   */
  public static SelfOfficeAddressData empty() {
    return new SelfOfficeAddressData(
        null, null, null, null, null, null, null, null, null, null, null, null, null);
        null,
        null,
        null);
  }

  public String getStreetAndNumber() {
    return streetAndNumber;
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
