/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.apache.fineract.selfservice.office.data.NearestOfficeSearch;
import org.junit.jupiter.api.Test;

class NearestOfficeQueryTest {

  private static final String HIERARCHY = ".1.%";

  private static NearestOfficeSearch search(
      Double radiusKm,
      List<String> services,
      String name,
      String externalId,
      String city,
      String state) {
    return new NearestOfficeSearch(
        19.4326077,
        -99.133208,
        5,
        radiusKm,
        services,
        false,
        name,
        externalId,
        city,
        state,
        Set.of());
  }

  private static long placeholders(String sql) {
    return sql.chars().filter(c -> c == '?').count();
  }

  @Test
  void noFilters_scopesToHierarchyAndRequiresCoordinates() {
    final NearestOfficeQuery query =
        NearestOfficeQuery.build(search(null, List.of(), null, null, null, null), HIERARCHY, true);

    assertEquals(List.of(HIERARCHY), query.args());
    assertEquals(1, placeholders(query.sql()));
    assertTrue(query.sql().contains("WHERE o.hierarchy LIKE ?"));
    assertTrue(
        query
            .sql()
            .contains(
                "(g.office_id IS NOT NULL OR (a.latitude IS NOT NULL AND a.longitude IS NOT"
                    + " NULL))"));
    assertTrue(query.sql().contains("x.is_active = true"));
    assertFalse(query.sql().contains("EXISTS"));
    assertFalse(query.sql().contains("BETWEEN"));
    assertFalse(query.sql().contains("m_code_value"));
  }

  @Test
  void everyFilter_addsOneBoundClause() {
    final NearestOfficeQuery query =
        NearestOfficeQuery.build(
            search(10.0, List.of("cash", "withdrawal"), "Centro", "BR-001", "CDMX", "Morelos"),
            HIERARCHY,
            true);

    assertEquals(query.args().size(), placeholders(query.sql()));
    assertEquals(HIERARCHY, query.args().get(0));
    assertEquals("%centro%", query.args().get(1));
    assertEquals("BR-001", query.args().get(2));
    assertEquals("cdmx", query.args().get(3));
    assertEquals("morelos", query.args().get(4));
    assertEquals(List.of("cash", "cash", "withdrawal", "withdrawal"), query.args().subList(5, 9));
    assertEquals(4, query.args().subList(9, query.args().size()).size());
    assertTrue(query.sql().contains("LOWER(o.name) LIKE ? ESCAPE '!'"));
    assertTrue(query.sql().contains("LEFT JOIN m_code_value sp"));
    assertEquals(2, query.sql().split("EXISTS", -1).length - 1);
    assertTrue(query.sql().contains("CASE WHEN g.office_id IS NOT NULL THEN g.latitude"));
  }

  @Test
  void radiusBox_containsTheCentre() {
    final NearestOfficeQuery query =
        NearestOfficeQuery.build(search(10.0, List.of(), null, null, null, null), HIERARCHY, true);
    final List<Object> box = query.args().subList(1, 5);

    assertTrue((double) box.get(0) < 19.4326077 && (double) box.get(1) > 19.4326077);
    assertTrue((double) box.get(2) < -99.133208 && (double) box.get(3) > -99.133208);
  }

  @Test
  void radiusBoxCrossingTheAntimeridian_filtersLatitudeOnly() {
    final NearestOfficeSearch nearDateLine =
        new NearestOfficeSearch(
            0, 179.99, 5, 50.0, List.of(), false, null, null, null, null, Set.of());
    final NearestOfficeQuery query = NearestOfficeQuery.build(nearDateLine, HIERARCHY, true);

    assertEquals(3, query.args().size());
    assertEquals(1, query.sql().split("BETWEEN", -1).length - 1);
  }

  @Test
  void withoutAddressTable_onlyPinsProvideCoordinates() {
    final NearestOfficeQuery query =
        NearestOfficeQuery.build(search(10.0, List.of(), null, null, null, null), HIERARCHY, false);

    assertFalse(query.sql().contains("m_office_address"));
    assertFalse(query.sql().contains("m_address"));
    assertTrue(query.sql().contains("AND g.office_id IS NOT NULL"));
    assertTrue(query.sql().contains("g.latitude BETWEEN ? AND ?"));
  }

  @Test
  void addressFiltersWithoutAddressTablesMatchNoOffices() {
    for (String[] filters : List.of(new String[] {"Mexico City", null}, new String[] {null, "CDMX"},
        new String[] {"Mexico City", "CDMX"})) {
      final NearestOfficeQuery query =
          NearestOfficeQuery.build(
              search(null, List.of(), null, null, filters[0], filters[1]), HIERARCHY, false);

      assertTrue(query.sql().contains("AND 1=0"));
      assertFalse(query.sql().contains("a.city"));
      assertFalse(query.sql().contains("sp.code_value"));
      assertFalse(query.sql().contains("m_office_address"));
      assertEquals(List.of(HIERARCHY), query.args());
      assertEquals(query.args().size(), placeholders(query.sql()));
    }
  }

  @Test
  void escapeLike_escapesWildcardsAndTheEscapeCharacter() {
    assertEquals("50!% off!_now!!", NearestOfficeQuery.escapeLike("50% off_now!"));
    assertEquals("plain", NearestOfficeQuery.escapeLike("plain"));
  }

  @Test
  void nameFilter_isEscapedBeforeWrapping() {
    final NearestOfficeQuery query =
        NearestOfficeQuery.build(
            search(null, List.of(), "100%", null, null, null), HIERARCHY, true);
    assertEquals("%100!%%", query.args().get(1));
  }

  @Test
  void catalogSearchScopesMobileCandidatesBeforeDistanceRanking() {
    var schema = new BranchDirectory.Schema(true, true, true, true, true);
    var query =
        NearestOfficeQuery.build(
            search(2.0, List.of("cash"), null, null, null, null), HIERARCHY, true, schema, "REM");
    assertEquals(query.args().size(), placeholders(query.sql()));
    assertEquals(List.of(HIERARCHY, "REM", "cash", "cash", "cash"), query.args().subList(0, 5));
    assertTrue(query.sql().contains("COALESCE(op.status,'ACTIVE')='ACTIVE'"));
    assertTrue(
        query
            .sql()
            .contains(
                "AND (op.office_type='MOBILE' OR (1=1 AND CASE WHEN g.office_id IS NOT NULL"
                    + " THEN g.latitude ELSE a.latitude END BETWEEN ? AND ?"
                    + " AND CASE WHEN g.office_id IS NOT NULL THEN g.longitude ELSE a.longitude END"
                    + " BETWEEN ? AND ?))"));
    assertTrue(query.sql().contains("s.is_active=true"));
    assertTrue(query.sql().contains("c.is_active=true"));
    assertTrue(query.sql().contains("c.deleted_on IS NULL"));
  }

  @Test
  void standaloneSearchDoesNotReferenceSavingsColumns() {
    var query =
        NearestOfficeQuery.build(
            search(null, List.of("cash"), null, null, null, null), HIERARCHY, false);
    assertFalse(query.sql().contains("catalog_service_id"));
    assertFalse(query.sql().contains("s.is_active"));
    assertFalse(query.sql().contains("m_office_operational_profile"));
  }
}
