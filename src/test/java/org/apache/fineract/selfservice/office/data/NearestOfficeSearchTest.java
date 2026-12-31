/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.selfservice.office.data.NearestOfficeSearch.Section;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class NearestOfficeSearchTest {

  private static NearestOfficeSearch parse(String latitude, String longitude) {
    return NearestOfficeSearch.parse(
        latitude, longitude, null, null, null, null, null, null, null, null, null, 5);
  }

  private static List<String> errorParameters(Runnable call) {
    final PlatformApiDataValidationException exception =
        assertThrows(PlatformApiDataValidationException.class, call::run);
    return exception.getErrors().stream().map(ApiParameterError::getParameterName).toList();
  }

  @Test
  void minimalSearch_usesDefaults() {
    final NearestOfficeSearch search = parse(" 19.4326077 ", "-99.133208");

    assertEquals(19.4326077, search.latitude());
    assertEquals(-99.133208, search.longitude());
    assertEquals(NearestOfficeSearch.DEFAULT_LIMIT, search.limit());
    assertNull(search.radiusKm());
    assertEquals(List.of(), search.services());
    assertFalse(search.openNow());
    assertNull(search.name());
    assertEquals(Set.of(Section.values()), search.sections());
  }

  @Test
  void missingCoordinates_areReportedTogether() {
    assertEquals(List.of("latitude", "longitude"), errorParameters(() -> parse(null, " ")));
  }

  @ParameterizedTest
  @CsvSource({"90.0001,0,latitude", "-91,0,latitude", "0,180.5,longitude", "0,-181,longitude"})
  void outOfRangeCoordinates_areRejected(String latitude, String longitude, String parameter) {
    assertEquals(List.of(parameter), errorParameters(() -> parse(latitude, longitude)));
  }

  @ParameterizedTest
  @CsvSource({
    "90.000000000000000001,0,latitude",
    "-90.000000000000000001,0,latitude",
    "0,180.000000000000000001,longitude",
    "0,-180.000000000000000001,longitude",
    "0x1.0p0,0,latitude"
  })
  void coordinatesOutsideDecimalBoundsOrNotDecimal_areRejected(
      String latitude, String longitude, String parameter) {
    assertEquals(List.of(parameter), errorParameters(() -> parse(latitude, longitude)));
  }

  @Test
  void radiusJustAboveMaximum_isRejectedBeforeRounding() {
    assertEquals(
        List.of("radiusKm"),
        errorParameters(
            () ->
                NearestOfficeSearch.parse(
                    "0", "0", null, "20037.500000000000000001", null, null, null, null, null, null, null, 5)));
  }

  @ParameterizedTest
  @CsvSource({"abc", "NaN", "Infinity", "1e999"})
  void nonNumericLatitude_isRejected(String latitude) {
    assertEquals(List.of("latitude"), errorParameters(() -> parse(latitude, "0")));
  }

  @Test
  void boundaryCoordinates_areAccepted() {
    final NearestOfficeSearch search = parse("-90", "180");
    assertEquals(-90, search.latitude());
    assertEquals(180, search.longitude());
  }

  @ParameterizedTest
  @CsvSource({"0", "6", "-1", "two", "2.5"})
  void invalidLimit_isRejected(String limit) {
    assertEquals(
        List.of("limit"),
        errorParameters(
            () ->
                NearestOfficeSearch.parse(
                    "0", "0", limit, null, null, null, null, null, null, null, null, 5)));
  }

  @Test
  void configuredMaximum_raisesTheCap_butNotTheDefault() {
    final NearestOfficeSearch defaults =
        NearestOfficeSearch.parse(
            "0", "0", null, null, null, null, null, null, null, null, null, 20);
    final NearestOfficeSearch twenty =
        NearestOfficeSearch.parse(
            "0", "0", "20", null, null, null, null, null, null, null, null, 20);

    assertEquals(5, defaults.limit());
    assertEquals(20, twenty.limit());
  }

  @Test
  void configuredMaximumBelowTheDefault_lowersTheDefault() {
    final NearestOfficeSearch search =
        NearestOfficeSearch.parse(
            "0", "0", null, null, null, null, null, null, null, null, null, 3);
    assertEquals(3, search.limit());
  }

  @Test
  void invalidConfiguredMaximum_fallsBackToTheDefault() {
    final NearestOfficeSearch search =
        NearestOfficeSearch.parse("0", "0", "5", null, null, null, null, null, null, null, null, 0);
    assertEquals(5, search.limit());
  }

  @ParameterizedTest
  @CsvSource({"0", "-2", "20038", "far"})
  void invalidRadius_isRejected(String radius) {
    assertEquals(
        List.of("radiusKm"),
        errorParameters(
            () ->
                NearestOfficeSearch.parse(
                    "0", "0", null, radius, null, null, null, null, null, null, null, 5)));
  }

  @Test
  void zeroRadiusWrappedInUnicodeSpaces_isAValidationError() {
    // U+2003 (em space) is stripped by String.strip() but not by Double.parseDouble.
    assertEquals(
        List.of("radiusKm"),
        errorParameters(
            () ->
                NearestOfficeSearch.parse(
                    "0", "0", null, " 0 ", null, null, null, null, null, null, null, 5)));
  }

  @Test
  void services_acceptCommaSeparatedAndRepeatedValues() {
    final NearestOfficeSearch search =
        NearestOfficeSearch.parse(
            "0",
            "0",
            null,
            null,
            Arrays.asList("Cash, WITHDRAWAL", " cash ", null, ","),
            null,
            null,
            null,
            null,
            null,
            null,
            5);

    assertEquals(List.of("cash", "withdrawal"), search.services());
  }

  @Test
  void moreThanTenServices_areRejected() {
    final List<String> services = Collections.nCopies(1, "a,b,c,d,e,f,g,h,i,j,k");
    assertEquals(
        List.of("services"),
        errorParameters(
            () ->
                NearestOfficeSearch.parse(
                    "0", "0", null, null, services, null, null, null, null, null, null, 5)));
  }

  @ParameterizedTest
  @CsvSource({"true,true", "TRUE,true", "false,false", "'',false"})
  void openNow_acceptsTrueOrFalse(String value, boolean expected) {
    final NearestOfficeSearch search =
        NearestOfficeSearch.parse(
            "0", "0", null, null, null, value, null, null, null, null, null, 5);
    assertEquals(expected, search.openNow());
  }

  @Test
  void openNow_rejectsOtherValues() {
    assertEquals(
        List.of("openNow"),
        errorParameters(
            () ->
                NearestOfficeSearch.parse(
                    "0", "0", null, null, null, "yes", null, null, null, null, null, 5)));
  }

  @Test
  void textFilters_areTrimmedAndBlankMeansNone() {
    final NearestOfficeSearch search =
        NearestOfficeSearch.parse(
            "0", "0", null, null, null, null, "  Centro ", " ", "\tCDMX", "", null, 5);

    assertEquals("Centro", search.name());
    assertNull(search.externalId());
    assertEquals("CDMX", search.city());
    assertNull(search.state());
  }

  @Test
  void fields_selectSections_andIgnoreCoreOrUnknownNames() {
    final NearestOfficeSearch search =
        NearestOfficeSearch.parse(
            "0",
            "0",
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            "id, name,distance, Address,schedule,bogus",
            5);

    assertEquals(Set.of(Section.ADDRESS, Section.SCHEDULE), search.sections());
    assertTrue(search.includes(Section.ADDRESS));
    assertFalse(search.includes(Section.SERVICES));
  }
}
