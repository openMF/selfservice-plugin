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

import java.util.Collection;

/** Immutable data transfer object representing a consolidated office profile. */
public final class OfficeDetailsData {

  private final Long id;
  private final String name;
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
  }

  public Long getId() {
    return id;
  }

  public String getName() {
    return name;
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
