/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.sql.ResultSet;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.organisation.office.domain.Office;
import org.apache.fineract.organisation.office.exception.OfficeNotFoundException;
import org.apache.fineract.selfservice.office.data.OfficeDetailsData;
import org.apache.fineract.selfservice.office.data.OfficeGeolocationData;
import org.apache.fineract.selfservice.office.data.OfficeServiceData;
import org.apache.fineract.selfservice.office.data.SelfOfficeAddressData;
import org.apache.fineract.selfservice.office.data.SelfOfficeWorkingHoursData;
import org.apache.fineract.selfservice.office.data.SelfOfficeWorkingHoursDayData;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;

@ExtendWith(MockitoExtension.class)
class SelfServiceOfficeReadPlatformServiceImplTest {

  @Mock private JdbcTemplate jdbcTemplate;
  @Mock private PlatformSelfServiceSecurityContext context;

  private SelfServiceOfficeReadPlatformServiceImpl service;

  private static final Long OFFICE_ID = 1L;
  private static final String HIERARCHY = ".";

  @BeforeEach
  void setUp() {
    ThreadLocalContextUtil.reset();
    service = new SelfServiceOfficeReadPlatformServiceImpl(jdbcTemplate, context);
  }

  @AfterEach
  void tearDown() {
    ThreadLocalContextUtil.reset();
  }

  private void mockAuthenticatedUser() {
    AppSelfServiceUser user = mock(AppSelfServiceUser.class);
    Office office = mock(Office.class);
    when(office.getHierarchy()).thenReturn(HIERARCHY);
    when(user.getOffice()).thenReturn(office);
    when(context.authenticatedSelfServiceUser()).thenReturn(user);
  }

  private void mockOfficeExistsInHierarchy() {
    mockAuthenticatedUser();
    when(jdbcTemplate.queryForObject(
            eq("SELECT 1 FROM m_office o WHERE o.id = ? AND o.hierarchy LIKE ?"),
            eq(Integer.class),
            eq(OFFICE_ID),
            anyString()))
        .thenReturn(1);
  }

  private void mockOfficeNotInHierarchy() {
    mockAuthenticatedUser();
    when(jdbcTemplate.queryForObject(
            eq("SELECT 1 FROM m_office o WHERE o.id = ? AND o.hierarchy LIKE ?"),
            eq(Integer.class),
            eq(OFFICE_ID),
            anyString()))
        .thenThrow(new EmptyResultDataAccessException(1));
  }

  @SuppressWarnings("unchecked")
  private void mockTableAvailability(final boolean available) {
    when(jdbcTemplate.execute(any(ConnectionCallback.class))).thenReturn(available);
  }

  @SuppressWarnings("unchecked")
  private void mockCoreOfficeQuery() throws SQLException {
    ResultSet coreRs = mock(ResultSet.class);
    when(coreRs.getLong("id")).thenReturn(OFFICE_ID);
    when(coreRs.getString("name")).thenReturn("Reforma Branch");
    when(coreRs.getString("external_id")).thenReturn("HO-001");
    when(coreRs.getDate("opening_date")).thenReturn(Date.valueOf(LocalDate.of(2009, 1, 1)));
    when(coreRs.getLong("parent_id")).thenReturn(1L);
    when(coreRs.wasNull()).thenReturn(false);
    when(coreRs.getString("parent_name")).thenReturn("Head Office");

    when(jdbcTemplate.queryForObject(
            contains("o.opening_date"), any(RowMapper.class), eq(OFFICE_ID), anyString()))
        .thenAnswer(
            invocation -> {
              RowMapper<?> mapper = invocation.getArgument(1);
              return mapper.mapRow(coreRs, 0);
            });
  }

