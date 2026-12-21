/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.service;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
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
import org.apache.fineract.selfservice.office.data.BranchData;
import org.apache.fineract.selfservice.office.data.NearestOfficeData;
import org.apache.fineract.selfservice.office.data.NearestOfficeSearch;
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
@Transactional(readOnly = true)
public class SelfServiceOfficeReadPlatformServiceImpl
    implements SelfServiceOfficeReadPlatformService {

  private final BranchDirectory directory;

  @Override
  public Map<Long, BranchData.Profile> profiles(List<Long> permittedIds) {
    context.authenticatedSelfServiceUser();
    return directory.profiles(permittedIds);
  }

  @Override
  public boolean serviceExists(String code) {
    context.authenticatedSelfServiceUser();
    return directory.serviceExists(code);
  }

  @Override
  public Set<Long> offering(List<Long> permittedIds, String code) {
    context.authenticatedSelfServiceUser();
    return directory.offering(permittedIds, code);
  }

  @Override
  public List<BranchData.Service> catalog(String code) {
    context.authenticatedSelfServiceUser();
    return directory.schema().hasCatalog()
        ? List.copyOf(directory.catalog(code).values())
        : List.of();
  }

  @Override
  public List<BranchData.Stop> mobileStops(Long officeId) {
    validateOfficeExistsInHierarchy(officeId);
    return directory
        .stops(directory.schema(), getHierarchySearchString(), officeId, tenantNow.get())
        .getOrDefault(officeId, List.of());
  }

  private final JdbcTemplate jdbcTemplate;
  private final PlatformSelfServiceSecurityContext context;
  private final Supplier<LocalDateTime> tenantNow;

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
    directory = new BranchDirectory(jdbcTemplate);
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
    return readServices(officeId, getHierarchySearchString());
  }

  private Collection<OfficeServiceData> readServices(Long officeId, String hierarchy) {
    var schema = directory.schema();
    if (schema.hasAssignmentActiveFlag() || schema.hasCatalogLink())
      return directory
          .assignments(schema, hierarchy, List.of(officeId))
          .getOrDefault(officeId, List.of());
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

  /** {@inheritDoc} */
  @Override
  public List<NearestOfficeData> retrieveNearestOffices(final NearestOfficeSearch search) {
    return retrieveNearestOffices(search, null);
  }

  @Override
  public List<NearestOfficeData> retrieveNearestOffices(NearestOfficeSearch search, String code) {
    final String hierarchy = getHierarchySearchString();
    final boolean addressTableAvailable = isOfficeAddressTableAvailable();
    if (!addressTableAvailable && (search.city() != null || search.state() != null)) {
      return List.of();
    }

    var schema = directory.schema();
    final LocalDateTime now = tenantNow.get();
    final NearestOfficeQuery query =
        NearestOfficeQuery.build(search, hierarchy, addressTableAvailable, schema, code);
    final Double radiusMeters = search.radiusKm() == null ? null : search.radiusKm() * 1000;
    var candidates =
        jdbcTemplate.query(
            query.sql(),
            (rs, rowNum) -> mapCandidate(rs, schema.hasOperationalProfiles()),
            query.args().toArray());
    var mobileIds =
        candidates.stream()
            .filter(c -> c.source() == OfficeGeolocationData.Source.MOBILE_STOP)
            .map(Candidate::id)
            .toList();
    var stops = directory.nextStops(schema, hierarchy, mobileIds, now);
    final List<RankedOffice> ranked =
        candidates.stream()
            .map(c -> c.locate(stops))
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

    final List<RankedOffice> results;
    final Map<Long, List<SelfOfficeWorkingHoursData.Day>> schedules;
    if (search.openNow()) {
      schedules = scheduleTableAvailable ? readSchedules(officeIds(ranked), hierarchy) : Map.of();
      results =
          ranked.stream()
              .filter(
                  office ->
                      Boolean.TRUE.equals(
                          isOpen(
                              office.candidate(),
                              stops,
                              schedules.get(office.candidate().id()),
                              now)))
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
              isOpen(candidate, stops, days, now),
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
                  : null,
              stops.containsKey(candidate.id()) ? stops.get(candidate.id()).getFirst() : null));
    }
    return offices;
  }

  /** Mobile visits use their own hours. Fixed offices may have no configured schedule. */
  private static Boolean isOpen(
      Candidate candidate,
      Map<Long, List<BranchData.Stop>> stops,
      List<SelfOfficeWorkingHoursData.Day> days,
      LocalDateTime now) {
    if (stops.containsKey(candidate.id())) return stops.get(candidate.id()).getFirst().ongoing(now);
    return OfficeOpeningHours.isOpen(days, now);
  }

  private static Candidate mapCandidate(ResultSet rs, boolean profiles) throws SQLException {
    boolean mobile = profiles && "MOBILE".equals(rs.getString("office_type"));
    final boolean pinned = rs.getObject("pin_office_id") != null;
    final BigDecimal latitude =
        mobile ? null : rs.getBigDecimal(pinned ? "pin_latitude" : "address_latitude");
    final BigDecimal longitude =
        mobile ? null : rs.getBigDecimal(pinned ? "pin_longitude" : "address_longitude");
    return new Candidate(
        rs.getLong("id"),
        rs.getString("name"),
        rs.getString("external_id"),
        rs.getObject("parent_id", Long.class),
        rs.getString("parent_name"),
        latitude,
        longitude,
        mobile
            ? OfficeGeolocationData.Source.MOBILE_STOP
            : pinned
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
    var schema = directory.schema();
    if (schema.hasAssignmentActiveFlag() || schema.hasCatalogLink())
      return directory.assignments(schema, hierarchy, officeIds);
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

  /** An office that passed the SQL filters. Mobile coordinates come from the next stop. */
  private record Candidate(
      long id,
      String name,
      String externalId,
      Long parentId,
      String parentName,
      BigDecimal latitude,
      BigDecimal longitude,
      OfficeGeolocationData.Source source) {
    Candidate locate(Map<Long, List<BranchData.Stop>> stops) {
      if (source != OfficeGeolocationData.Source.MOBILE_STOP) {
        return latitude == null || longitude == null ? null : this;
      }
      var visits = stops.get(id);
      if (visits == null) return null;
      var stop = visits.getFirst();
      if (stop.latitude() == null || stop.longitude() == null) return null;
      return new Candidate(
          id, name, externalId, parentId, parentName, stop.latitude(), stop.longitude(), source);
    }
  }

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
