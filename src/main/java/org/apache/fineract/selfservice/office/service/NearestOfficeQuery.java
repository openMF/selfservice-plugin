/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.apache.fineract.selfservice.office.data.NearestOfficeSearch;

/**
 * Builds the candidate query for a nearest-branch search.
 *
 * <p>The query returns every office in the caller's hierarchy that has coordinates and passes the
 * text, service and bounding-box filters. Distance, the exact radius, opening hours and the limit
 * are applied afterwards in Java so that one code path serves PostgreSQL and MariaDB/MySQL. Every
 * value is a bind parameter; only the shape of the statement depends on which filters are set.
 */
record NearestOfficeQuery(String sql, List<Object> args) {

  /** {@code LIKE} escape character; unlike a backslash it means the same on every database. */
  static final char LIKE_ESCAPE = '!';

  private static final String PIN_LATITUDE = "g.latitude";
  private static final String PIN_LONGITUDE = "g.longitude";
  private static final String PIN_OR_ADDRESS_LATITUDE =
      "CASE WHEN g.office_id IS NOT NULL THEN g.latitude ELSE a.latitude END";
  private static final String PIN_OR_ADDRESS_LONGITUDE =
      "CASE WHEN g.office_id IS NOT NULL THEN g.longitude ELSE a.longitude END";

  /**
   * @param hierarchy the caller's hierarchy prefix, already ending in {@code %}
   * @param addressTableAvailable whether {@code m_office_address} exists; without it only office
   *     pins provide coordinates and the city/state filters cannot match
   */
  static NearestOfficeQuery build(
      NearestOfficeSearch search, String hierarchy, boolean addressTableAvailable) {
    return build(search, hierarchy, addressTableAvailable, BranchDirectory.Schema.LEGACY, null);
  }

  static NearestOfficeQuery build(
      NearestOfficeSearch search,
      String hierarchy,
      boolean addressTableAvailable,
      BranchDirectory.Schema schema,
      String code) {
    final StringBuilder sql =
        new StringBuilder(
            "SELECT o.id, o.name, o.external_id, o.parent_id, p.name AS parent_name,"
                + " g.office_id AS pin_office_id, g.latitude AS pin_latitude,"
                + " g.longitude AS pin_longitude");
    sql.append(
        addressTableAvailable
            ? ", a.latitude AS address_latitude, a.longitude AS address_longitude"
            : ", NULL AS address_latitude, NULL AS address_longitude");
    if (schema.hasOperationalProfiles()) sql.append(", op.office_type");
    sql.append(
        " FROM m_office o"
            + " LEFT JOIN m_office p ON p.id = o.parent_id"
            + " LEFT JOIN m_selfservice_office_geolocation g ON g.office_id = o.id");
    if (schema.hasOperationalProfiles())
      sql.append(" LEFT JOIN m_office_operational_profile op ON op.office_id=o.id");
    if (addressTableAvailable) {
      sql.append(
          " LEFT JOIN m_office_address oa ON oa.office_id = o.id AND oa.id = (SELECT MAX(x.id)"
              + " FROM m_office_address x WHERE x.office_id = o.id AND x.is_active = true)"
              + " LEFT JOIN m_address a ON a.id = oa.address_id");
      if (search.state() != null) {
        sql.append(" LEFT JOIN m_code_value sp ON sp.id = a.state_province_id");
      }
    }

    final List<Object> args = new ArrayList<>();
    sql.append(" WHERE o.hierarchy LIKE ?");
    args.add(hierarchy);
    if (schema.hasOperationalProfiles())
      sql.append(" AND COALESCE(op.status,'ACTIVE')='ACTIVE' AND (op.office_type='MOBILE' OR (1=1");
    sql.append(
        addressTableAvailable
            ? " AND (g.office_id IS NOT NULL"
                + " OR (a.latitude IS NOT NULL AND a.longitude IS NOT NULL))"
            : " AND g.office_id IS NOT NULL");

    if (schema.hasOperationalProfiles()) sql.append("))");
    if (search.name() != null) {
      sql.append(" AND LOWER(o.name) LIKE ? ESCAPE '").append(LIKE_ESCAPE).append('\'');
      args.add("%" + escapeLike(search.name().toLowerCase(Locale.ROOT)) + "%");
    }
    if (search.externalId() != null) {
      sql.append(" AND o.external_id = ?");
      args.add(search.externalId());
    }
    if (!addressTableAvailable && (search.city() != null || search.state() != null)) {
      // Address filters cannot match when the address tables are unavailable.
      sql.append(" AND 1=0");
    } else {
      if (search.city() != null) {
        sql.append(" AND LOWER(a.city) = ?");
        args.add(search.city().toLowerCase(Locale.ROOT));
      }
      if (search.state() != null) {
        sql.append(" AND LOWER(sp.code_value) = ?");
        args.add(search.state().toLowerCase(Locale.ROOT));
      }
    }
    if (code != null) {
      if (!schema.canReadLinkedServices()) sql.append(" AND 1=0");
      else {
        sql.append(
            " AND EXISTS (SELECT 1 FROM m_selfservice_office_service s"
                + schema.joinCatalog()
                + " WHERE s.office_id=o.id"
                + schema.available()
                + " AND LOWER(c.code)=LOWER(?))");
        args.add(code);
      }
    }
    for (String service : search.services()) {
      sql.append(
          " AND EXISTS (SELECT 1 FROM m_selfservice_office_service s"
              + schema.joinCatalog()
              + " WHERE s.office_id = o.id"
              + schema.available()
              + " AND (LOWER(s.service_external_id) = ? OR LOWER(s.service_name) = ?"
              + (schema.canReadLinkedServices() ? " OR LOWER(c.code)=?" : "")
              + "))");
      if (schema.canReadLinkedServices()) args.add(service);
      args.add(service);
      args.add(service);
    }

    // Registered coordinates cannot rule out a mobile stop. Apply its exact radius in Java.
    if (schema.hasOperationalProfiles() && search.radiusKm() != null)
      sql.append(" AND (op.office_type='MOBILE' OR (1=1");
    if (search.radiusKm() != null) {
      final GeoDistance.BoundingBox box =
          GeoDistance.around(search.latitude(), search.longitude(), search.radiusKm() * 1000);
      final String latitude = addressTableAvailable ? PIN_OR_ADDRESS_LATITUDE : PIN_LATITUDE;
      final String longitude = addressTableAvailable ? PIN_OR_ADDRESS_LONGITUDE : PIN_LONGITUDE;
      sql.append(" AND ").append(latitude).append(" BETWEEN ? AND ?");
      args.add(box.minLatitude());
      args.add(box.maxLatitude());
      if (box.hasLongitudeBounds()) {
        sql.append(" AND ").append(longitude).append(" BETWEEN ? AND ?");
        args.add(box.minLongitude());
        args.add(box.maxLongitude());
      }
    }

    if (schema.hasOperationalProfiles() && search.radiusKm() != null) sql.append("))");
    sql.append(" ORDER BY o.id");
    return new NearestOfficeQuery(sql.toString(), List.copyOf(args));
  }

  /** Escapes {@code LIKE} wildcards and the escape character itself. */
  static String escapeLike(String value) {
    final StringBuilder escaped = new StringBuilder(value.length());
    for (char c : value.toCharArray()) {
      if (c == '%' || c == '_' || c == LIKE_ESCAPE) {
        escaped.append(LIKE_ESCAPE);
      }
      escaped.append(c);
    }
    return escaped.toString();
  }
}