  @Test
  void retrieveOfficeDetails_fullProfile_returnsAllSections() throws SQLException {
    mockAuthenticatedUser();
    mockCoreOfficeQuery();
    mockTableAvailability(true);

    SelfOfficeAddressData addr =
        SelfOfficeAddressData.instance(
            "Av. Reforma 505",
            "Floor 12",
            "Suite 1200",
            "Torre Mayor",
            "Cuauhtemoc",
            "Cuauhtemoc",
            "06500",
            "Mexico City",
            "CDMX",
            "Mexico",
            "Branch",
            new BigDecimal("19.4326077"),
            new BigDecimal("-99.1332080"));
    when(jdbcTemplate.query(
            contains("a.state_province_id"), any(RowMapper.class), eq(OFFICE_ID), anyString()))
        .thenReturn(List.of(addr));

    OfficeGeolocationData geo =
        OfficeGeolocationData.instance(
            new BigDecimal("19.4326077"),
            new BigDecimal("-99.1332080"),
            OfficeGeolocationData.SOURCE_OFFICE_GEOLOCATION);
    when(jdbcTemplate.queryForObject(
            contains("m_selfservice_office_geolocation"),
            any(RowMapper.class),
            eq(OFFICE_ID),
            anyString()))
        .thenReturn(geo);

    SelfOfficeWorkingHoursDayData monday =
        SelfOfficeWorkingHoursDayData.instance("MONDAY", true, "09:00", "17:00");
    when(jdbcTemplate.query(
            contains("m_selfservice_office_working_hours"),
            any(RowMapper.class),
            eq(OFFICE_ID),
            anyString()))
        .thenReturn(List.of(monday));

    OfficeServiceData svc =
        OfficeServiceData.instance(1L, "Account Opening", "SVC-001", "Mon-Fri 09:00-17:00");
    when(jdbcTemplate.query(
            contains("m_selfservice_office_service"),
            any(RowMapper.class),
            eq(OFFICE_ID),
            anyString()))
        .thenReturn(List.of(svc));

    OfficeDetailsData result = service.retrieveOfficeDetails(OFFICE_ID);

    assertNotNull(result);
    assertEquals(OFFICE_ID, result.getId());
    assertEquals("Reforma Branch", result.getName());
    assertEquals("HO-001", result.getExternalId());
    assertEquals("2009-01-01", result.getOpeningDate());
    assertEquals(1L, result.getParentId());
    assertEquals("Head Office", result.getParentName());
    assertNotNull(result.getAddress());
    assertEquals("CDMX", result.getAddress().getState());
    assertNotNull(result.getGeolocation());
    assertEquals(
        OfficeGeolocationData.SOURCE_OFFICE_GEOLOCATION, result.getGeolocation().getSource());
    assertNotNull(result.getSchedule());
    assertEquals(1, result.getSchedule().getDays().size());
    assertNotNull(result.getServices());
    assertEquals(1, result.getServices().size());
  }

  @Test
  void retrieveOfficeDetails_withFieldsFilter_populatesOnlyRequestedSections() throws SQLException {
    mockAuthenticatedUser();
    mockCoreOfficeQuery();
    mockTableAvailability(true);

    SelfOfficeWorkingHoursDayData monday =
        SelfOfficeWorkingHoursDayData.instance("MONDAY", true, "09:00", "17:00");
    when(jdbcTemplate.query(
            contains("m_selfservice_office_working_hours"),
            any(RowMapper.class),
            eq(OFFICE_ID),
            anyString()))
        .thenReturn(List.of(monday));
    when(jdbcTemplate.query(
            contains("m_selfservice_office_service"),
            any(RowMapper.class),
            eq(OFFICE_ID),
            anyString()))
        .thenReturn(List.of());

    OfficeDetailsData result =
        service.retrieveOfficeDetails(OFFICE_ID, Set.of("schedule", "services"));

    assertNotNull(result);
    assertEquals("Reforma Branch", result.getName());
    assertNull(result.getAddress());
    assertNull(result.getGeolocation());
    assertNotNull(result.getSchedule());
    assertEquals(1, result.getSchedule().getDays().size());
    assertNotNull(result.getServices());
    assertTrue(result.getServices().isEmpty());
  }

