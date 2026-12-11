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
package org.apache.fineract.selfservice.office.service;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import org.apache.fineract.organisation.office.exception.OfficeNotFoundException;
import org.apache.fineract.selfservice.office.data.OfficeDetailsData;
import org.apache.fineract.selfservice.office.data.OfficeGeolocationData;
import org.apache.fineract.selfservice.office.data.OfficeServiceData;
import org.apache.fineract.selfservice.office.data.SelfOfficeAddressData;
import org.apache.fineract.selfservice.office.data.SelfOfficeWorkingHoursData;

/**
 * Read-only service for retrieving office information scoped to the authenticated self-service
 * user's organizational hierarchy.
 */
public interface SelfServiceOfficeReadPlatformService {

  /**
   * Retrieves the full consolidated profile of the given office (core details, address,
   * geolocation, schedule, and services).
   *
   * @param officeId the office identifier
   * @return the consolidated office profile
   * @throws OfficeNotFoundException if the office does not exist within the user's hierarchy
   */
  OfficeDetailsData retrieveOfficeDetails(Long officeId);

  /**
   * Retrieves the consolidated profile of the given office, optionally restricted to the requested
   * optional sections ({@code address}, {@code geolocation}, {@code schedule}, {@code services}).
   *
   * @param officeId the office identifier
   * @param requestedSections optional set of section names to include; when {@code null} or empty,
   *     all sections are included
   * @return the office profile
   * @throws OfficeNotFoundException if the office does not exist within the user's hierarchy
   */
  OfficeDetailsData retrieveOfficeDetails(Long officeId, Set<String> requestedSections);

  /**
   * Retrieves the list of services offered by the given office.
   *
   * @param officeId the office identifier
   * @return a collection of services; empty if none are configured
   * @throws OfficeNotFoundException if the office does not exist within the user's hierarchy
   */
  Collection<OfficeServiceData> retrieveOfficeServices(Long officeId);

  /**
   * Retrieves services for a collection of offices in bulk, scoped to the user's hierarchy.
   *
   * @param officeIds the office identifiers
   * @return map of office id to its configured services
   */
  Map<Long, Collection<OfficeServiceData>> retrieveOfficeServices(Collection<Long> officeIds);

  /**
   * Retrieves the geographic coordinates of the given office, preferring {@code
   * m_selfservice_office_geolocation} and falling back to active address coordinates.
   *
   * @param officeId the office identifier
   * @return the geolocation data with its source, or {@code null} if no coordinates are recorded
   * @throws OfficeNotFoundException if the office does not exist within the user's hierarchy
   */
  OfficeGeolocationData retrieveOfficeGeolocation(Long officeId);

  /**
   * Retrieves geolocations for a collection of offices in bulk, scoped to the user's hierarchy.
   *
   * @param officeIds the office identifiers
   * @return map of office id to geolocation data
   */
  Map<Long, OfficeGeolocationData> retrieveOfficeGeolocations(Collection<Long> officeIds);

  /**
   * Retrieves the physical address of the given office.
   *
   * @param officeId the office identifier
   * @return the address data, or {@code null} if the address table is unavailable or no address
   *     exists
   * @throws OfficeNotFoundException if the office does not exist within the user's hierarchy
   */
  SelfOfficeAddressData retrieveOfficeAddress(Long officeId);

  /**
   * Retrieves active physical addresses for a collection of offices in bulk, scoped to the user's
   * hierarchy.
   *
   * @param officeIds the office identifiers
   * @return map of office id to active address data
   */
  Map<Long, SelfOfficeAddressData> retrieveOfficeAddresses(Collection<Long> officeIds);

  /**
   * Retrieves the 7-day weekly working hours schedule of the given office, ordered Monday to
   * Sunday.
   *
   * @param officeId the office identifier
   * @return the weekly schedule (with an empty {@code days} list if unconfigured)
   * @throws OfficeNotFoundException if the office does not exist within the user's hierarchy
   */
  SelfOfficeWorkingHoursData retrieveOfficeSchedule(Long officeId);

  /**
   * Retrieves weekly working hours schedules for a collection of offices in bulk, scoped to the
   * user's hierarchy.
   *
   * @param officeIds the office identifiers
   * @return map of office id to weekly schedule
   */
  Map<Long, SelfOfficeWorkingHoursData> retrieveOfficeSchedules(Collection<Long> officeIds);

  /**
   * Indicates whether the {@code m_office_address} table exists in the current tenant database.
   *
   * @return {@code true} if the table is available; {@code false} otherwise
   */
  boolean isOfficeAddressTableAvailable();
}
