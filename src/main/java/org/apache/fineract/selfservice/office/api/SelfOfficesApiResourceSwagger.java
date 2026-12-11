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
package org.apache.fineract.selfservice.office.api;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;

/** Created by sanyam on 14/8/17. */
final class SelfOfficesApiResourceSwagger {

  private SelfOfficesApiResourceSwagger() {}

  @Schema(description = "GetOfficesResponse")
  public static final class GetOfficesResponse {

    @Schema(example = "1")
    public Long id;

    @Schema(example = "Head Office")
    public String name;

    @Schema(example = "Head Office")
    public String nameDecorated;

    @Schema(example = "1")
    public String externalId;

    @Schema(example = "[2009, 1, 1]")
    public LocalDate openingDate;

    @Schema(example = ".")
    public String hierarchy;

    @Schema(example = "dd MMMM yyyy")
    public String dateFormat;

    @Schema(example = "en")
    public String locale;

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

    @Schema(example = "HO-001")
    public String externalId;

    @Schema(example = "2009-01-01")
    public String openingDate;

    @Schema(example = "1")
    public Long parentId;

    @Schema(example = "Head Office")
    public String parentName;

    public GetOfficeAddressResponse address;

    public GetOfficeGeolocationResponse geolocation;

    public GetOfficeWorkingHoursResponse schedule;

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
  }
}