  @Test
  void retrieveOfficeDetails_unconfiguredSections_returnsNonNullEmptyObjects() throws SQLException {
    mockAuthenticatedUser();
    mockCoreOfficeQuery();
    mockTableAvailability(false);

    when(jdbcTemplate.queryForObject(
            contains("m_selfservice_office_geolocation"),
            any(RowMapper.class),
            eq(OFFICE_ID),
            anyString()))
        .thenThrow(new EmptyResultDataAccessException(1));
    when(jdbcTemplate.query(
            contains("m_selfservice_office_service"),
            any(RowMapper.class),
            eq(OFFICE_ID),
            anyString()))
        .thenReturn(List.of());

    OfficeDetailsData result = service.retrieveOfficeDetails(OFFICE_ID);

    assertNotNull(result.getAddress());
    assertNull(result.getAddress().getStreetAndNumber());
    assertNotNull(result.getGeolocation());
    assertNull(result.getGeolocation().getLatitude());
    assertNotNull(result.getSchedule());
    assertEquals(OFFICE_ID, result.getSchedule().getOfficeId());
    assertTrue(result.getSchedule().getDays().isEmpty());
    assertNotNull(result.getServices());
    assertTrue(result.getServices().isEmpty());
  }

  @Test
  void retrieveOfficeDetails_notInHierarchy_throws() {
    mockAuthenticatedUser();
    when(jdbcTemplate.queryForObject(
            contains("o.opening_date"), any(RowMapper.class), eq(OFFICE_ID), anyString()))
        .thenThrow(new EmptyResultDataAccessException(1));

    assertThrows(OfficeNotFoundException.class, () -> service.retrieveOfficeDetails(OFFICE_ID));
  }

  @Test
  void retrieveOfficeServices_existsInHierarchy_returnsList() {
    mockOfficeExistsInHierarchy();
    List<OfficeServiceData> expected =
        List.of(OfficeServiceData.instance(1L, "Loans", "SVC-001", "Mon-Fri 09:00-17:00"));
    when(jdbcTemplate.query(anyString(), any(RowMapper.class), eq(OFFICE_ID), anyString()))
        .thenReturn(expected);

    Collection<OfficeServiceData> result = service.retrieveOfficeServices(OFFICE_ID);

    assertNotNull(result);
    assertEquals(1, result.size());
  }

  @Test
  void retrieveOfficeServices_notInHierarchy_throws() {
    mockOfficeNotInHierarchy();

    assertThrows(OfficeNotFoundException.class, () -> service.retrieveOfficeServices(OFFICE_ID));
  }

  @Test
  void retrieveOfficeGeolocation_primaryExists_returnsOfficeGeolocationSource() {
    mockOfficeExistsInHierarchy();
    OfficeGeolocationData expected =
        OfficeGeolocationData.instance(
            new BigDecimal("19.4326077"),
            new BigDecimal("-99.1332080"),
            OfficeGeolocationData.SOURCE_OFFICE_GEOLOCATION);
    when(jdbcTemplate.queryForObject(
            contains("m_selfservice_office_geolocation"),
            any(RowMapper.class),
            eq(OFFICE_ID),
            anyString()))
        .thenReturn(expected);

    OfficeGeolocationData result = service.retrieveOfficeGeolocation(OFFICE_ID);

    assertNotNull(result);
    assertEquals(new BigDecimal("19.4326077"), result.getLatitude());
    assertEquals(OfficeGeolocationData.SOURCE_OFFICE_GEOLOCATION, result.getSource());
  }

  @Test
  void retrieveOfficeGeolocation_primaryMissing_fallsBackToOfficeAddress() {
    mockOfficeExistsInHierarchy();
    mockTableAvailability(true);
    when(jdbcTemplate.queryForObject(
            contains("m_selfservice_office_geolocation"),
            any(RowMapper.class),
            eq(OFFICE_ID),
            anyString()))
        .thenThrow(new EmptyResultDataAccessException(1));
    OfficeGeolocationData fallback =
        OfficeGeolocationData.instance(
            new BigDecimal("20.6596988"),
            new BigDecimal("-103.3496092"),
            OfficeGeolocationData.SOURCE_OFFICE_ADDRESS);
    when(jdbcTemplate.query(
            contains("m_office_address"), any(RowMapper.class), eq(OFFICE_ID), anyString()))
        .thenReturn(List.of(fallback));

    OfficeGeolocationData result = service.retrieveOfficeGeolocation(OFFICE_ID);

    assertNotNull(result);
    assertEquals(new BigDecimal("20.6596988"), result.getLatitude());
    assertEquals(OfficeGeolocationData.SOURCE_OFFICE_ADDRESS, result.getSource());
  }

