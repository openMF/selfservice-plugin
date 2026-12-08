/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.fineract.organisation.office.domain.Office;
import org.apache.fineract.selfservice.office.data.NearestOfficeData;
import org.apache.fineract.selfservice.office.data.NearestOfficeSearch;
import org.apache.fineract.selfservice.office.data.NearestOfficeSearch.Section;
import org.apache.fineract.selfservice.office.data.OfficeGeolocationData;
import org.apache.fineract.selfservice.office.data.SelfOfficeAddressData;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;

@ExtendWith(MockitoExtension.class)
class SelfServiceOfficeNearestSearchTest {

  private static final double LAT = 19.4;
  private static final double LNG = -99.1;
  // 2026-12-07 is a Monday.
  private static final LocalDateTime MONDAY_10_AM = LocalDateTime.parse("2026-12-07T10:00");

  @Mock private JdbcTemplate jdbcTemplate;
  @Mock private PlatformSelfServiceSecurityContext context;

  private SelfServiceOfficeReadPlatformServiceImpl service;
  private final List<Map<String, Object>> candidates = new ArrayList<>();
  private final List<Map<String, Object>> scheduleRows = new ArrayList<>();

  @BeforeEach
  void setUp() {
    service =
        new SelfServiceOfficeReadPlatformServiceImpl(jdbcTemplate, context, () -> MONDAY_10_AM);
    final AppSelfServiceUser user = mock(AppSelfServiceUser.class);
    final Office office = mock(Office.class);
    when(office.getHierarchy()).thenReturn(".1.");
    when(user.getOffice()).thenReturn(office);
    lenient().when(context.authenticatedSelfServiceUser()).thenReturn(user);
  }

  private static NearestOfficeSearch search(
      int limit, Double radiusKm, boolean openNow, String city, Set<Section> sections) {
    return new NearestOfficeSearch(
        LAT, LNG, limit, radiusKm, List.of(), openNow, null, null, city, null, sections);
  }

  /** An office north of the search point; 0.01° of latitude is about 1,112 m. */
  private void candidate(long id, double degreesNorth, boolean pinned) {
    final Map<String, Object> row = new HashMap<>();
    row.put("id", id);
    row.put("name", "Office " + id);
    row.put("external_id", "BR-" + id);
    row.put("parent_id", 1L);
    row.put("parent_name", "Head Office");
    final BigDecimal latitude = BigDecimal.valueOf(LAT + degreesNorth);
    final BigDecimal longitude = BigDecimal.valueOf(LNG);
    if (pinned) {
      row.put("pin_office_id", id);
      row.put("pin_latitude", latitude);
      row.put("pin_longitude", longitude);
    } else {
      row.put("address_latitude", latitude);
      row.put("address_longitude", longitude);
    }
    candidates.add(row);
  }

  private void hours(long officeId, String weekday, boolean enabled, String open, String close) {
    final Map<String, Object> row = new HashMap<>();
    row.put("office_id", officeId);
    row.put("weekday", weekday);
    row.put("enabled", enabled);
    row.put("opening_time", open == null ? null : LocalTime.parse(open));
    row.put("closing_time", close == null ? null : LocalTime.parse(close));
    scheduleRows.add(row);
  }

  /** A result-set row that answers column reads from a map. */
  private static ResultSet row(Map<String, Object> values) {
    return mock(
        ResultSet.class,
        invocation -> {
          final Object column =
              invocation.getArguments().length > 0 ? invocation.getArgument(0) : null;
          final Object value = values.get(column);
          return switch (invocation.getMethod().getName()) {
            case "getLong" -> value == null ? 0L : ((Number) value).longValue();
            case "getString" -> value == null ? null : value.toString();
            case "getBoolean" -> Boolean.TRUE.equals(value);
            case "getBigDecimal" -> (BigDecimal) value;
            case "getObject" -> value;
            default -> Mockito.RETURNS_DEFAULTS.answer(invocation);
          };
        });
  }

