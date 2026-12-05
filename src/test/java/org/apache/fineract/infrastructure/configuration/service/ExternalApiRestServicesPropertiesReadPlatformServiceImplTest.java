/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.infrastructure.configuration.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.fineract.infrastructure.configuration.data.NationalIdCredentialsData;
import org.apache.fineract.infrastructure.configuration.data.NotificationCredentialsData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;

@ExtendWith(MockitoExtension.class)
class ExternalApiRestServicesPropertiesReadPlatformServiceImplTest {

  @Mock private JdbcTemplate jdbcTemplate;

  private ExternalApiRestServicesPropertiesReadPlatformServiceImpl service;

  private record PropertyRow(String name, String stringValue, boolean booleanValue) {
    static PropertyRow ofString(String name, String value) {
      return new PropertyRow(name, value, false);
    }

    static PropertyRow ofBoolean(String name, boolean value) {
      return new PropertyRow(name, Boolean.toString(value), value);
    }
  }

  @BeforeEach
  void setUp() {
    service = new ExternalApiRestServicesPropertiesReadPlatformServiceImpl(jdbcTemplate);
  }

  private ResultSet mockResultSet(List<PropertyRow> rows) throws SQLException {
    ResultSet rs = mock(ResultSet.class);
    AtomicInteger index = new AtomicInteger(-1);
    when(rs.next()).thenAnswer(invocation -> index.incrementAndGet() < rows.size());
    lenient().when(rs.getString("name")).thenAnswer(invocation -> rows.get(index.get()).name());
    lenient()
        .when(rs.getString("value"))
        .thenAnswer(invocation -> rows.get(index.get()).stringValue());
    lenient()
        .when(rs.getBoolean("value"))
        .thenAnswer(invocation -> rows.get(index.get()).booleanValue());
    return rs;
  }

  private <T> void stubQueryWithResultSet(ResultSet rs) {
    when(jdbcTemplate.query(
            anyString(), ArgumentMatchers.<ResultSetExtractor<T>>any(), any(Object[].class)))
        .thenAnswer(
            invocation -> {
              ResultSetExtractor<T> extractor = invocation.getArgument(1);
              return extractor.extractData(rs);
            });
  }

  private List<PropertyRow> allNationalIdRows() {
    return List.of(
        PropertyRow.ofString(
            ExternalApiRestServicesConstants.NATIONAL_ID_HOST, "https://id.example.com"),
        PropertyRow.ofString(ExternalApiRestServicesConstants.NATIONAL_ID_HEADER, "X-Api-Key"),
        PropertyRow.ofString(
            ExternalApiRestServicesConstants.NATIONAL_ID_HEADER_VALUE, "secret-key"),
        PropertyRow.ofString(ExternalApiRestServicesConstants.NATIONAL_ID_HTTP_METHOD, "GET"),
        PropertyRow.ofString(
            ExternalApiRestServicesConstants.NATIONAL_ID_PARAMETER_NAME, "nationalId"),
        PropertyRow.ofBoolean(ExternalApiRestServicesConstants.NATIONAL_ID_IS_ENABLED, true));
  }

  private List<PropertyRow> allNotificationRows() {
    return List.of(
        PropertyRow.ofString(
            ExternalApiRestServicesConstants.NOTIFICATION_HOST, "https://notify.example.com"),
        PropertyRow.ofString(ExternalApiRestServicesConstants.NOTIFICATION_HEADER, "Authorization"),
        PropertyRow.ofString(
            ExternalApiRestServicesConstants.NOTIFICATION_HEADER_VALUE, "Bearer token"),
        PropertyRow.ofString(ExternalApiRestServicesConstants.NOTIFICATION_HTTP_METHOD, "POST"),
        PropertyRow.ofBoolean(ExternalApiRestServicesConstants.NOTIFICATION_IS_EMAIL, true),
        PropertyRow.ofBoolean(ExternalApiRestServicesConstants.NOTIFICATION_IS_SMS, true),
        PropertyRow.ofBoolean(ExternalApiRestServicesConstants.NOTIFICATION_IS_IN_APP, true),
        PropertyRow.ofBoolean(ExternalApiRestServicesConstants.NOTIFICATION_IS_WHATSAPP, true),
        PropertyRow.ofBoolean(ExternalApiRestServicesConstants.NOTIFICATION_IS_ENABLED, true));
  }

  // ---- National ID extractor tests ----

  @Test
  void getNationalIdCredentials_extractsAllProperties() throws SQLException {
    stubQueryWithResultSet(mockResultSet(allNationalIdRows()));

    NationalIdCredentialsData result = service.getNationalIdCredentials();

    assertNotNull(result);
    assertEquals("https://id.example.com", result.getHost());
    assertEquals("X-Api-Key", result.getHeader());
    assertEquals("secret-key", result.getHeaderValue());
    assertEquals("GET", result.getHttpMethod());
    assertEquals("nationalId", result.getParameterName());
    assertTrue(result.isEnabled());
  }

