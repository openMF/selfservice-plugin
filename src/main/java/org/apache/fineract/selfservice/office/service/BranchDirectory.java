/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.service;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.selfservice.office.data.BranchData.Profile;
import org.apache.fineract.selfservice.office.data.BranchData.Requirement;
import org.apache.fineract.selfservice.office.data.BranchData.Service;
import org.apache.fineract.selfservice.office.data.BranchData.Stop;
import org.apache.fineract.selfservice.office.data.OfficeServiceData;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;

/**
 * Optional MX-743 schema. Inspect the current tenant, never reuse another tenant's capabilities.
 */
final class BranchDirectory {
  private static final int BATCH_SIZE = 500;
  private final JdbcTemplate jdbc;

  BranchDirectory(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  record Schema(
      boolean hasOperationalProfiles,
      boolean hasMobileStops,
      boolean hasCatalog,
      boolean hasCatalogLink,
      boolean hasAssignmentActiveFlag) {
    static final Schema LEGACY = new Schema(false, false, false, false, false);

    boolean canReadLinkedServices() {
      return hasCatalog && hasCatalogLink && hasAssignmentActiveFlag;
    }

    String joinCatalog() {
      return canReadLinkedServices()
          ? " LEFT JOIN m_service_catalog c ON c.id=s.catalog_service_id "
          : "";
    }

    String available() {
      String active = hasAssignmentActiveFlag ? " AND s.is_active=true " : "";
      if (!hasCatalogLink) return active;
      // During a partial upgrade never publish linked assignments as legacy services.
      if (!canReadLinkedServices()) return active + " AND s.catalog_service_id IS NULL ";
      return active
          + " AND (s.catalog_service_id IS NULL OR (c.is_active=true AND c.deleted_on IS NULL)) ";
    }
  }

  // Only cache complete migrations. Standalone tenants can add Savings without restarting.
  private final Set<String> migratedTenants = ConcurrentHashMap.newKeySet();
  private static final Schema COMPLETE = new Schema(true, true, true, true, true);

  Schema schema() {
    var tenant = ThreadLocalContextUtil.getTenant();
    String identifier = tenant == null ? null : tenant.getTenantIdentifier();
    if (identifier != null && migratedTenants.contains(identifier)) return COMPLETE;
    Schema current = inspectSchema();
    if (identifier != null && COMPLETE.equals(current)) migratedTenants.add(identifier);
    return current;
  }

  private Schema inspectSchema() {
    if (jdbc.getDataSource() == null) return Schema.LEGACY;
    return jdbc.execute(
        (ConnectionCallback<Schema>)
            conn -> {
              // Inspect only the six MX-743 tables, also on tenants without Savings.
              String namespace = conn.getSchema();
              if (namespace == null || namespace.isBlank()) namespace = conn.getCatalog();
              Set<String> tables = new HashSet<>();
              Set<String> columns = new HashSet<>();
              try (var statement =
                  conn.prepareStatement(
                      """
                      SELECT table_name,column_name FROM information_schema.columns
                      WHERE table_schema=? AND table_name IN (
                        'm_office_operational_profile','m_office_mobile_stop','m_service_catalog',
                        'm_service_requirement','m_service_requirement_doc_type','m_selfservice_office_service')
                      AND column_name IN ('id','office_id','requirement_id','catalog_service_id','is_active')
                      """)) {
                statement.setString(1, namespace);
                try (var rows = statement.executeQuery()) {
                  while (rows.next()) {
                    String table = rows.getString(1);
                    tables.add(table);
                    if ("m_selfservice_office_service".equals(table))
                      columns.add(rows.getString(2));
                  }
                }
              }
              boolean catalog =
                  tables.containsAll(
                      List.of(
                          "m_service_catalog",
                          "m_service_requirement",
                          "m_service_requirement_doc_type"));
              return new Schema(
                  tables.contains("m_office_operational_profile"),
                  tables.contains("m_office_mobile_stop"),
                  catalog,
                  columns.contains("catalog_service_id"),
                  columns.contains("is_active"));
            });
  }

  /** The caller supplies only IDs already returned by the requested Fineract office lookup. */
  Map<Long, Profile> profiles(List<Long> ids) {
    if (ids.isEmpty() || !schema().hasOperationalProfiles()) return Map.of();
    Map<Long, Profile> result = new HashMap<>();
    for (int start = 0; start < ids.size(); start += BATCH_SIZE) {
      var batch = ids.subList(start, Math.min(ids.size(), start + BATCH_SIZE));
      jdbc.query(
          "SELECT office_id, office_type, status, status_reason, planned_reenable_on FROM"
              + " m_office_operational_profile WHERE office_id IN ("
              + String.join(",", java.util.Collections.nCopies(batch.size(), "?"))
              + ")",
          (RowCallbackHandler)
              r -> {
                boolean disabled = "DISABLED".equals(r.getString("status"));
                result.put(
                    r.getLong("office_id"),
                    new Profile(
                        r.getString("office_type"),
                        r.getString("status"),
                        disabled ? r.getString("status_reason") : null,
                        disabled ? r.getString("planned_reenable_on") : null));
              },
          batch.toArray());
    }
    return result;
  }

  boolean serviceExists(String code) {
    return schema().hasCatalog()
        && Boolean.TRUE.equals(
            jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM m_service_catalog WHERE LOWER(code)=LOWER(?) AND"
                    + " is_active=true AND deleted_on IS NULL)",
                Boolean.class,
                code));
  }

