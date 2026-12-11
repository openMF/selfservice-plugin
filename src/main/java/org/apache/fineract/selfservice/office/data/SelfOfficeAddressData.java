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

/** Immutable data transfer object representing an office's physical address. */
public final class SelfOfficeAddressData {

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
