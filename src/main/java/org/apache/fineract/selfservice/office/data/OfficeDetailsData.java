/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.data;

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
