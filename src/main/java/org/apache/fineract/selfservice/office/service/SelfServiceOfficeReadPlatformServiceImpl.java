/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.service;

import java.math.BigDecimal;
import java.sql.DatabaseMetaData;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.time.LocalDateTime;
import java.time.LocalTime;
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
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.service.DateUtils;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.organisation.office.exception.OfficeNotFoundException;
import org.apache.fineract.selfservice.office.data.NearestOfficeData;
import org.apache.fineract.selfservice.office.data.NearestOfficeSearch;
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
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.annotation.Transactional;

/**
 * JDBC-backed implementation of {@link SelfServiceOfficeReadPlatformService} that enforces
 * hierarchy-based security scoping on every query.
 */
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
  private final Supplier<LocalDateTime> tenantNow;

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
  public SelfServiceOfficeReadPlatformServiceImpl(
      final JdbcTemplate jdbcTemplate, final PlatformSelfServiceSecurityContext context) {
    this(jdbcTemplate, context, DateUtils::getLocalDateTimeOfTenant);
  }

  /** Lets tests fix the tenant's local time used for opening hours. */
  SelfServiceOfficeReadPlatformServiceImpl(
      final JdbcTemplate jdbcTemplate,
      final PlatformSelfServiceSecurityContext context,
      final Supplier<LocalDateTime> tenantNow) {
    this.jdbcTemplate = jdbcTemplate;
    this.context = context;
    this.tenantNow = tenantNow;
  }

  private static final String ADDRESS_COLUMNS =
      "a.street, a.postal_code, a.city, sp.code_value AS state_province,"
          + " cv.code_value AS country_name, a.address_line_1, a.address_line_2,"
          + " a.address_line_3, a.town_village, a.county_district,"
          + " atype.code_value AS address_type, a.latitude, a.longitude";

  private static final String ADDRESS_FROM =
      " FROM m_office_address oa"
          + " JOIN m_address a ON oa.address_id = a.id"
          + " JOIN m_office o ON oa.office_id = o.id"
          + " LEFT JOIN m_code_value sp ON a.state_province_id = sp.id"
          + " LEFT JOIN m_code_value cv ON a.country_id = cv.id"
          + " LEFT JOIN m_code_value atype ON oa.address_type_id = atype.id";

  private static final DateTimeFormatter OFFICE_TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

  private static final String WORKING_HOURS_TABLE = "m_selfservice_office_working_hours";

  private static final String WEEKDAY_RANK =
      "CASE wh.weekday WHEN 'MONDAY' THEN 1 WHEN 'TUESDAY' THEN 2 WHEN 'WEDNESDAY' THEN 3"
          + " WHEN 'THURSDAY' THEN 4 WHEN 'FRIDAY' THEN 5 WHEN 'SATURDAY' THEN 6"
          + " WHEN 'SUNDAY' THEN 7 END";

  // Cache only tables already found so migrations can make a previously absent table available.
  private final Set<String> tenantsWithOfficeAddress = ConcurrentHashMap.newKeySet();
  private final Set<String> tenantsWithOfficeProfiles = ConcurrentHashMap.newKeySet();
  private final Set<String> tenantsWithWorkingHours = ConcurrentHashMap.newKeySet();

  /** {@inheritDoc} */
  @Override
  public boolean isOfficeAddressTableAvailable() {
    return isTableAvailable("m_office_address", tenantsWithOfficeAddress);
  }

  private boolean isTableAvailable(String table, Set<String> migratedTenants) {
    final FineractPlatformTenant tenant = ThreadLocalContextUtil.getTenant();
    final String tenantId = tenant == null ? null : tenant.getTenantIdentifier();
    if (tenantId != null && migratedTenants.contains(tenantId)) {
      return true;
    }

    final boolean available =
        Boolean.TRUE.equals(
            jdbcTemplate.execute(
                (ConnectionCallback<Boolean>)
                    conn -> {
                      try (ResultSet tables =
                          conn.getMetaData()
                              .getTables(conn.getCatalog(), conn.getSchema(), table, null)) {
                        while (tables.next()) {
                          if (table.equalsIgnoreCase(tables.getString("TABLE_NAME"))) {
                            return true;
                          }
                        }
                        return false;
                      }
                    }));
    if (available && tenantId != null) {
      migratedTenants.add(tenantId);
    }
    return available;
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
    validateOfficeExistsInHierarchy(officeId);
    final String hierarchy = getHierarchySearchString();
    final OfficeDetailsData office;
    try {
      office =
          this.jdbcTemplate.queryForObject(
              "SELECT o.id, o.name, o.external_id, o.opening_date, o.parent_id, p.name AS"
                  + " parent_name FROM m_office o LEFT JOIN m_office p ON p.id = o.parent_id WHERE"
                  + " o.id = ? AND o.hierarchy LIKE ?",
              (rs, rowNum) ->
                  new OfficeDetailsData(
                      rs.getLong("id"),
                      rs.getString("name"),
                      null,
                      rs.getString("external_id"),
                      rs.getString("opening_date"),
                      rs.getObject("parent_id", Long.class),
                      rs.getString("parent_name"),
                      null,
                      null,
                      null,
                      null),
              officeId,
              hierarchy);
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
    final SelfOfficeAddressData address = readAddress(officeId, hierarchy);
    final OfficeGeolocationData pin = readOfficeGeolocation(officeId, hierarchy);
    final OfficeGeolocationData geolocation = pin == null ? addressGeolocation(address) : pin;
    return new OfficeDetailsData(
        office.getId(),
        office.getName(),
        retrieveOfficeFullNames(List.of(officeId)).get(officeId),
        office.getExternalId(),
        office.getOpeningDate(),
        office.getParentId(),
        office.getParentName(),
        address == null ? SelfOfficeAddressData.EMPTY : address,
        geolocation == null ? OfficeGeolocationData.EMPTY : geolocation,
        readSchedule(officeId, hierarchy),
        readServices(officeId, hierarchy));
  }

  @Override
  public Map<Long, String> retrieveOfficeFullNames(final Collection<Long> officeIds) {
    final Map<Long, String> fullNames = new HashMap<>();
    if (officeIds.isEmpty()
        || !isTableAvailable("m_selfservice_office_profile", tenantsWithOfficeProfiles)) {
      return fullNames;
    }
    final String placeholders = String.join(",", Collections.nCopies(officeIds.size(), "?"));
    final List<Object> args = new ArrayList<>();
    args.add(getHierarchySearchString());
    args.addAll(officeIds);
    jdbcTemplate.query(
        "SELECT p.office_id, p.full_name FROM m_selfservice_office_profile p"
            + " JOIN m_office o ON o.id = p.office_id"
            + " WHERE o.hierarchy LIKE ? AND p.office_id IN ("
            + placeholders
            + ")",
        (RowCallbackHandler)
            rs -> fullNames.put(rs.getLong("office_id"), rs.getString("full_name")),
        args.toArray());
    return fullNames;
  }

  @Override
  public SelfOfficeWorkingHoursData retrieveOfficeSchedule(final Long officeId) {
    validateOfficeExistsInHierarchy(officeId);
    return readSchedule(officeId, getHierarchySearchString());
  }

  private SelfOfficeWorkingHoursData readSchedule(Long officeId, String hierarchy) {
    if (!isTableAvailable(WORKING_HOURS_TABLE, tenantsWithWorkingHours)) {
      return new SelfOfficeWorkingHoursData(officeId, List.of());
    }
    final List<SelfOfficeWorkingHoursData.Day> days =
        jdbcTemplate.query(
            "SELECT wh.weekday, wh.enabled, wh.opening_time, wh.closing_time FROM"
                + " m_selfservice_office_working_hours wh JOIN m_office o ON wh.office_id = o.id"
                + " WHERE wh.office_id = ? AND o.hierarchy LIKE ? ORDER BY "
                + WEEKDAY_RANK,
            (rs, rowNum) -> mapDay(rs),
            officeId,
            hierarchy);
    return new SelfOfficeWorkingHoursData(officeId, days);
  }

  private static SelfOfficeWorkingHoursData.Day mapDay(ResultSet rs) throws SQLException {
    return new SelfOfficeWorkingHoursData.Day(
        rs.getString("weekday"),
        rs.getBoolean("enabled"),
        formatTime(rs.getObject("opening_time", LocalTime.class)),
        formatTime(rs.getObject("closing_time", LocalTime.class)));
  }

  private static String formatTime(LocalTime time) {
    return time == null ? null : OFFICE_TIME_FORMAT.format(time);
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
    return readServices(officeId, getHierarchySearchString());
  }

  private Collection<OfficeServiceData> readServices(Long officeId, String hierarchy) {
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
        hierarchy);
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
    final String hierarchy = getHierarchySearchString();
    final OfficeGeolocationData pin = readOfficeGeolocation(officeId, hierarchy);
    return pin == null ? addressGeolocation(readAddress(officeId, hierarchy)) : pin;
  }

  private OfficeGeolocationData readOfficeGeolocation(Long officeId, String hierarchy) {
    try {
      return this.jdbcTemplate.queryForObject(
          "SELECT g.latitude, g.longitude"
              + " FROM m_selfservice_office_geolocation g"
              + " JOIN m_office o ON g.office_id = o.id"
              + " WHERE g.office_id = ? AND o.hierarchy LIKE ?",
          new OfficeGeolocationRowMapper(OfficeGeolocationData.SOURCE_OFFICE_GEOLOCATION),
          officeId,
          hierarchySearchString);
          hierarchy);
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
  private static OfficeGeolocationData addressGeolocation(SelfOfficeAddressData address) {
    if (address == null || address.getLatitude() == null || address.getLongitude() == null) {
      return null;
    }
    return new OfficeGeolocationData(
        address.getLatitude(), address.getLongitude(), OfficeGeolocationData.Source.OFFICE_ADDRESS);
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
  public SelfOfficeAddressData retrieveOfficeAddress(final Long officeId) {
    validateOfficeExistsInHierarchy(officeId);
    return readAddress(officeId, getHierarchySearchString());
  }

  private SelfOfficeAddressData readAddress(Long officeId, String hierarchy) {
    if (!isOfficeAddressTableAvailable()) {
      return null;
    }

    try {
      return this.jdbcTemplate.queryForObject(
          "SELECT "
              + ADDRESS_COLUMNS
              + ADDRESS_FROM
              + " WHERE oa.office_id = ? AND o.hierarchy LIKE ? AND oa.is_active = true"
              + " ORDER BY oa.id DESC LIMIT 1",
          SelfServiceOfficeReadPlatformServiceImpl::mapAddress,
          officeId,
          hierarchy);
    } catch (final EmptyResultDataAccessException e) {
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
  /** {@inheritDoc} */
  @Override
  public Map<Long, SelfOfficeAddressData> retrieveOfficeAddresses(
      final Collection<Long> officeIds) {

    final Map<Long, SelfOfficeAddressData> addresses = new HashMap<>();

    if (officeIds == null || officeIds.isEmpty() || !isOfficeAddressTableAvailable()) {
      return addresses;
    }

    final String placeholders = String.join(",", Collections.nCopies(officeIds.size(), "?"));

    final String sql =
        "SELECT oa.office_id, "
            + ADDRESS_COLUMNS
            + ADDRESS_FROM
            + " WHERE oa.is_active = true"
            + " AND o.hierarchy LIKE ?"
            + " AND oa.office_id IN ("
            + placeholders
            + ")"
            + " ORDER BY oa.id DESC";

    final Object[] args = new Object[officeIds.size() + 1];
    args[0] = getHierarchySearchString();

    int index = 1;
    for (Long officeId : officeIds) {
      args[index++] = officeId;
    }

    jdbcTemplate.query(
        sql,
        (RowCallbackHandler)
            rs -> addresses.putIfAbsent(rs.getLong("office_id"), mapAddress(rs, 0)),
        args);

    return addresses;
  }

  /** {@inheritDoc} */
  @Override
  public Map<Long, OfficeGeolocationData> retrieveOfficeGeolocations(
      final Collection<Long> officeIds) {

    final Map<Long, OfficeGeolocationData> geolocations = new HashMap<>();

    if (officeIds == null || officeIds.isEmpty()) {
      return geolocations;
    }

    final String placeholders = String.join(",", Collections.nCopies(officeIds.size(), "?"));

    final String sql =
        "SELECT g.office_id, g.latitude, g.longitude"
            + " FROM m_selfservice_office_geolocation g"
            + " JOIN m_office o ON g.office_id = o.id"
            + " WHERE o.hierarchy LIKE ?"
            + " AND g.office_id IN ("
            + placeholders
            + ")";

    final Object[] args = new Object[officeIds.size() + 1];
    args[0] = getHierarchySearchString();

    int index = 1;
    for (Long officeId : officeIds) {
      args[index++] = officeId;
    }

    jdbcTemplate.query(
        sql,
        (RowCallbackHandler)
            rs ->
                geolocations.put(
                    rs.getLong("office_id"),
                    OfficeGeolocationData.instance(
                        rs.getBigDecimal("latitude"), rs.getBigDecimal("longitude"))),
        args);

    final List<Long> missingPins =
        officeIds.stream().filter(officeId -> !geolocations.containsKey(officeId)).toList();
    retrieveOfficeAddresses(missingPins)
        .forEach(
            (officeId, address) -> {
              final OfficeGeolocationData fallback = addressGeolocation(address);
              if (fallback != null) {
                geolocations.put(officeId, fallback);
              }
            });
    return geolocations;
  }

  /** {@inheritDoc} */
  @Override
  public List<NearestOfficeData> retrieveNearestOffices(final NearestOfficeSearch search) {
    final String hierarchy = getHierarchySearchString();
    final boolean addressTableAvailable = isOfficeAddressTableAvailable();
    if (!addressTableAvailable && (search.city() != null || search.state() != null)) {
      return List.of();
    }

    final NearestOfficeQuery query =
        NearestOfficeQuery.build(search, hierarchy, addressTableAvailable);
    final Double radiusMeters = search.radiusKm() == null ? null : search.radiusKm() * 1000;
    final List<RankedOffice> ranked =
        jdbcTemplate
            .query(query.sql(), (rs, rowNum) -> mapCandidate(rs), query.args().toArray())
            .stream()
            .filter(candidate -> candidate != null)
            .map(
                candidate ->
                    new RankedOffice(
                        candidate,
                        GeoDistance.meters(
                            search.latitude(),
                            search.longitude(),
                            candidate.latitude().doubleValue(),
                            candidate.longitude().doubleValue())))
            .filter(office -> radiusMeters == null || office.distanceMeters() <= radiusMeters)
            .sorted(
                Comparator.comparingDouble(RankedOffice::distanceMeters)
                    .thenComparing(office -> office.candidate().id()))
            .toList();

    // Opening hours must filter before the limit; otherwise only the results need a schedule.
    final boolean scheduleTableAvailable =
        isTableAvailable(WORKING_HOURS_TABLE, tenantsWithWorkingHours);
    final LocalDateTime now = tenantNow.get();
    final List<RankedOffice> results;
    final Map<Long, List<SelfOfficeWorkingHoursData.Day>> schedules;
    if (search.openNow()) {
      schedules = scheduleTableAvailable ? readSchedules(officeIds(ranked), hierarchy) : Map.of();
      results =
          ranked.stream()
              .filter(
                  office ->
                      Boolean.TRUE.equals(
                          OfficeOpeningHours.isOpen(schedules.get(office.candidate().id()), now)))
              .limit(search.limit())
              .toList();
    } else {
      results = ranked.stream().limit(search.limit()).toList();
      schedules = scheduleTableAvailable ? readSchedules(officeIds(results), hierarchy) : Map.of();
    }

    final List<Long> resultIds = officeIds(results);
    final Map<Long, SelfOfficeAddressData> addresses =
        search.includes(NearestOfficeSearch.Section.ADDRESS)
            ? retrieveOfficeAddresses(resultIds)
            : Map.of();
    final Map<Long, List<OfficeServiceData>> services =
        search.includes(NearestOfficeSearch.Section.SERVICES)
            ? readServices(resultIds, hierarchy)
            : Map.of();

    final List<NearestOfficeData> offices = new ArrayList<>(results.size());
    for (RankedOffice office : results) {
      final Candidate candidate = office.candidate();
      final List<SelfOfficeWorkingHoursData.Day> days =
          schedules.getOrDefault(candidate.id(), List.of());
      offices.add(
          new NearestOfficeData(
              candidate.id(),
              candidate.name(),
              candidate.externalId(),
              candidate.parentId(),
              candidate.parentName(),
              Math.round(office.distanceMeters()),
              OfficeOpeningHours.isOpen(days, now),
              search.includes(NearestOfficeSearch.Section.ADDRESS)
                  ? addresses.getOrDefault(candidate.id(), SelfOfficeAddressData.EMPTY)
                  : null,
              search.includes(NearestOfficeSearch.Section.GEOLOCATION)
                  ? new OfficeGeolocationData(
                      candidate.latitude(), candidate.longitude(), candidate.source())
                  : null,
              search.includes(NearestOfficeSearch.Section.SCHEDULE)
                  ? new SelfOfficeWorkingHoursData(candidate.id(), days)
                  : null,
              search.includes(NearestOfficeSearch.Section.SERVICES)
                  ? services.getOrDefault(candidate.id(), List.of())
                  : null));
    }
    return offices;
  }

  /** Maps a candidate row, preferring the office pin over the address coordinates. */
  private static Candidate mapCandidate(ResultSet rs) throws SQLException {
    final boolean pinned = rs.getObject("pin_office_id") != null;
    final BigDecimal latitude = rs.getBigDecimal(pinned ? "pin_latitude" : "address_latitude");
    final BigDecimal longitude = rs.getBigDecimal(pinned ? "pin_longitude" : "address_longitude");
    if (latitude == null || longitude == null) {
      return null;
    }
    return new Candidate(
        rs.getLong("id"),
        rs.getString("name"),
        rs.getString("external_id"),
        rs.getObject("parent_id", Long.class),
        rs.getString("parent_name"),
        latitude,
        longitude,
        pinned
            ? OfficeGeolocationData.Source.OFFICE_GEOLOCATION
            : OfficeGeolocationData.Source.OFFICE_ADDRESS);
  }

  private Map<Long, List<SelfOfficeWorkingHoursData.Day>> readSchedules(
      List<Long> officeIds, String hierarchy) {
    final Map<Long, List<SelfOfficeWorkingHoursData.Day>> schedules = new HashMap<>();
    if (officeIds.isEmpty()) {
      return schedules;
    }
    jdbcTemplate.query(
        "SELECT wh.office_id, wh.weekday, wh.enabled, wh.opening_time, wh.closing_time FROM "
            + WORKING_HOURS_TABLE
            + " wh JOIN m_office o ON wh.office_id = o.id WHERE o.hierarchy LIKE ?"
            + " AND wh.office_id IN ("
            + placeholders(officeIds.size())
            + ") ORDER BY wh.office_id, "
            + WEEKDAY_RANK,
        (RowCallbackHandler)
            rs ->
                schedules
                    .computeIfAbsent(rs.getLong("office_id"), id -> new ArrayList<>())
                    .add(mapDay(rs)),
        withHierarchyFirst(hierarchy, officeIds));
    return schedules;
  }

  private Map<Long, List<OfficeServiceData>> readServices(List<Long> officeIds, String hierarchy) {
    final Map<Long, List<OfficeServiceData>> services = new LinkedHashMap<>();
    if (officeIds.isEmpty()) {
      return services;
    }
    final OfficeServiceRowMapper mapper = new OfficeServiceRowMapper();
    jdbcTemplate.query(
        "SELECT s.office_id, s.id, s.service_name, s.service_external_id, s.working_hours"
            + " FROM m_selfservice_office_service s JOIN m_office o ON s.office_id = o.id"
            + " WHERE o.hierarchy LIKE ? AND s.office_id IN ("
            + placeholders(officeIds.size())
            + ") ORDER BY s.office_id, s.id",
        (RowCallbackHandler)
            rs ->
                services
                    .computeIfAbsent(rs.getLong("office_id"), id -> new ArrayList<>())
                    .add(mapper.mapRow(rs, 0)),
        withHierarchyFirst(hierarchy, officeIds));
    return services;
  }

  private static String placeholders(int count) {
    return String.join(",", Collections.nCopies(count, "?"));
  }

  private static Object[] withHierarchyFirst(String hierarchy, List<Long> officeIds) {
    final Object[] args = new Object[officeIds.size() + 1];
    args[0] = hierarchy;
    for (int i = 0; i < officeIds.size(); i++) {
      args[i + 1] = officeIds.get(i);
    }
    return args;
  }

  private static List<Long> officeIds(List<RankedOffice> offices) {
    return offices.stream().map(office -> office.candidate().id()).toList();
  }

  /** An office with coordinates that passed the SQL filters. */
  private record Candidate(
      long id,
      String name,
      String externalId,
      Long parentId,
      String parentName,
      BigDecimal latitude,
      BigDecimal longitude,
      OfficeGeolocationData.Source source) {}

  private record RankedOffice(Candidate candidate, double distanceMeters) {}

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
      return OfficeGeolocationData.instance(
          rs.getBigDecimal("latitude"), rs.getBigDecimal("longitude"));
    }
  }

  private static SelfOfficeAddressData mapAddress(ResultSet rs, int rowNum) throws SQLException {
    return new SelfOfficeAddressData(
        rs.getString("street"),
        rs.getString("postal_code"),
        rs.getString("city"),
        rs.getString("state_province"),
        rs.getString("country_name"),
        rs.getString("address_line_1"),
        rs.getString("address_line_2"),
        rs.getString("address_line_3"),
        rs.getString("town_village"),
        rs.getString("county_district"),
        rs.getString("address_type"),
        rs.getBigDecimal("latitude"),
        rs.getBigDecimal("longitude"));
  }
}