  @Test
  void retrieveOfficeGeolocation_noDataAnywhere_returnsNull() {
    mockOfficeExistsInHierarchy();
    mockTableAvailability(true);
    when(jdbcTemplate.queryForObject(
            contains("m_selfservice_office_geolocation"),
            any(RowMapper.class),
            eq(OFFICE_ID),
            anyString()))
        .thenThrow(new EmptyResultDataAccessException(1));
    when(jdbcTemplate.query(
            contains("m_office_address"), any(RowMapper.class), eq(OFFICE_ID), anyString()))
        .thenReturn(List.of());

    OfficeGeolocationData result = service.retrieveOfficeGeolocation(OFFICE_ID);

    assertNull(result);
  }

  @Test
  void retrieveOfficeGeolocation_notInHierarchy_throws() {
    mockOfficeNotInHierarchy();

    assertThrows(OfficeNotFoundException.class, () -> service.retrieveOfficeGeolocation(OFFICE_ID));
  }

  @Test
  void retrieveOfficeAddress_usesStateProvinceIdJoinAndMapsAllFields() throws SQLException {
    mockOfficeExistsInHierarchy();
    mockTableAvailability(true);

    ResultSet rs = mock(ResultSet.class);
    when(rs.getString("street")).thenReturn("Av. Paseo de la Reforma 505");
    when(rs.getString("address_line_1")).thenReturn("Floor 12");
    when(rs.getString("address_line_2")).thenReturn("Suite 1200");
    when(rs.getString("address_line_3")).thenReturn("Torre Mayor");
    when(rs.getString("town_village")).thenReturn("Cuauhtemoc");
    when(rs.getString("county_district")).thenReturn("Cuauhtemoc District");
    when(rs.getString("postal_code")).thenReturn("06500");
    when(rs.getString("city")).thenReturn("Mexico City");
    when(rs.getString("state_province")).thenReturn("CDMX");
    when(rs.getString("country_name")).thenReturn("Mexico");
    when(rs.getString("address_type")).thenReturn("Branch");
    when(rs.getBigDecimal("latitude")).thenReturn(new BigDecimal("19.4326077"));
    when(rs.getBigDecimal("longitude")).thenReturn(new BigDecimal("-99.1332080"));

    when(jdbcTemplate.query(
            argThat(
                (String sql) ->
                    sql.contains("a.state_province_id = sp.id")
                        && !sql.contains("a.state_province,")
                        && sql.contains("a.country_id = ct.id")
                        && sql.contains("oa.address_type_id = at.id")),
            any(RowMapper.class),
            eq(OFFICE_ID),
            anyString()))
        .thenAnswer(
            invocation -> {
              RowMapper<SelfOfficeAddressData> mapper = invocation.getArgument(1);
              return List.of(mapper.mapRow(rs, 0));
            });

    SelfOfficeAddressData result = service.retrieveOfficeAddress(OFFICE_ID);

    assertNotNull(result);
    assertEquals("Av. Paseo de la Reforma 505", result.getStreetAndNumber());
    assertEquals("Floor 12", result.getAddressLine1());
    assertEquals("Suite 1200", result.getAddressLine2());
    assertEquals("Torre Mayor", result.getAddressLine3());
    assertEquals("Cuauhtemoc", result.getTownVillage());
    assertEquals("Cuauhtemoc District", result.getCountyDistrict());
    assertEquals("06500", result.getPostalCode());
    assertEquals("Mexico City", result.getMunicipality());
    assertEquals("CDMX", result.getState());
    assertEquals("Mexico", result.getCountry());
    assertEquals("Branch", result.getAddressType());
    assertEquals(new BigDecimal("19.4326077"), result.getLatitude());
    assertEquals(new BigDecimal("-99.1332080"), result.getLongitude());
  }

