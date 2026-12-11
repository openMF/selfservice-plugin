/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.data;

import java.util.Collection;

/** Immutable data transfer object representing a consolidated office profile. */
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Collection;
import java.util.List;
import lombok.AllArgsConstructor;

/** Immutable data transfer object representing a customer-facing office profile. */
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public final class OfficeDetailsData {

  private final Long id;
  private final String name;
  private final String fullName;
  private final String externalId;
  private final String openingDate;
  private final Long parentId;
  private final String parentName;
  private final SelfOfficeAddressData address;
  private final OfficeGeolocationData geolocation;
  private final SelfOfficeWorkingHoursData schedule;
  private final Collection<OfficeServiceData> services;

  private OfficeDetailsData(
      final Long id,
      final String name,
      final String externalId,
      final String openingDate,
      final Long parentId,
      final String parentName,
      final SelfOfficeAddressData address,
      final OfficeGeolocationData geolocation,
      final SelfOfficeWorkingHoursData schedule,
      final Collection<OfficeServiceData> services) {
    this.id = id;
    this.name = name;
    this.externalId = externalId;
    this.openingDate = openingDate;
    this.parentId = parentId;
    this.parentName = parentName;
    this.address = address;
    this.geolocation = geolocation;
    this.schedule = schedule;
    this.services = services;
  }

  /**
   * Creates a new instance with core office identification fields only.
   *
   * @param id the office identifier
   * @param name the office name
   * @param externalId the external identifier assigned to the office
   * @return a new {@code OfficeDetailsData}
   */
  public static OfficeDetailsData instance(
      final Long id, final String name, final String externalId) {
    return new OfficeDetailsData(id, name, externalId, null, null, null, null, null, null, null);
  }

  /** Creates a new consolidated office profile instance. */
  public static OfficeDetailsData instance(
      final Long id,
      final String name,
      final String externalId,
      final String openingDate,
      final Long parentId,
      final String parentName,
      final SelfOfficeAddressData address,
      final OfficeGeolocationData geolocation,
      final SelfOfficeWorkingHoursData schedule,
      final Collection<OfficeServiceData> services) {
    return new OfficeDetailsData(
        id,
        name,
        externalId,
        openingDate,
        parentId,
        parentName,
        address,
        geolocation,
        schedule,
        services);
  public static OfficeDetailsData instance(
      final Long id, final String name, final String externalId) {
    return new OfficeDetailsData(
        id,
        name,
        null,
        externalId,
        null,
        null,
        null,
        SelfOfficeAddressData.EMPTY,
        OfficeGeolocationData.EMPTY,
        new SelfOfficeWorkingHoursData(id, List.of()),
        List.of());
  }

  public Long getId() {
    return id;
  }

  public String getName() {
    return name;
  }

  @JsonInclude(JsonInclude.Include.ALWAYS)
  public String getFullName() {
    return fullName;
  }

  public String getExternalId() {
    return externalId;
  }

  public String getOpeningDate() {
    return openingDate;
  }

  public Long getParentId() {
    return parentId;
  }

  public String getParentName() {
    return parentName;
  }

  public SelfOfficeAddressData getAddress() {
    return address;
  }

  public OfficeGeolocationData getGeolocation() {
    return geolocation;
  }

  public SelfOfficeWorkingHoursData getSchedule() {
    return schedule;
  }

  public Collection<OfficeServiceData> getServices() {
    return services;
  }
}