  @Test
  void getNationalIdCredentials_missingIsEnabled_defaultsToFalse() throws SQLException {
    List<PropertyRow> rows =
        allNationalIdRows().stream()
            .filter(
                row -> !ExternalApiRestServicesConstants.NATIONAL_ID_IS_ENABLED.equals(row.name()))
            .toList();
    stubQueryWithResultSet(mockResultSet(rows));

    NationalIdCredentialsData result = service.getNationalIdCredentials();

    assertNotNull(result);
    assertEquals("https://id.example.com", result.getHost());
    assertFalse(result.isEnabled());
  }

  @Test
  void getNationalIdCredentials_nullPropertyName_skipsRowSafely() throws SQLException {
    List<PropertyRow> rows =
        List.of(
            PropertyRow.ofString(null, "ignored"),
            PropertyRow.ofString(
                ExternalApiRestServicesConstants.NATIONAL_ID_HOST, "https://id.example.com"),
            PropertyRow.ofBoolean(ExternalApiRestServicesConstants.NATIONAL_ID_IS_ENABLED, true));
    stubQueryWithResultSet(mockResultSet(rows));

    NationalIdCredentialsData result = service.getNationalIdCredentials();

    assertNotNull(result);
    assertEquals("https://id.example.com", result.getHost());
    assertTrue(result.isEnabled());
  }

  // ---- Notification extractor tests ----

  @Test
  void getNotificationCredentials_extractsAllPropertiesIncludingIsInApp() throws SQLException {
    assertEquals("isInApp", ExternalApiRestServicesConstants.NOTIFICATION_IS_IN_APP);
    assertEquals("isEnabled", ExternalApiRestServicesConstants.NOTIFICATION_IS_ENABLED);
    stubQueryWithResultSet(mockResultSet(allNotificationRows()));

    NotificationCredentialsData result = service.getNotificationCredentials();

    assertNotNull(result);
    assertEquals("https://notify.example.com", result.getHost());
    assertEquals("Authorization", result.getHeader());
    assertEquals("Bearer token", result.getHeaderValue());
    assertEquals("POST", result.getHttpMethod());
    assertTrue(result.isEmail());
    assertTrue(result.isSms());
    assertTrue(result.isInApp());
    assertTrue(result.isWhatsapp());
    assertTrue(result.isEnabled());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        ExternalApiRestServicesConstants.NOTIFICATION_IS_ENABLED,
        ExternalApiRestServicesConstants.NOTIFICATION_IS_EMAIL,
        ExternalApiRestServicesConstants.NOTIFICATION_IS_SMS,
        ExternalApiRestServicesConstants.NOTIFICATION_IS_WHATSAPP,
        ExternalApiRestServicesConstants.NOTIFICATION_IS_IN_APP
      })
  void getNotificationCredentials_missingBooleanProperty_defaultsToFalse(String missingProperty)
      throws SQLException {
    List<PropertyRow> rows =
        allNotificationRows().stream().filter(row -> !missingProperty.equals(row.name())).toList();
    stubQueryWithResultSet(mockResultSet(rows));

    NotificationCredentialsData result = service.getNotificationCredentials();

    assertNotNull(result);
    assertEquals(
        !ExternalApiRestServicesConstants.NOTIFICATION_IS_ENABLED.equals(missingProperty),
        result.isEnabled());
    assertEquals(
        !ExternalApiRestServicesConstants.NOTIFICATION_IS_EMAIL.equals(missingProperty),
        result.isEmail());
    assertEquals(
        !ExternalApiRestServicesConstants.NOTIFICATION_IS_SMS.equals(missingProperty),
        result.isSms());
    assertEquals(
        !ExternalApiRestServicesConstants.NOTIFICATION_IS_WHATSAPP.equals(missingProperty),
        result.isWhatsapp());
    assertEquals(
        !ExternalApiRestServicesConstants.NOTIFICATION_IS_IN_APP.equals(missingProperty),
        result.isInApp());
  }

  @Test
  void getNotificationCredentials_nullPropertyName_skipsRowSafely() throws SQLException {
    List<PropertyRow> rows =
        List.of(
            PropertyRow.ofString(null, "ignored"),
            PropertyRow.ofString(
                ExternalApiRestServicesConstants.NOTIFICATION_HOST, "https://notify.example.com"),
            PropertyRow.ofBoolean(ExternalApiRestServicesConstants.NOTIFICATION_IS_IN_APP, true),
            PropertyRow.ofBoolean(ExternalApiRestServicesConstants.NOTIFICATION_IS_ENABLED, true));
    stubQueryWithResultSet(mockResultSet(rows));

    NotificationCredentialsData result = service.getNotificationCredentials();

    assertNotNull(result);
    assertEquals("https://notify.example.com", result.getHost());
    assertTrue(result.isInApp());
    assertTrue(result.isEnabled());
    assertFalse(result.isEmail());
    assertFalse(result.isSms());
    assertFalse(result.isWhatsapp());
  }
}