  Set<Long> offering(List<Long> permittedIds, String code) {
    if (permittedIds.isEmpty() || !schema().canReadLinkedServices()) return Set.of();
    Set<Long> matches = new HashSet<>();
    for (int start = 0; start < permittedIds.size(); start += BATCH_SIZE) {
      var batch = permittedIds.subList(start, Math.min(permittedIds.size(), start + BATCH_SIZE));
      List<Object> args = new ArrayList<>(batch);
      args.add(code);
      matches.addAll(
          jdbc.queryForList(
              "SELECT DISTINCT s.office_id FROM m_selfservice_office_service s"
                  + " JOIN m_service_catalog c ON c.id=s.catalog_service_id"
                  + " WHERE s.is_active=true AND c.is_active=true AND c.deleted_on IS NULL"
                  + " AND s.office_id IN ("
                  + String.join(",", java.util.Collections.nCopies(batch.size(), "?"))
                  + ")"
                  + " AND LOWER(c.code)=LOWER(?)",
              Long.class,
              args.toArray()));
    }
    return matches;
  }

  Map<Long, List<Stop>> stops(Schema schema, String hierarchy, Long office, LocalDateTime now) {
    return readStops(schema, hierarchy, List.of(office), now, false);
  }

  Map<Long, List<Stop>> nextStops(
      Schema schema, String hierarchy, List<Long> ids, LocalDateTime now) {
    Map<Long, List<Stop>> result = new HashMap<>();
    for (int start = 0; start < ids.size(); start += BATCH_SIZE) {
      var batch = ids.subList(start, Math.min(ids.size(), start + BATCH_SIZE));
      result.putAll(readStops(schema, hierarchy, batch, now, true));
    }
    return result;
  }

  private Map<Long, List<Stop>> readStops(
      Schema schema, String hierarchy, List<Long> ids, LocalDateTime now, boolean nextOnly) {
    if (!schema.hasOperationalProfiles() || !schema.hasMobileStops()) return Map.of();
    Map<Long, List<Stop>> result = new HashMap<>();
    // A stop remains current until departure. Completed stops today sort after the rest of the
    // week.
    int day = now.getDayOfWeek().getValue();
    int yesterday = now.minusDays(1).getDayOfWeek().getValue();
    var time = java.sql.Time.valueOf(now.toLocalTime());
    // The full schedule is only needed for the single-office endpoint.
    String query =
        """
        SELECT t.office_id,t.stop_name,t.weekday,t.arrival_time,t.departure_time,t.latitude,t.longitude,t.address,
          ROW_NUMBER() OVER (PARTITION BY t.office_id ORDER BY
            CASE WHEN t.weekday=? AND t.departure_time<t.arrival_time AND t.departure_time>? THEN -8
            WHEN t.weekday=? AND t.departure_time>=t.arrival_time AND t.departure_time<=? THEN 8
            WHEN t.weekday<? THEN t.weekday ELSE t.weekday-7 END,t.arrival_time,t.id) AS visit_rank
        FROM m_office_mobile_stop t JOIN m_office o ON o.id=t.office_id
        JOIN m_office_operational_profile p ON p.office_id=o.id
        WHERE o.hierarchy LIKE ? AND p.office_type='MOBILE' AND p.status='ACTIVE'
        AND t.is_active=true AND t.deleted_on IS NULL
        """;
    List<Object> args = new ArrayList<>(List.of(yesterday, time, day, time, day, hierarchy));
    query +=
        " AND t.office_id IN ("
            + String.join(",", java.util.Collections.nCopies(ids.size(), "?"))
            + ")";
    args.addAll(ids);
    query =
        nextOnly
            ? "SELECT * FROM (" + query + ") visits WHERE visit_rank=1"
            : query + " ORDER BY visit_rank";
    jdbc.query(
        query,
        (RowCallbackHandler)
            r ->
                result
                    .computeIfAbsent(r.getLong("office_id"), k -> new ArrayList<>())
                    .add(
                        new Stop(
                            r.getString("stop_name"),
                            DayOfWeek.of(r.getInt("weekday")).name(),
                            r.getTime("arrival_time").toString(),
                            r.getTime("departure_time").toString(),
                            r.getBigDecimal("latitude"),
                            r.getBigDecimal("longitude"),
                            r.getString("address"))),
        args.toArray());
    return result;
  }

