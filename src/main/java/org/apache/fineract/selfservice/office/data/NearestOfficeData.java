/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.data;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Collection;

/**
 * One office in a nearest-branch search result.
 *
 * <p>Sections that were not requested are {@code null} and left out of the JSON. {@code openNow} is
 * always written: {@code null} means the office has no weekly schedule.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NearestOfficeData(
    Long id,
    String name,
    String externalId,
    Long parentId,
    String parentName,
    long distanceMeters,
    @JsonInclude(JsonInclude.Include.ALWAYS) Boolean openNow,
    SelfOfficeAddressData address,
    OfficeGeolocationData geolocation,
    SelfOfficeWorkingHoursData schedule,
    Collection<OfficeServiceData> services,
    BranchData.Stop nextStop) {
  public NearestOfficeData(
      Long id,
      String name,
      String externalId,
      Long parentId,
      String parentName,
      long distanceMeters,
      Boolean openNow,
      SelfOfficeAddressData address,
      OfficeGeolocationData geolocation,
      SelfOfficeWorkingHoursData schedule,
      Collection<OfficeServiceData> services) {
    this(
        id,
        name,
        externalId,
        parentId,
        parentName,
        distanceMeters,
        openNow,
        address,
        geolocation,
        schedule,
        services,
        null);
  }
}
