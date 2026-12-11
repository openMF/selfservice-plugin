/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import org.apache.fineract.selfservice.office.data.OfficeGeolocationData;
import org.apache.fineract.selfservice.office.data.SelfOfficeWorkingHoursData;

/** Created by sanyam on 14/8/17. */
final class SelfOfficesApiResourceSwagger {

  private SelfOfficesApiResourceSwagger() {}

  @Schema(description = "GetOfficesResponse")
  public static final class GetOfficesResponse {

    @Schema(example = "1")
    public Long id;

    @Schema(example = "Head Office")
    public String name;

    public String fullName;

    @Schema(example = "Head Office")
    public String nameDecorated;

    @Schema(example = "1")
    public String externalId;

    @Schema(example = "[2009, 1, 1]")
    public LocalDate openingDate;

    @Schema(example = ".")
    public String hierarchy;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(example = "Head Office")
    public String parentName;

    @Schema(example = "dd MMMM yyyy")
    public String dateFormat;

    @Schema(example = "en")
    public String locale;

    @Schema(description = "Office physical address")
    public GetOfficeAddressResponse address;

    @Schema(description = "Office geographical coordinates")
    public GetOfficeGeolocationResponse geolocation;

    public Collection<GetOfficesResponse> allowedParents;

    public GetOfficeAddressResponse address;

    public GetOfficeGeolocationResponse geolocation;

    public GetOfficeWorkingHoursResponse schedule;

    public Collection<GetOfficeServicesResponse> services;
  }

  @Schema(description = "GetOfficesTemplateResponse")
  public static final class GetOfficesTemplateResponse {

    private GetOfficesTemplateResponse() {}

    @Schema(example = "[2009, 1, 1]")
    public LocalDate openingDate;

    public Collection<GetOfficesResponse> allowedParents;
  }

  @Schema(description = "PostOfficesRequest")
  public static final class PostOfficesRequest {

    private PostOfficesRequest() {}

    @Schema(example = "Good Friday")
    public String name;

    @Schema(example = "dd MMMM yyyy")
    public String dateFormat;

    @Schema(example = "en")
    public String locale;

    @Schema(example = "01 July 2007")
    public LocalDate openingDate;

    @Schema(example = "2")
    public Long parentId;

    @Schema(example = "SYS54-88")
    public String externalId;
  }

  @Schema(description = "PostOfficesResponse")
  public static final class PostOfficesResponse {

    private PostOfficesResponse() {}

    @Schema(example = "3")
    public Long officeId;

    @Schema(example = "3")
    public Long resourceId;
  }

  @Schema(description = "PutOfficesOfficeIdRequest")
  public static final class PutOfficesOfficeIdRequest {

    private PutOfficesOfficeIdRequest() {}

    @Schema(example = "Name is updated")
    public String name;

    @Schema(example = "dd MMMM yyyy")
    public String dateFormat;

    @Schema(example = "en")
    public String locale;

    @Schema(example = "01 July 2007", type = "date")
    public String openingDate;

    @Schema(example = "SYS54-88")
    public String externalId;
  }

  @Schema(description = "PutOfficesOfficeIdResponse")
  public static final class PutOfficesOfficeIdResponse {

    public static final class PutOfficesOfficeIdResponseChanges {

      @Schema(example = "Name is updated")
      public String name;
    }

    @Schema(example = "3")
    public Long officeId;

    @Schema(example = "3")
    public Long resourceId;

    public PutOfficesOfficeIdResponseChanges changes;
  }

  @Schema(description = "GetOfficeDetailsResponse")
  public static final class GetOfficeDetailsResponse {

    @Schema(example = "1")
    public Long id;

    @Schema(example = "Reforma Branch")
    public String name;

    public String fullName;

    @Schema(example = "HO-001")
    public String externalId;

    @Schema(example = "2009-01-01")
    public String openingDate;

    @Schema(type = "string", format = "date", example = "2009-01-01")
    public String openingDate;

    public Long parentId;
    public String parentName;
    public GetOfficeAddressResponse address;
    public GetOfficeGeolocationResponse geolocation;
    public SelfOfficeWorkingHoursData schedule;
    public Collection<GetOfficeServicesResponse> services;
  }

