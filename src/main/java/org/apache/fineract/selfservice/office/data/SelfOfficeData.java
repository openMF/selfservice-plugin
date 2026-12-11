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

import java.time.LocalDate;
import java.util.Collection;
import org.apache.fineract.infrastructure.core.domain.ExternalId;
import org.apache.fineract.organisation.office.data.OfficeData;

/**
 * Enriched office representation returned by {@code GET /v1/self/offices} combining core {@link
 * OfficeData} fields with optional self-service profile sections.
 */
public final class SelfOfficeData {

  private final Long id;
  private final String name;
  private final String nameDecorated;
  private final ExternalId externalId;
  private final LocalDate openingDate;
  private final String hierarchy;
  private final Long parentId;
  private final String parentName;
  private final Collection<OfficeData> allowedParents;
  private final SelfOfficeAddressData address;
  private final OfficeGeolocationData geolocation;
  private final SelfOfficeWorkingHoursData schedule;
  private final Collection<OfficeServiceData> services;

  private SelfOfficeData(
      final OfficeData office,
      final SelfOfficeAddressData address,
      final OfficeGeolocationData geolocation,
      final SelfOfficeWorkingHoursData schedule,
      final Collection<OfficeServiceData> services) {
    this.id = office.getId();
    this.name = office.getName();
    this.nameDecorated = office.getNameDecorated();
    this.externalId = office.getExternalId();
    this.openingDate = office.getOpeningDate();
    this.hierarchy = office.getHierarchy();
    this.parentId = office.getParentId();
    this.parentName = office.getParentName();
    this.allowedParents = office.getAllowedParents();
    this.address = address;
    this.geolocation = geolocation;
    this.schedule = schedule;
    this.services = services;
  }

  /** Creates an enriched office DTO from a core {@link OfficeData} and optional sections. */
  public static SelfOfficeData fromOfficeData(
      final OfficeData office,
      final SelfOfficeAddressData address,
      final OfficeGeolocationData geolocation,
      final SelfOfficeWorkingHoursData schedule,
      final Collection<OfficeServiceData> services) {
    return new SelfOfficeData(office, address, geolocation, schedule, services);
  }

  public Long getId() {
    return id;
  }

  public String getName() {
    return name;
  }

  public String getNameDecorated() {
    return nameDecorated;
  }

  public ExternalId getExternalId() {
    return externalId;
  }

  public LocalDate getOpeningDate() {
    return openingDate;
  }

  public String getHierarchy() {
    return hierarchy;
  }

  public Long getParentId() {
    return parentId;
  }

  public String getParentName() {
    return parentName;
  }

  public Collection<OfficeData> getAllowedParents() {
    return allowedParents;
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