  /** Serves the candidate, schedule and service queries from the rows set up by each test. */
  @SuppressWarnings("unchecked")
  private void stubDatabase(boolean addressTable, boolean scheduleTable) {
    when(jdbcTemplate.execute(any(ConnectionCallback.class)))
        .thenAnswer(
            invocation -> {
              // Each table check runs getTables(); answer by asking which table is requested.
              final ConnectionCallback<Boolean> callback = invocation.getArgument(0);
              final java.sql.Connection connection = mock(java.sql.Connection.class);
              final java.sql.DatabaseMetaData metaData = mock(java.sql.DatabaseMetaData.class);
              when(connection.getMetaData()).thenReturn(metaData);
              when(metaData.getTables(any(), any(), any(), any()))
                  .thenAnswer(
                      tables -> {
                        final String table = tables.getArgument(2);
                        final boolean present =
                            table.equals("m_office_address") ? addressTable : scheduleTable;
                        final ResultSet rs = mock(ResultSet.class);
                        when(rs.next()).thenReturn(present, false);
                        lenient().when(rs.getString("TABLE_NAME")).thenReturn(table);
                        return rs;
                      });
              return callback.doInConnection(connection);
            });

    lenient()
        .when(
            jdbcTemplate.query(
                startsWith("SELECT o.id"), any(RowMapper.class), any(Object[].class)))
        .thenAnswer(
            invocation -> {
              final RowMapper<Object> mapper = invocation.getArgument(1);
              final List<Object> mapped = new ArrayList<>();
              for (Map<String, Object> candidate : candidates) {
                mapped.add(mapper.mapRow(row(candidate), 0));
              }
              return mapped;
            });

    lenient()
        .doAnswer(
            invocation -> {
              final RowCallbackHandler handler = invocation.getArgument(1);
              // The bind values are the hierarchy followed by the requested office ids.
              final Object[] args = (Object[]) invocation.getRawArguments()[2];
              final List<Object> requested = Arrays.asList(args).subList(1, args.length);
              for (Map<String, Object> schedule : scheduleRows) {
                if (requested.contains(schedule.get("office_id"))) {
                  handler.processRow(row(schedule));
                }
              }
              return null;
            })
        .when(jdbcTemplate)
        .query(
            contains("m_selfservice_office_working_hours"),
            any(RowCallbackHandler.class),
            any(Object[].class));
  }

  private static List<Long> ids(List<NearestOfficeData> offices) {
    return offices.stream().map(NearestOfficeData::id).toList();
  }

  @Test
  void ordersByDistanceThenId_appliesLimit_andKeepsCoordinateSource() {
    candidate(3, 0.02, true);
    candidate(4, 0.01, false);
    candidate(2, 0.01, true);
    stubDatabase(true, true);

    final List<NearestOfficeData> offices =
        service.retrieveNearestOffices(search(2, null, false, null, Set.of(Section.GEOLOCATION)));

    assertEquals(List.of(2L, 4L), ids(offices));
    assertEquals(1112, offices.get(0).distanceMeters());
    assertEquals(
        OfficeGeolocationData.Source.OFFICE_GEOLOCATION, offices.get(0).geolocation().getSource());
    assertEquals(
        OfficeGeolocationData.Source.OFFICE_ADDRESS, offices.get(1).geolocation().getSource());
    assertNull(offices.get(0).address());
    assertNull(offices.get(0).schedule());
    assertNull(offices.get(0).services());
    assertNull(offices.get(0).openNow());
  }

  @Test
  void radius_dropsOfficesBeyondTheExactDistance() {
    candidate(2, 0.01, true);
    candidate(3, 0.02, true);
    stubDatabase(true, true);

    final List<NearestOfficeData> offices =
        service.retrieveNearestOffices(search(5, 1.5, false, null, Set.of()));

    assertEquals(List.of(2L), ids(offices));
  }

  @Test
  void openNow_filtersBeforeTheLimit() {
    candidate(2, 0.01, true);
    candidate(3, 0.02, true);
    candidate(4, 0.03, true);
    hours(2, "MONDAY", false, null, null);
    hours(3, "MONDAY", true, "09:00", "17:00");
    hours(4, "MONDAY", true, "09:00", "17:00");
    stubDatabase(true, true);

    final List<NearestOfficeData> offices =
        service.retrieveNearestOffices(search(1, null, true, null, Set.of(Section.SCHEDULE)));

    assertEquals(List.of(3L), ids(offices));
    assertEquals(Boolean.TRUE, offices.get(0).openNow());
    assertEquals("09:00", offices.get(0).schedule().days().get(0).openingTime());
  }

  @Test
  void withoutSchedules_openNowIsUnknown_andOpenNowSearchFindsNothing() {
    candidate(2, 0.01, true);
    stubDatabase(true, false);

    assertNull(
        service.retrieveNearestOffices(search(5, null, false, null, Set.of())).get(0).openNow());
    assertTrue(service.retrieveNearestOffices(search(5, null, true, null, Set.of())).isEmpty());
  }

  @Test
  void requestedButMissingSections_areEmpty() {
    candidate(2, 0.01, true);
    stubDatabase(true, true);

    // The address and service reads find no rows: the mocked JdbcTemplate does nothing.
    final NearestOfficeData office =
        service
            .retrieveNearestOffices(search(5, null, false, null, EnumSet.allOf(Section.class)))
            .get(0);

    assertEquals(SelfOfficeAddressData.EMPTY, office.address());
    assertEquals(List.of(), office.schedule().days());
    assertEquals(List.of(), office.services());
  }

  @Test
  void cityFilterWithoutAddressTable_returnsNothingWithoutQuerying() {
    stubDatabase(false, true);

    assertTrue(service.retrieveNearestOffices(search(5, null, false, "CDMX", Set.of())).isEmpty());
    verify(jdbcTemplate, never())
        .query(startsWith("SELECT o.id"), any(RowMapper.class), any(Object[].class));
  }
}