  @Schema(description = "GetNearestOfficesResponse")
  public static final class GetNearestOfficesResponse {

    @Schema(example = "2")
    public Long id;

    @Schema(example = "Downtown Branch")
    public String name;

    @Schema(example = "BR-001")
    public String externalId;

    @Schema(example = "1")
    public Long parentId;

    @Schema(example = "Head Office")
    public String parentName;

    public GetOfficeAddressResponse address;

    public GetOfficeGeolocationResponse geolocation;

    public GetOfficeWorkingHoursResponse schedule;

    @Schema(example = "1240", description = "Straight-line distance from the given point")
    public Long distanceMeters;

    @Schema(
        example = "true",
        nullable = true,
        description = "Whether the office is open now; null when it has no weekly schedule")
    public Boolean openNow;

    @Schema(description = "Included unless fields leaves out address")
    public GetOfficeAddressResponse address;

    @Schema(description = "Included unless fields leaves out geolocation")
    public GetOfficeGeolocationResponse geolocation;

    @Schema(description = "Included unless fields leaves out schedule")
    public SelfOfficeWorkingHoursData schedule;

    @Schema(description = "Included unless fields leaves out services")
    public Collection<GetOfficeServicesResponse> services;
  }

  @Schema(description = "GetOfficeServicesResponse")
  public static final class GetOfficeServicesResponse {

    @Schema(example = "1")
    public Long serviceId;

    @Schema(example = "Account Opening")
    public String serviceName;

    @Schema(example = "SVC-001")
    public String serviceExternalId;

    @Schema(example = "Mon-Fri 09:00-17:00")
    public String serviceWorkingHours;
  }

  @Schema(description = "GetOfficeGeolocationResponse")
  public static final class GetOfficeGeolocationResponse {

    @Schema(example = "19.4326077")
    public BigDecimal latitude;

    @Schema(example = "-99.1332080")
    public BigDecimal longitude;

    @Schema(
        example = "OFFICE_GEOLOCATION",
        allowableValues = {"OFFICE_GEOLOCATION", "OFFICE_ADDRESS"})
    public String source;
    public java.math.BigDecimal longitude;

    @Schema(description = "The source of the coordinates")
    public OfficeGeolocationData.Source source;
  }

  @Schema(description = "GetOfficeAddressResponse")
  public static final class GetOfficeAddressResponse {

    @Schema(example = "Av. Paseo de la Reforma 505")
    public String streetAndNumber;

    @Schema(example = "Floor 12")
    public String addressLine1;

    @Schema(example = "Suite 1200")
    public String addressLine2;

    @Schema(example = "Torre Mayor")
    public String addressLine3;

    @Schema(example = "Cuauhtemoc")
    public String townVillage;

    @Schema(example = "Cuauhtemoc")
    public String countyDistrict;

    @Schema(example = "06500")
    public String postalCode;

    @Schema(example = "Mexico City")
    public String municipality;

    @Schema(example = "CDMX")
    public String state;

    @Schema(example = "Mexico")
    public String country;

    @Schema(example = "Branch")
    public String addressType;

    @Schema(example = "19.4326077")
    public BigDecimal latitude;

    @Schema(example = "-99.1332080")
    public BigDecimal longitude;
  }

  @Schema(description = "GetOfficeWorkingHoursDayResponse")
  public static final class GetOfficeWorkingHoursDayResponse {

    @Schema(example = "MONDAY")
    public String weekday;

    @Schema(example = "true")
    public Boolean enabled;

    @Schema(example = "09:00")
    public String openingTime;

    @Schema(example = "17:00")
    public String closingTime;
  }

  @Schema(description = "GetOfficeWorkingHoursResponse")
  public static final class GetOfficeWorkingHoursResponse {

    @Schema(example = "1")
    public Long officeId;

    public Collection<GetOfficeWorkingHoursDayResponse> days;
    public String addressLine1;
    public String addressLine2;
    public String addressLine3;
    public String townVillage;
    public String countyDistrict;
    public String addressType;
    public java.math.BigDecimal latitude;
    public java.math.BigDecimal longitude;
  }
}