  @Test
  void retrieveOfficeAddress_tableUnavailable_returnsNull() {
    mockOfficeExistsInHierarchy();
    mockTableAvailability(false);

    SelfOfficeAddressData result = service.retrieveOfficeAddress(OFFICE_ID);

    assertNull(result);
  }

  @Test
  void retrieveOfficeAddress_notInHierarchy_throws() {
    mockOfficeNotInHierarchy();

    assertThrows(OfficeNotFoundException.class, () -> service.retrieveOfficeAddress(OFFICE_ID));
  }

  @Test
  void retrieveOfficeAddresses_bulkUsesStateProvinceIdJoin() {
    mockAuthenticatedUser();
    mockTableAvailability(true);

    Map<Long, SelfOfficeAddressData> result = service.retrieveOfficeAddresses(List.of(1L, 2L));

    assertNotNull(result);
    verify(jdbcTemplate)
        .query(
            argThat(
                (String sql) ->
                    sql.contains("a.state_province_id = sp.id")
                        && sql.contains("oa.office_id IN (?, ?)")),
            any(RowCallbackHandler.class),
            eq(1L),
            eq(2L),
            anyString());
  }

  @Test
  void retrieveOfficeSchedule_mapsOrderedDaysAndFormatsIsoTime() throws SQLException {
    mockOfficeExistsInHierarchy();
    mockTableAvailability(true);

    ResultSet monRs = mock(ResultSet.class);
    when(monRs.getString("weekday")).thenReturn("MONDAY");
    when(monRs.getBoolean("enabled")).thenReturn(true);
    when(monRs.getTime("opening_time")).thenReturn(Time.valueOf(LocalTime.of(9, 0)));
    when(monRs.getTime("closing_time")).thenReturn(Time.valueOf(LocalTime.of(17, 0)));

    ResultSet sunRs = mock(ResultSet.class);
    when(sunRs.getString("weekday")).thenReturn("SUNDAY");
    when(sunRs.getBoolean("enabled")).thenReturn(false);
    when(sunRs.getTime("opening_time")).thenReturn(null);
    when(sunRs.getTime("closing_time")).thenReturn(null);

    when(jdbcTemplate.query(
            contains("m_selfservice_office_working_hours"),
            any(RowMapper.class),
            eq(OFFICE_ID),
            anyString()))
        .thenAnswer(
            invocation -> {
              RowMapper<SelfOfficeWorkingHoursDayData> mapper = invocation.getArgument(1);
              return List.of(mapper.mapRow(monRs, 0), mapper.mapRow(sunRs, 1));
            });

    SelfOfficeWorkingHoursData schedule = service.retrieveOfficeSchedule(OFFICE_ID);

    assertNotNull(schedule);
    assertEquals(OFFICE_ID, schedule.getOfficeId());
    List<SelfOfficeWorkingHoursDayData> days = List.copyOf(schedule.getDays());
    assertEquals(2, days.size());
    assertEquals("MONDAY", days.get(0).getWeekday());
    assertTrue(days.get(0).getEnabled());
    assertEquals("09:00", days.get(0).getOpeningTime());
    assertEquals("17:00", days.get(0).getClosingTime());
    assertEquals("SUNDAY", days.get(1).getWeekday());
    assertFalse(days.get(1).getEnabled());
    assertNull(days.get(1).getOpeningTime());
    assertNull(days.get(1).getClosingTime());
  }

  @Test
  void retrieveOfficeSchedule_unconfiguredOrMissingTable_returnsEmptyDays() {
    mockOfficeExistsInHierarchy();
    mockTableAvailability(false);

    SelfOfficeWorkingHoursData schedule = service.retrieveOfficeSchedule(OFFICE_ID);

    assertNotNull(schedule);
    assertEquals(OFFICE_ID, schedule.getOfficeId());
    assertTrue(schedule.getDays().isEmpty());
  }

  @Test
  void retrieveOfficeSchedule_notInHierarchy_throws() {
    mockOfficeNotInHierarchy();

    assertThrows(OfficeNotFoundException.class, () -> service.retrieveOfficeSchedule(OFFICE_ID));
  }

