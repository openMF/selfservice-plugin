/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.organisation.office.exception.OfficeNotFoundException;
import org.apache.fineract.selfservice.office.data.OfficeDetailsData;
import org.apache.fineract.selfservice.office.data.OfficeGeolocationData;
import org.apache.fineract.selfservice.office.data.OfficeServiceData;
import org.apache.fineract.selfservice.office.data.SelfOfficeAddressData;
import org.apache.fineract.selfservice.office.data.SelfOfficeWorkingHoursData;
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
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SelfServiceOfficeReadPlatformServiceImpl
    implements SelfServiceOfficeReadPlatformService {

  private final JdbcTemplate jdbcTemplate;
  private final PlatformSelfServiceSecurityContext context;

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

  // Cache only tables already found so migrations can make a previously absent table available.
  private final Set<String> tenantsWithOfficeAddress = ConcurrentHashMap.newKeySet();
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
    this.context.authenticatedSelfServiceUser();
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

    final SelfOfficeAddressData address = readAddress(officeId, hierarchy);
    final OfficeGeolocationData pin = readOfficeGeolocation(officeId, hierarchy);
    final OfficeGeolocationData geolocation = pin == null ? addressGeolocation(address) : pin;
    return new OfficeDetailsData(
        office.getId(),
        office.getName(),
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
  public SelfOfficeWorkingHoursData retrieveOfficeSchedule(final Long officeId) {
    validateOfficeExistsInHierarchy(officeId);
    return readSchedule(officeId, getHierarchySearchString());
  }

  private SelfOfficeWorkingHoursData readSchedule(Long officeId, String hierarchy) {
    if (!isTableAvailable("m_selfservice_office_working_hours", tenantsWithWorkingHours)) {
      return new SelfOfficeWorkingHoursData(officeId, List.of());
    }
    final List<SelfOfficeWorkingHoursData.Day> days =
        jdbcTemplate.query(
            "SELECT wh.weekday, wh.enabled, wh.opening_time, wh.closing_time FROM"
                + " m_selfservice_office_working_hours wh JOIN m_office o ON wh.office_id = o.id"
                + " WHERE wh.office_id = ? AND o.hierarchy LIKE ? ORDER BY CASE wh.weekday WHEN"
                + " 'MONDAY' THEN 1 WHEN 'TUESDAY' THEN 2 WHEN 'WEDNESDAY' THEN 3 WHEN 'THURSDAY'"
                + " THEN 4 WHEN 'FRIDAY' THEN 5 WHEN 'SATURDAY' THEN 6 WHEN 'SUNDAY' THEN 7 END",
            (rs, rowNum) ->
                new SelfOfficeWorkingHoursData.Day(
                    rs.getString("weekday"),
                    rs.getBoolean("enabled"),
                    formatTime(rs.getObject("opening_time", LocalTime.class)),
                    formatTime(rs.getObject("closing_time", LocalTime.class))),
            officeId,
            hierarchy);
    return new SelfOfficeWorkingHoursData(officeId, days);
  }

  private static String formatTime(LocalTime time) {
    return time == null ? null : OFFICE_TIME_FORMAT.format(time);
  }

  /** {@inheritDoc} */
  @Override
  public Collection<OfficeServiceData> retrieveOfficeServices(final Long officeId) {
    this.context.authenticatedSelfServiceUser();
    validateOfficeExistsInHierarchy(officeId);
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
        hierarchy);
  }

  /** {@inheritDoc} */
  @Override
  public OfficeGeolocationData retrieveOfficeGeolocation(final Long officeId) {
    this.context.authenticatedSelfServiceUser();
    validateOfficeExistsInHierarchy(officeId);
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
          new OfficeGeolocationRowMapper(),
          officeId,
          hierarchy);
    } catch (final EmptyResultDataAccessException e) {
      return null;
    }
  }

  private static OfficeGeolocationData addressGeolocation(SelfOfficeAddressData address) {
    if (address == null || address.getLatitude() == null || address.getLongitude() == null) {
      return null;
    }
    return new OfficeGeolocationData(
        address.getLatitude(), address.getLongitude(), OfficeGeolocationData.Source.OFFICE_ADDRESS);
  }

  /** {@inheritDoc} */
  @Override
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
  }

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

    @Override
    public OfficeGeolocationData mapRow(final ResultSet rs, final int rowNum) throws SQLException {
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
