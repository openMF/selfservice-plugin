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

import java.math.BigDecimal;
import java.sql.DatabaseMetaData;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.organisation.office.exception.OfficeNotFoundException;
import org.apache.fineract.selfservice.office.data.OfficeDetailsData;
import org.apache.fineract.selfservice.office.data.OfficeGeolocationData;
import org.apache.fineract.selfservice.office.data.OfficeServiceData;
import org.apache.fineract.selfservice.office.data.SelfOfficeAddressData;
import org.apache.fineract.selfservice.office.data.SelfOfficeWorkingHoursData;
import org.apache.fineract.selfservice.office.data.SelfOfficeWorkingHoursDayData;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.annotation.Transactional;

/**
 * JDBC-backed implementation of {@link SelfServiceOfficeReadPlatformService} that enforces
 * hierarchy-based security scoping on every query.
 */
@Slf4j
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SelfServiceOfficeReadPlatformServiceImpl
    implements SelfServiceOfficeReadPlatformService {

  static final String TABLE_OFFICE_ADDRESS = "m_office_address";
  static final String TABLE_OFFICE_WORKING_HOURS = "m_selfservice_office_working_hours";

  static final String SECTION_ADDRESS = "address";
  static final String SECTION_GEOLOCATION = "geolocation";
  static final String SECTION_SCHEDULE = "schedule";
  static final String SECTION_SERVICES = "services";

  private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm");

  private static final String ADDRESS_SELECT_COLUMNS =
      "a.street, a.address_line_1, a.address_line_2, a.address_line_3,"
          + " a.town_village, a.city, a.county_district, a.postal_code,"
          + " sp.code_value AS state_province, ct.code_value AS country_name,"
          + " at.code_value AS address_type, a.latitude, a.longitude";

  private static final String ADDRESS_FROM_JOINS =
      " FROM m_office_address oa"
          + " JOIN m_address a ON oa.address_id = a.id"
          + " JOIN m_office o ON oa.office_id = o.id"
          + " LEFT JOIN m_code_value sp ON a.state_province_id = sp.id"
          + " LEFT JOIN m_code_value ct ON a.country_id = ct.id"
          + " LEFT JOIN m_code_value at ON oa.address_type_id = at.id";

  private static final String WEEKDAY_ORDER_CLAUSE =
      " ORDER BY CASE wh.weekday"
          + " WHEN 'MONDAY' THEN 1"
          + " WHEN 'TUESDAY' THEN 2"
          + " WHEN 'WEDNESDAY' THEN 3"
          + " WHEN 'THURSDAY' THEN 4"
          + " WHEN 'FRIDAY' THEN 5"
          + " WHEN 'SATURDAY' THEN 6"
          + " WHEN 'SUNDAY' THEN 7"
          + " ELSE 8 END";

  private final JdbcTemplate jdbcTemplate;
  private final PlatformSelfServiceSecurityContext context;

  private final ConcurrentMap<String, Boolean> tableAvailabilityCache = new ConcurrentHashMap<>();

  /** {@inheritDoc} */
  @Override
  public boolean isOfficeAddressTableAvailable() {
    return isTableAvailable(TABLE_OFFICE_ADDRESS);
  }

  boolean isTableAvailable(final String tableName) {
    final String cacheKey = getCurrentTenantIdentifier() + ":" + tableName;
    final Boolean cached = tableAvailabilityCache.get(cacheKey);
    if (cached != null) {
      return cached;
    }
    try {
      final boolean available =
          Boolean.TRUE.equals(
              jdbcTemplate.execute(
                  (ConnectionCallback<Boolean>)
                      conn -> {
                        final DatabaseMetaData metaData = conn.getMetaData();
                        final String catalog = conn.getCatalog();
                        try (ResultSet rs =
                            metaData.getTables(
                                catalog, null, tableName.toLowerCase(Locale.ROOT), null)) {
                          if (rs.next()) {
                            return true;
                          }
                        }
                        try (ResultSet rs =
                            metaData.getTables(
                                catalog, null, tableName.toUpperCase(Locale.ROOT), null)) {
                          return rs.next();
                        }
                      }));
      tableAvailabilityCache.put(cacheKey, available);
      return available;
    } catch (final Exception e) {
      log.warn("Failed to detect {} table availability for current tenant", tableName, e);
      return false;
    }
  }

  private String getCurrentTenantIdentifier() {
    final FineractPlatformTenant tenant = ThreadLocalContextUtil.getTenant();
    return tenant != null ? tenant.getTenantIdentifier() : "default";
  }

  private String getHierarchySearchString() {
    final AppSelfServiceUser currentUser = this.context.authenticatedSelfServiceUser();
    return currentUser.getOffice().getHierarchy() + "%";
  }

  private void validateOfficeExistsInHierarchy(final Long officeId) {
    final String hierarchySearchString = getHierarchySearchString();
    try {
      this.jdbcTemplate.queryForObject(
          "SELECT 1 FROM m_office o WHERE o.id = ? AND o.hierarchy LIKE ?",
          Integer.class,
          officeId,
          hierarchySearchString);
    } catch (final EmptyResultDataAccessException e) {
      throw new OfficeNotFoundException(officeId, e);
    }
  }

  /** {@inheritDoc} */
  @Override
  public OfficeDetailsData retrieveOfficeDetails(final Long officeId) {
    return retrieveOfficeDetails(officeId, null);
  }

  /** {@inheritDoc} */
  @Override
  public OfficeDetailsData retrieveOfficeDetails(
      final Long officeId, final Set<String> requestedSections) {
    this.context.authenticatedSelfServiceUser();
    final String hierarchySearchString = getHierarchySearchString();
    final OfficeCoreRow core;
    try {
      core =
          this.jdbcTemplate.queryForObject(
              "SELECT o.id, o.name, o.external_id, o.opening_date, o.parent_id,"
                  + " p.name AS parent_name"
                  + " FROM m_office o"
                  + " LEFT JOIN m_office p ON o.parent_id = p.id"
                  + " WHERE o.id = ? AND o.hierarchy LIKE ?",
              new OfficeCoreRowMapper(),
              officeId,
              hierarchySearchString);
    } catch (final EmptyResultDataAccessException e) {
      throw new OfficeNotFoundException(officeId, e);
    }

    final boolean includeAll = requestedSections == null || requestedSections.isEmpty();
    final boolean includeAddress = includeAll || requestedSections.contains(SECTION_ADDRESS);
    final boolean includeGeolocation =
        includeAll || requestedSections.contains(SECTION_GEOLOCATION);
    final boolean includeSchedule = includeAll || requestedSections.contains(SECTION_SCHEDULE);
    final boolean includeServices = includeAll || requestedSections.contains(SECTION_SERVICES);

    SelfOfficeAddressData addressResult = null;
    SelfOfficeAddressData rawAddress = null;
    if (includeAddress) {
      rawAddress = fetchOfficeAddress(officeId, hierarchySearchString);
      addressResult = rawAddress != null ? rawAddress : SelfOfficeAddressData.empty();
    }

    OfficeGeolocationData geolocationResult = null;
    if (includeGeolocation) {
      OfficeGeolocationData rawGeo = fetchPrimaryOfficeGeolocation(officeId, hierarchySearchString);
      if (rawGeo == null) {
        if (includeAddress) {
          if (rawAddress != null
              && rawAddress.getLatitude() != null
              && rawAddress.getLongitude() != null) {
            rawGeo =
                OfficeGeolocationData.instance(
                    rawAddress.getLatitude(),
                    rawAddress.getLongitude(),
                    OfficeGeolocationData.SOURCE_OFFICE_ADDRESS);
          }
        } else {
          rawGeo = fetchAddressFallbackGeolocation(officeId, hierarchySearchString);
        }
      }
      geolocationResult = rawGeo != null ? rawGeo : OfficeGeolocationData.empty();
    }

    SelfOfficeWorkingHoursData scheduleResult = null;
    if (includeSchedule) {
      scheduleResult = fetchOfficeSchedule(officeId, hierarchySearchString);
    }

    Collection<OfficeServiceData> servicesResult = null;
    if (includeServices) {
      servicesResult = fetchOfficeServices(officeId, hierarchySearchString);
    }

    return OfficeDetailsData.instance(
        core.id,
        core.name,
        core.externalId,
        core.openingDate,
        core.parentId,
        core.parentName,
        addressResult,
        geolocationResult,
        scheduleResult,
        servicesResult);
  }

  /** {@inheritDoc} */
  @Override
  public Collection<OfficeServiceData> retrieveOfficeServices(final Long officeId) {
    this.context.authenticatedSelfServiceUser();
    validateOfficeExistsInHierarchy(officeId);
    return fetchOfficeServices(officeId, getHierarchySearchString());
  }

  private Collection<OfficeServiceData> fetchOfficeServices(
      final Long officeId, final String hierarchySearchString) {
    return this.jdbcTemplate.query(
        "SELECT s.id, s.service_name, s.service_external_id, s.working_hours"
            + " FROM m_selfservice_office_service s"
            + " JOIN m_office o ON s.office_id = o.id"
            + " WHERE s.office_id = ? AND o.hierarchy LIKE ?",
        new OfficeServiceRowMapper(),
        officeId,
        hierarchySearchString);
  }

  /** {@inheritDoc} */
  @Override
  public Map<Long, Collection<OfficeServiceData>> retrieveOfficeServices(
      final Collection<Long> officeIds) {
    this.context.authenticatedSelfServiceUser();
    if (officeIds == null || officeIds.isEmpty()) {
      return Map.of();
    }
    final List<Long> distinctIds = officeIds.stream().distinct().toList();
    final String placeholders = buildPlaceholders(distinctIds.size());
    final Object[] params = buildInParams(distinctIds, getHierarchySearchString());

    final Map<Long, Collection<OfficeServiceData>> result = new LinkedHashMap<>();
    for (final Long id : distinctIds) {
      result.put(id, new ArrayList<>());
    }
    final OfficeServiceRowMapper rowMapper = new OfficeServiceRowMapper();
    this.jdbcTemplate.query(
        "SELECT s.office_id, s.id, s.service_name, s.service_external_id, s.working_hours"
            + " FROM m_selfservice_office_service s"
            + " JOIN m_office o ON s.office_id = o.id"
            + " WHERE s.office_id IN ("
            + placeholders
            + ") AND o.hierarchy LIKE ?",
        rs -> {
          final Long officeId = rs.getLong("office_id");
          final OfficeServiceData service = rowMapper.mapRow(rs, 0);
          result.computeIfAbsent(officeId, k -> new ArrayList<>()).add(service);
        },
        params);
    return result;
  }

  /** {@inheritDoc} */
  @Override
  public OfficeGeolocationData retrieveOfficeGeolocation(final Long officeId) {
    this.context.authenticatedSelfServiceUser();
    validateOfficeExistsInHierarchy(officeId);
    final String hierarchySearchString = getHierarchySearchString();
    final OfficeGeolocationData primary =
        fetchPrimaryOfficeGeolocation(officeId, hierarchySearchString);
    if (primary != null) {
      return primary;
    }
    return fetchAddressFallbackGeolocation(officeId, hierarchySearchString);
  }

  private OfficeGeolocationData fetchPrimaryOfficeGeolocation(
      final Long officeId, final String hierarchySearchString) {
    try {
      return this.jdbcTemplate.queryForObject(
          "SELECT g.latitude, g.longitude"
              + " FROM m_selfservice_office_geolocation g"
              + " JOIN m_office o ON g.office_id = o.id"
              + " WHERE g.office_id = ? AND o.hierarchy LIKE ?",
          new OfficeGeolocationRowMapper(OfficeGeolocationData.SOURCE_OFFICE_GEOLOCATION),
          officeId,
          hierarchySearchString);
    } catch (final EmptyResultDataAccessException e) {
      return null;
    }
  }

  private OfficeGeolocationData fetchAddressFallbackGeolocation(
      final Long officeId, final String hierarchySearchString) {
    if (!isOfficeAddressTableAvailable()) {
      return null;
    }
    final List<OfficeGeolocationData> results =
        this.jdbcTemplate.query(
            "SELECT a.latitude, a.longitude"
                + " FROM m_office_address oa"
                + " JOIN m_address a ON oa.address_id = a.id"
                + " JOIN m_office o ON oa.office_id = o.id"
                + " WHERE oa.office_id = ? AND o.hierarchy LIKE ? AND oa.is_active = true"
                + " AND a.latitude IS NOT NULL AND a.longitude IS NOT NULL"
                + " ORDER BY oa.id ASC",
            new OfficeGeolocationRowMapper(OfficeGeolocationData.SOURCE_OFFICE_ADDRESS),
            officeId,
            hierarchySearchString);
    return results.isEmpty() ? null : results.get(0);
  }

  /** {@inheritDoc} */
  @Override
  public Map<Long, OfficeGeolocationData> retrieveOfficeGeolocations(
      final Collection<Long> officeIds) {
    this.context.authenticatedSelfServiceUser();
    if (officeIds == null || officeIds.isEmpty()) {
      return Map.of();
    }
    final List<Long> distinctIds = officeIds.stream().distinct().toList();
    final String hierarchySearchString = getHierarchySearchString();
    final String placeholders = buildPlaceholders(distinctIds.size());
    final Object[] params = buildInParams(distinctIds, hierarchySearchString);

    final Map<Long, OfficeGeolocationData> result = new LinkedHashMap<>();
    final OfficeGeolocationRowMapper primaryMapper =
        new OfficeGeolocationRowMapper(OfficeGeolocationData.SOURCE_OFFICE_GEOLOCATION);
    this.jdbcTemplate.query(
        "SELECT g.office_id, g.latitude, g.longitude"
            + " FROM m_selfservice_office_geolocation g"
            + " JOIN m_office o ON g.office_id = o.id"
            + " WHERE g.office_id IN ("
            + placeholders
            + ") AND o.hierarchy LIKE ?",
        rs -> {
          final Long officeId = rs.getLong("office_id");
          result.putIfAbsent(officeId, primaryMapper.mapRow(rs, 0));
        },
        params);

    final List<Long> missingIds =
        distinctIds.stream().filter(id -> !result.containsKey(id)).toList();
    if (!missingIds.isEmpty() && isOfficeAddressTableAvailable()) {
      final String missingPlaceholders = buildPlaceholders(missingIds.size());
      final Object[] missingParams = buildInParams(missingIds, hierarchySearchString);
      final OfficeGeolocationRowMapper fallbackMapper =
          new OfficeGeolocationRowMapper(OfficeGeolocationData.SOURCE_OFFICE_ADDRESS);
      this.jdbcTemplate.query(
          "SELECT oa.office_id, a.latitude, a.longitude"
              + " FROM m_office_address oa"
              + " JOIN m_address a ON oa.address_id = a.id"
              + " JOIN m_office o ON oa.office_id = o.id"
              + " WHERE oa.office_id IN ("
              + missingPlaceholders
              + ") AND o.hierarchy LIKE ? AND oa.is_active = true"
              + " AND a.latitude IS NOT NULL AND a.longitude IS NOT NULL"
              + " ORDER BY oa.id ASC",
          rs -> {
            final Long officeId = rs.getLong("office_id");
            result.putIfAbsent(officeId, fallbackMapper.mapRow(rs, 0));
          },
          missingParams);
    }
    return result;
  }

  /** {@inheritDoc} */
  @Override
  public SelfOfficeAddressData retrieveOfficeAddress(final Long officeId) {
    this.context.authenticatedSelfServiceUser();
    validateOfficeExistsInHierarchy(officeId);
    return fetchOfficeAddress(officeId, getHierarchySearchString());
  }

  private SelfOfficeAddressData fetchOfficeAddress(
      final Long officeId, final String hierarchySearchString) {
    if (!isOfficeAddressTableAvailable()) {
      return null;
    }
    final List<SelfOfficeAddressData> results =
        this.jdbcTemplate.query(
            "SELECT "
                + ADDRESS_SELECT_COLUMNS
                + ADDRESS_FROM_JOINS
                + " WHERE oa.office_id = ? AND o.hierarchy LIKE ? AND oa.is_active = true"
                + " ORDER BY oa.id ASC",
            new OfficeAddressRowMapper(),
            officeId,
            hierarchySearchString);
    return results.isEmpty() ? null : results.get(0);
  }

  /** {@inheritDoc} */
  @Override
  public Map<Long, SelfOfficeAddressData> retrieveOfficeAddresses(
      final Collection<Long> officeIds) {
    this.context.authenticatedSelfServiceUser();
    if (officeIds == null || officeIds.isEmpty() || !isOfficeAddressTableAvailable()) {
      return Map.of();
    }
    final List<Long> distinctIds = officeIds.stream().distinct().toList();
    final String placeholders = buildPlaceholders(distinctIds.size());
    final Object[] params = buildInParams(distinctIds, getHierarchySearchString());

    final Map<Long, SelfOfficeAddressData> result = new LinkedHashMap<>();
    final OfficeAddressRowMapper rowMapper = new OfficeAddressRowMapper();
    this.jdbcTemplate.query(
        "SELECT oa.office_id, "
            + ADDRESS_SELECT_COLUMNS
            + ADDRESS_FROM_JOINS
            + " WHERE oa.office_id IN ("
            + placeholders
            + ") AND o.hierarchy LIKE ? AND oa.is_active = true"
            + " ORDER BY oa.id ASC",
        rs -> {
          final Long officeId = rs.getLong("office_id");
          result.putIfAbsent(officeId, rowMapper.mapRow(rs, 0));
        },
        params);
    return result;
  }

  /** {@inheritDoc} */
  @Override
  public SelfOfficeWorkingHoursData retrieveOfficeSchedule(final Long officeId) {
    this.context.authenticatedSelfServiceUser();
    validateOfficeExistsInHierarchy(officeId);
    return fetchOfficeSchedule(officeId, getHierarchySearchString());
  }

  private SelfOfficeWorkingHoursData fetchOfficeSchedule(
      final Long officeId, final String hierarchySearchString) {
    if (!isTableAvailable(TABLE_OFFICE_WORKING_HOURS)) {
      return SelfOfficeWorkingHoursData.instance(officeId, List.of());
    }
    final List<SelfOfficeWorkingHoursDayData> days =
        this.jdbcTemplate.query(
            "SELECT wh.weekday, wh.enabled, wh.opening_time, wh.closing_time"
                + " FROM m_selfservice_office_working_hours wh"
                + " JOIN m_office o ON wh.office_id = o.id"
                + " WHERE wh.office_id = ? AND o.hierarchy LIKE ?"
                + WEEKDAY_ORDER_CLAUSE,
            new OfficeWorkingHoursDayRowMapper(),
            officeId,
            hierarchySearchString);
    return SelfOfficeWorkingHoursData.instance(officeId, days);
  }

  /** {@inheritDoc} */
  @Override
  public Map<Long, SelfOfficeWorkingHoursData> retrieveOfficeSchedules(
      final Collection<Long> officeIds) {
    this.context.authenticatedSelfServiceUser();
    if (officeIds == null || officeIds.isEmpty()) {
      return Map.of();
    }
    final List<Long> distinctIds = officeIds.stream().distinct().toList();
    if (!isTableAvailable(TABLE_OFFICE_WORKING_HOURS)) {
      final Map<Long, SelfOfficeWorkingHoursData> emptyMap = new LinkedHashMap<>();
      for (final Long id : distinctIds) {
        emptyMap.put(id, SelfOfficeWorkingHoursData.instance(id, List.of()));
      }
      return emptyMap;
    }

    final String placeholders = buildPlaceholders(distinctIds.size());
    final Object[] params = buildInParams(distinctIds, getHierarchySearchString());

    final Map<Long, List<SelfOfficeWorkingHoursDayData>> grouped = new LinkedHashMap<>();
    for (final Long id : distinctIds) {
      grouped.put(id, new ArrayList<>());
    }
    final OfficeWorkingHoursDayRowMapper rowMapper = new OfficeWorkingHoursDayRowMapper();
    this.jdbcTemplate.query(
        "SELECT wh.office_id, wh.weekday, wh.enabled, wh.opening_time, wh.closing_time"
            + " FROM m_selfservice_office_working_hours wh"
            + " JOIN m_office o ON wh.office_id = o.id"
            + " WHERE wh.office_id IN ("
            + placeholders
            + ") AND o.hierarchy LIKE ?"
            + WEEKDAY_ORDER_CLAUSE,
        rs -> {
          final Long officeId = rs.getLong("office_id");
          final SelfOfficeWorkingHoursDayData day = rowMapper.mapRow(rs, 0);
          grouped.computeIfAbsent(officeId, k -> new ArrayList<>()).add(day);
        },
        params);

    final Map<Long, SelfOfficeWorkingHoursData> result = new LinkedHashMap<>();
    for (final Map.Entry<Long, List<SelfOfficeWorkingHoursDayData>> entry : grouped.entrySet()) {
      result.put(
          entry.getKey(), SelfOfficeWorkingHoursData.instance(entry.getKey(), entry.getValue()));
    }
    return result;
  }

  private static String buildPlaceholders(final int count) {
    return String.join(", ", Collections.nCopies(count, "?"));
  }

  private static Object[] buildInParams(
      final List<Long> officeIds, final String hierarchySearchString) {
    final Object[] params = new Object[officeIds.size() + 1];
    for (int i = 0; i < officeIds.size(); i++) {
      params[i] = officeIds.get(i);
    }
    params[officeIds.size()] = hierarchySearchString;
    return params;
  }

  private static final class OfficeCoreRow {
    private final Long id;
    private final String name;
    private final String externalId;
    private final String openingDate;
    private final Long parentId;
    private final String parentName;

    private OfficeCoreRow(
        final Long id,
        final String name,
        final String externalId,
        final String openingDate,
        final Long parentId,
        final String parentName) {
      this.id = id;
      this.name = name;
      this.externalId = externalId;
      this.openingDate = openingDate;
      this.parentId = parentId;
      this.parentName = parentName;
    }
  }

  private static final class OfficeCoreRowMapper implements RowMapper<OfficeCoreRow> {

    @Override
    public OfficeCoreRow mapRow(final ResultSet rs, final int rowNum) throws SQLException {
      final Long id = rs.getLong("id");
      final String name = rs.getString("name");
      final String externalId = rs.getString("external_id");
      final Date openingSqlDate = rs.getDate("opening_date");
      final String openingDate =
          openingSqlDate != null ? openingSqlDate.toLocalDate().toString() : null;
      final long parentIdRaw = rs.getLong("parent_id");
      final Long parentId = rs.wasNull() ? null : parentIdRaw;
      final String parentName = rs.getString("parent_name");
      return new OfficeCoreRow(id, name, externalId, openingDate, parentId, parentName);
    }
  }

  private static final class OfficeServiceRowMapper implements RowMapper<OfficeServiceData> {

    @Override
    public OfficeServiceData mapRow(final ResultSet rs, final int rowNum) throws SQLException {
      final Long serviceId = rs.getLong("id");
      final String serviceName = rs.getString("service_name");
      final String serviceExternalId = rs.getString("service_external_id");
      final String workingHours = rs.getString("working_hours");
      return OfficeServiceData.instance(serviceId, serviceName, serviceExternalId, workingHours);
    }
  }

  private static final class OfficeGeolocationRowMapper
      implements RowMapper<OfficeGeolocationData> {

    private final String source;

    private OfficeGeolocationRowMapper(final String source) {
      this.source = source;
    }

    @Override
    public OfficeGeolocationData mapRow(final ResultSet rs, final int rowNum) throws SQLException {
      final BigDecimal latitude = rs.getBigDecimal("latitude");
      final BigDecimal longitude = rs.getBigDecimal("longitude");
      return OfficeGeolocationData.instance(latitude, longitude, source);
    }
  }

  static final class OfficeAddressRowMapper implements RowMapper<SelfOfficeAddressData> {

    @Override
    public SelfOfficeAddressData mapRow(final ResultSet rs, final int rowNum) throws SQLException {
      final String street = rs.getString("street");
      final String addressLine1 = rs.getString("address_line_1");
      final String addressLine2 = rs.getString("address_line_2");
      final String addressLine3 = rs.getString("address_line_3");
      final String townVillage = rs.getString("town_village");
      final String countyDistrict = rs.getString("county_district");
      final String postalCode = rs.getString("postal_code");
      final String city = rs.getString("city");
      final String stateProvince = rs.getString("state_province");
      final String countryName = rs.getString("country_name");
      final String addressType = rs.getString("address_type");
      final BigDecimal latitude = rs.getBigDecimal("latitude");
      final BigDecimal longitude = rs.getBigDecimal("longitude");
      return SelfOfficeAddressData.instance(
          street,
          addressLine1,
          addressLine2,
          addressLine3,
          townVillage,
          countyDistrict,
          postalCode,
          city,
          stateProvince,
          countryName,
          addressType,
          latitude,
          longitude);
    }
  }

  static final class OfficeWorkingHoursDayRowMapper
      implements RowMapper<SelfOfficeWorkingHoursDayData> {

    @Override
    public SelfOfficeWorkingHoursDayData mapRow(final ResultSet rs, final int rowNum)
        throws SQLException {
      final String weekday = rs.getString("weekday");
      final Boolean enabled = rs.getBoolean("enabled");
      final Time openingSqlTime = rs.getTime("opening_time");
      final Time closingSqlTime = rs.getTime("closing_time");
      final String openingTime =
          openingSqlTime != null ? openingSqlTime.toLocalTime().format(TIME_FORMATTER) : null;
      final String closingTime =
          closingSqlTime != null ? closingSqlTime.toLocalTime().format(TIME_FORMATTER) : null;
      return SelfOfficeWorkingHoursDayData.instance(weekday, enabled, openingTime, closingTime);
    }
  }
}