  Map<Long, Service> catalog(String code) {
    return catalogWhere(
        code == null ? "" : " AND LOWER(c.code)=LOWER(?) ",
        code == null ? new Object[] {} : new Object[] {code});
  }

  private Map<Long, Service> catalogWhere(String filter, Object[] parameters) {
    Map<Long, Service> result = new LinkedHashMap<>();
    Map<Long, Requirement> requirements = new HashMap<>();
    jdbc.query(
        """
        SELECT c.id,c.code,c.name,c.description,c.customer_instructions,r.id AS rid,r.requirement_type,
        r.name AS requirement_name,r.description AS requirement_description,r.is_mandatory,v.code_value
        FROM m_service_catalog c
        LEFT JOIN m_service_requirement r ON r.service_id=c.id AND r.deleted_on IS NULL
        LEFT JOIN m_service_requirement_doc_type d ON d.requirement_id=r.id
        LEFT JOIN m_code_value v ON v.id=d.code_value_id
        WHERE c.is_active=true AND c.deleted_on IS NULL
        """
            + filter
            + " ORDER BY c.code,c.id,r.display_order,r.id,d.code_value_id",
        (RowCallbackHandler)
            r -> {
              long id = r.getLong("id");
              if (!result.containsKey(id))
                result.put(
                    id,
                    new Service(
                        r.getString("code"),
                        r.getString("name"),
                        r.getString("description"),
                        r.getString("customer_instructions"),
                        new ArrayList<>()));
              Long rid = r.getObject("rid", Long.class);
              if (rid == null) return;
              if (!requirements.containsKey(rid)) {
                Requirement req =
                    new Requirement(
                        r.getString("requirement_type"),
                        r.getString("requirement_name"),
                        r.getString("requirement_description"),
                        r.getBoolean("is_mandatory"),
                        new ArrayList<>());
                requirements.put(rid, req);
                result.get(id).requirements().add(req);
              }
              String document = r.getString("code_value");
              if (document != null) requirements.get(rid).acceptedDocumentTypes().add(document);
            },
        parameters);
    return result;
  }

  Map<Long, List<OfficeServiceData>> assignments(Schema s, String hierarchy, List<Long> ids) {
    Map<Long, List<OfficeServiceData>> result = new HashMap<>();

    List<Object> args = new ArrayList<>();
    args.add(hierarchy);
    args.addAll(ids);
    String placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
    Map<Long, Service> services =
        s.canReadLinkedServices()
            ? catalogWhere(
                " AND EXISTS (SELECT 1 FROM m_selfservice_office_service s JOIN m_office o ON"
                    + " s.office_id=o.id WHERE s.catalog_service_id=c.id AND o.hierarchy LIKE ? AND"
                    + " s.office_id IN ("
                    + placeholders
                    + ")"
                    + (s.hasAssignmentActiveFlag() ? " AND s.is_active=true" : "")
                    + ")",
                args.toArray())
            : Map.of();
    jdbc.query(
        "SELECT s.office_id,s.id,s.service_name,s.service_external_id,s.working_hours"
            + (s.canReadLinkedServices() ? ",s.catalog_service_id" : "")
            + " FROM m_selfservice_office_service s JOIN m_office o ON o.id=s.office_id"
            + s.joinCatalog()
            + " WHERE o.hierarchy LIKE ?"
            + s.available()
            + " AND s.office_id IN ("
            + placeholders
            + ") ORDER BY s.id",
        (RowCallbackHandler)
            r -> {
              Long link =
                  s.canReadLinkedServices() ? r.getObject("catalog_service_id", Long.class) : null;
              Service service = link == null ? null : services.get(link);
              if (link != null && service == null) return;
              result
                  .computeIfAbsent(r.getLong("office_id"), k -> new ArrayList<>())
                  .add(
                      new OfficeServiceData(
                          r.getLong("id"),
                          r.getString("service_name"),
                          r.getString("service_external_id"),
                          r.getString("working_hours"),
                          service));
            },
        args.toArray());
    return result;
  }
}