  @Test
  @SuppressWarnings("unchecked")
  void isOfficeAddressTableAvailable_cachedPerTenant() throws SQLException {
    FineractPlatformTenant tenantA = mock(FineractPlatformTenant.class);
    when(tenantA.getTenantIdentifier()).thenReturn("tenant_a");
    FineractPlatformTenant tenantB = mock(FineractPlatformTenant.class);
    when(tenantB.getTenantIdentifier()).thenReturn("tenant_b");

    Connection conn = mock(Connection.class);
    DatabaseMetaData metaData = mock(DatabaseMetaData.class);
    ResultSet rsFound = mock(ResultSet.class);
    ResultSet rsNotFound = mock(ResultSet.class);
    when(conn.getMetaData()).thenReturn(metaData);
    when(conn.getCatalog()).thenReturn("fineract_db");
    when(rsFound.next()).thenReturn(true);
    when(rsNotFound.next()).thenReturn(false);

    when(jdbcTemplate.execute(any(ConnectionCallback.class)))
        .thenAnswer(
            invocation -> {
              ConnectionCallback<Boolean> cb = invocation.getArgument(0);
              return cb.doInConnection(conn);
            });

    // Tenant A: table exists
    when(metaData.getTables("fineract_db", null, "m_office_address", null)).thenReturn(rsFound);
    ThreadLocalContextUtil.setTenant(tenantA);
    assertTrue(service.isOfficeAddressTableAvailable());
    // Second call for Tenant A hits cache
    assertTrue(service.isOfficeAddressTableAvailable());

    // Tenant B: table does not exist
    when(metaData.getTables("fineract_db", null, "m_office_address", null)).thenReturn(rsNotFound);
    when(metaData.getTables("fineract_db", null, "M_OFFICE_ADDRESS", null)).thenReturn(rsNotFound);
    ThreadLocalContextUtil.setTenant(tenantB);
    assertFalse(service.isOfficeAddressTableAvailable());

    // Only 2 JDBC metadata checks total (1 per tenant), not 3
    verify(jdbcTemplate, times(2)).execute(any(ConnectionCallback.class));
  void retrieveOfficeAddresses_singleRow_returnsAddressData() throws Exception {
    mockAuthenticatedUser();
    when(jdbcTemplate.execute(any(ConnectionCallback.class))).thenReturn(true);

    ResultSet resultSet = mock(ResultSet.class);
    when(resultSet.getLong("office_id")).thenReturn(OFFICE_ID);
    when(resultSet.getString("street")).thenReturn("Main Street");
    when(resultSet.getString("postal_code")).thenReturn("10001");
    when(resultSet.getString("city")).thenReturn("New York");
    when(resultSet.getString("state_province")).thenReturn("NY");
    when(resultSet.getString("country_name")).thenReturn("USA");

    doAnswer(
            invocation -> {
              RowCallbackHandler callback = invocation.getArgument(1);
              callback.processRow(resultSet);
              return null;
            })
        .when(jdbcTemplate)
        .query(anyString(), any(RowCallbackHandler.class), any(Object[].class));

    Map<Long, SelfOfficeAddressData> result = service.retrieveOfficeAddresses(List.of(OFFICE_ID));

    assertEquals("NY", result.get(OFFICE_ID).getState());
    assertEquals("USA", result.get(OFFICE_ID).getCountry());
  }

  @Test
  void retrieveOfficeSchedule_outsideHierarchy_throws() {
    mockOfficeNotInHierarchy();

    assertThrows(OfficeNotFoundException.class, () -> service.retrieveOfficeSchedule(OFFICE_ID));
  }

  @Test
  void retrieveOfficeGeolocation_withoutOfficePinUsesActiveAddress() {
    mockOfficeExistsInHierarchy();
    when(jdbcTemplate.execute(any(ConnectionCallback.class))).thenReturn(true);
    when(jdbcTemplate.queryForObject(
            contains("FROM m_selfservice_office_geolocation"),
            any(RowMapper.class),
            eq(OFFICE_ID),
            anyString()))
        .thenThrow(new EmptyResultDataAccessException(1));
    BigDecimal latitude = new BigDecimal("19.43");
    BigDecimal longitude = new BigDecimal("-99.13");
    when(jdbcTemplate.queryForObject(
            contains("FROM m_office_address"), any(RowMapper.class), eq(OFFICE_ID), anyString()))
        .thenReturn(
            new SelfOfficeAddressData(
                null, null, null, null, null, null, null, null, null, null, null, latitude,
                longitude));

    OfficeGeolocationData result = service.retrieveOfficeGeolocation(OFFICE_ID);

    assertEquals(latitude, result.getLatitude());
    assertEquals(longitude, result.getLongitude());
    assertEquals(OfficeGeolocationData.Source.OFFICE_ADDRESS, result.getSource());
  }

  @Test
  void retrieveOfficeGeolocations_singleRow_returnsGeolocationData() throws Exception {
    mockAuthenticatedUser();

    ResultSet resultSet = mock(ResultSet.class);
    when(resultSet.getLong("office_id")).thenReturn(OFFICE_ID);
    when(resultSet.getBigDecimal("latitude")).thenReturn(new BigDecimal("19.4326077"));
    when(resultSet.getBigDecimal("longitude")).thenReturn(new BigDecimal("-99.1332080"));

    doAnswer(
            invocation -> {
              RowCallbackHandler callback = invocation.getArgument(1);
              callback.processRow(resultSet);
              return null;
            })
        .when(jdbcTemplate)
        .query(anyString(), any(RowCallbackHandler.class), any(Object[].class));

    Map<Long, OfficeGeolocationData> result =
        service.retrieveOfficeGeolocations(List.of(OFFICE_ID));

    assertNotNull(result.get(OFFICE_ID));
    assertEquals(new BigDecimal("19.4326077"), result.get(OFFICE_ID).getLatitude());
    assertEquals(new BigDecimal("-99.1332080"), result.get(OFFICE_ID).getLongitude());
  }

  @Test
  void retrieveOfficeFullNames_usesTheAuthenticatedOfficeHierarchy() throws Exception {
    mockAuthenticatedUser();
    when(jdbcTemplate.execute(any(ConnectionCallback.class))).thenReturn(true);
    ResultSet row = mock(ResultSet.class);
    when(row.getLong("office_id")).thenReturn(OFFICE_ID);
    when(row.getString("full_name")).thenReturn("Oficina de Servicios Administrativos");
    doAnswer(
            invocation -> {
              invocation.<RowCallbackHandler>getArgument(1).processRow(row);
              return null;
            })
        .when(jdbcTemplate)
        .query(
            contains("WHERE o.hierarchy LIKE ? AND p.office_id IN (?)"),
            any(RowCallbackHandler.class),
            eq(HIERARCHY + "%"),
            eq(OFFICE_ID));

    assertEquals(
        Map.of(OFFICE_ID, "Oficina de Servicios Administrativos"),
        service.retrieveOfficeFullNames(List.of(OFFICE_ID)));
  }

  @Test
  void officeAddressAvailabilityIsTenantSpecificAndRetriesAfterMissingTable() {
    FineractPlatformTenant migratedTenant = mock(FineractPlatformTenant.class);
    when(migratedTenant.getTenantIdentifier()).thenReturn("migrated");
    FineractPlatformTenant otherTenant = mock(FineractPlatformTenant.class);
    when(otherTenant.getTenantIdentifier()).thenReturn("other");
    when(jdbcTemplate.execute(any(ConnectionCallback.class))).thenReturn(false, true, false);

    try {
      ThreadLocalContextUtil.setTenant(migratedTenant);
      assertFalse(service.isOfficeAddressTableAvailable());
      assertTrue(service.isOfficeAddressTableAvailable());

      ThreadLocalContextUtil.setTenant(otherTenant);
      assertFalse(service.isOfficeAddressTableAvailable());

      ThreadLocalContextUtil.setTenant(migratedTenant);
      assertTrue(service.isOfficeAddressTableAvailable());
    } finally {
      ThreadLocalContextUtil.clearTenant();
    }

    verify(jdbcTemplate, times(3)).execute(any(ConnectionCallback.class));
  }
}
