/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileChange;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileChange.Status;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileField;
import org.apache.fineract.selfservice.transactionprofile.domain.TransactionProfile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The profile in force of each client ({@code m_selfservice_transaction_profile}), every change it
 * had ({@code m_selfservice_transaction_profile_change}) and what is left to send to the
 * monitoring. Changes are never deleted. Delivery times are UTC.
 */
@Component
@RequiredArgsConstructor
public class ProfileRepository {

  private static final String PROFILE = "m_selfservice_transaction_profile";
  private static final String CHANGE = "m_selfservice_transaction_profile_change";
  private static final String SELECT =
      "SELECT id, folio, request_id, client_id, appuser_id, staff_id, channel, status,"
          + " previous_values, new_values, review_reasons, authentication, declaration_version,"
          + " created_at, created_at_utc, decided_at FROM "
          + CHANGE
          + " WHERE ";

  private final JdbcTemplate jdbcTemplate;

  /** The profile in force and when it was declared. */
  public record Current(TransactionProfile profile, LocalDateTime updatedAt) {}

  /** One event to send: which change, and which attempt this is. */
  public record Delivery(Long changeId, Status status, int attempts) {}

  /** Changes of one client go one after another. Call it first in the transaction. */
  public boolean lockClient(final Long clientId) {
    return !jdbcTemplate
        .queryForList("SELECT id FROM m_client WHERE id = ? FOR UPDATE", Long.class, clientId)
        .isEmpty();
  }

  public Optional<Current> findCurrent(final Long clientId) {
    return jdbcTemplate
        .query(
            "SELECT profile_values, updated_at FROM " + PROFILE + " WHERE client_id = ?",
            (rs, i) ->
                new Current(
                    TransactionProfile.fromJson(rs.getString("profile_values")),
                    rs.getTimestamp("updated_at").toLocalDateTime()),
            clientId)
        .stream()
        .findFirst();
  }

  /** Puts {@code change} in force. The amounts also go in columns, for reports and rules. */
  public void apply(final ProfileChange change, final LocalDateTime tenantNow) {
    final TransactionProfile p = change.updated();
    final Object[] values = {
      p.toJson(),
      p.get(ProfileField.ECONOMIC_ACTIVITY),
      p.get(ProfileField.SOURCE_OF_FUNDS),
      p.number(ProfileField.MONTHLY_INCOME),
      p.number(ProfileField.MONTHLY_DEPOSIT_COUNT).intValueExact(),
      p.number(ProfileField.MONTHLY_DEPOSIT_AMOUNT),
      p.number(ProfileField.MONTHLY_WITHDRAWAL_COUNT).intValueExact(),
      p.number(ProfileField.MONTHLY_WITHDRAWAL_AMOUNT),
      p.flag(ProfileField.CASH_OPERATIONS),
      p.flag(ProfileField.INTERNATIONAL_TRANSFERS),
      change.id(),
      Timestamp.valueOf(tenantNow),
      change.clientId()
    };
    final int updated =
        jdbcTemplate.update(
            "UPDATE "
                + PROFILE
                + " SET profile_values = ?, economic_activity = ?, source_of_funds = ?,"
                + " monthly_income = ?, monthly_deposit_count = ?, monthly_deposit_amount = ?,"
                + " monthly_withdrawal_count = ?, monthly_withdrawal_amount = ?,"
                + " cash_operations = ?, international_transfers = ?, change_id = ?, updated_at = ?"
                + " WHERE client_id = ?",
            values);
    if (updated == 0) {
      jdbcTemplate.update(
          "INSERT INTO "
              + PROFILE
              + " (profile_values, economic_activity, source_of_funds, monthly_income,"
              + " monthly_deposit_count, monthly_deposit_amount, monthly_withdrawal_count,"
              + " monthly_withdrawal_amount, cash_operations, international_transfers, change_id,"
              + " updated_at, client_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
          values);
    }
  }

  /**
   * @param sync whether the change has to be sent to the monitoring
   * @return the stored change, with its id
   */
  public ProfileChange insert(final ProfileChange change, final String ip, final boolean sync) {
    jdbcTemplate.update(
        "INSERT INTO "
            + CHANGE
            + " (folio, request_id, client_id, appuser_id, staff_id, channel, status,"
            + " previous_values, new_values, changed_fields, review_reasons, authentication,"
            + " declaration_version, ip_address, created_at, created_at_utc, sync_status,"
            + " sync_attempts, sync_next_at)"
            + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?)",
        change.folio(),
        change.requestId(),
        change.clientId(),
        change.userId(),
        change.staffId(),
        change.channel(),
        change.status().name(),
        change.previous() == null ? null : change.previous().toJson(),
        change.updated().toJson(),
        String.join(",", change.changedFields().stream().map(ProfileField::key).toList()),
        String.join(",", change.reviewReasons()),
        change.authentication(),
        change.declarationVersion(),
        ip,
        Timestamp.valueOf(change.createdAt()),
        Timestamp.valueOf(change.createdAtUtc()),
        sync ? "PENDING" : "OFF",
        Timestamp.valueOf(change.createdAtUtc()));
    return findByFolio(change.folio()).orElseThrow();
  }

  public Optional<ProfileChange> findByFolio(final String folio) {
    return changes("folio = ?", 1, 0, folio).stream().findFirst();
  }

  public Optional<ProfileChange> findById(final Long id) {
    return changes("id = ?", 1, 0, id).stream().findFirst();
  }

  public Optional<ProfileChange> findByRequestId(final Long clientId, final String requestId) {
    return changes("client_id = ? AND request_id = ?", 1, 0, clientId, requestId).stream()
        .findFirst();
  }

  public Optional<ProfileChange> findPending(final Long clientId) {
    return changes("client_id = ? AND status = 'PENDING_REVIEW'", 1, 0, clientId).stream()
        .findFirst();
  }

  public List<ProfileChange> history(final Long clientId, final int limit, final int offset) {
    return changes("client_id = ?", limit, offset, clientId);
  }

  public List<ProfileChange> pending(final int limit, final int offset) {
    return changes("status = 'PENDING_REVIEW'", limit, offset);
  }

  /** Declarations a person sent in a digital channel after {@code utc}. */
  public int countSince(final Long clientId, final LocalDateTime utc) {
    final Integer count =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM "
                + CHANGE
                + " WHERE client_id = ? AND appuser_id IS NOT NULL AND created_at_utc > ?",
            Integer.class,
            clientId,
            Timestamp.valueOf(utc));
    return count == null ? 0 : count;
  }

  /**
   * Closes a review and, when the change had to be sent, books its event again: the monitoring gets
   * the outcome too.
   *
   * @return {@code false} when it was no longer pending
   */
  public boolean decide(
      final Long changeId,
      final Status status,
      final Long staffId,
      final String note,
      final LocalDateTime tenantNow,
      final LocalDateTime utc) {
    return jdbcTemplate.update(
            "UPDATE "
                + CHANGE
                + " SET status = ?, decided_by = ?, decision_note = ?, decided_at = ?,"
                + " sync_status = CASE WHEN sync_status = 'OFF' THEN 'OFF' ELSE 'PENDING' END,"
                + " sync_attempts = 0, sync_next_at = ?"
                + " WHERE id = ? AND status = 'PENDING_REVIEW'",
            status.name(),
            staffId,
            note,
            Timestamp.valueOf(tenantNow),
            Timestamp.valueOf(utc),
            changeId)
        == 1;
  }

  public List<Delivery> due(final LocalDateTime utc, final int limit) {
    return jdbcTemplate.query(
        "SELECT id, status, sync_attempts FROM "
            + CHANGE
            + " WHERE sync_status = 'PENDING' AND sync_next_at <= ? ORDER BY id LIMIT "
            + limit,
        (rs, i) ->
            new Delivery(
                rs.getLong("id"),
                Status.valueOf(rs.getString("status")),
                rs.getInt("sync_attempts")),
        Timestamp.valueOf(utc));
  }

  /** Takes a delivery and books the next attempt: of two nodes at once, only one gets it. */
  public boolean claim(final Delivery delivery, final LocalDateTime nextUtc) {
    return jdbcTemplate.update(
            "UPDATE "
                + CHANGE
                + " SET sync_attempts = sync_attempts + 1, sync_next_at = ?"
                + " WHERE id = ? AND sync_status = 'PENDING' AND status = ? AND sync_attempts = ?",
            Timestamp.valueOf(nextUtc),
            delivery.changeId(),
            delivery.status().name(),
            delivery.attempts())
        == 1;
  }

  /** Only if it is still the same event: a decision taken meanwhile has to be sent as well. */
  public void markSent(final Delivery delivery, final LocalDateTime utc) {
    jdbcTemplate.update(
        "UPDATE "
            + CHANGE
            + " SET sync_status = 'SENT', synced_at = ?, sync_error = NULL"
            + " WHERE id = ? AND status = ? AND sync_attempts = ?",
        Timestamp.valueOf(utc),
        delivery.changeId(),
        delivery.status().name(),
        delivery.attempts() + 1);
  }

  public void markError(final Delivery delivery, final String error, final boolean last) {
    jdbcTemplate.update(
        "UPDATE "
            + CHANGE
            + " SET sync_status = ?, sync_error = ?"
            + " WHERE id = ? AND status = ? AND sync_attempts = ?",
        last ? "FAILED" : "PENDING",
        error,
        delivery.changeId(),
        delivery.status().name(),
        delivery.attempts() + 1);
  }

  private List<ProfileChange> changes(
      final String where, final int limit, final int offset, final Object... args) {
    return jdbcTemplate.query(
        SELECT + where + " ORDER BY id DESC LIMIT " + limit + " OFFSET " + offset,
        ProfileRepository::toChange,
        args);
  }

  private static ProfileChange toChange(final ResultSet rs, final int row) throws SQLException {
    final String previous = rs.getString("previous_values");
    final String reasons = rs.getString("review_reasons");
    final Timestamp decidedAt = rs.getTimestamp("decided_at");
    return new ProfileChange(
        rs.getLong("id"),
        rs.getString("folio"),
        rs.getString("request_id"),
        rs.getLong("client_id"),
        nullableLong(rs, "appuser_id"),
        nullableLong(rs, "staff_id"),
        rs.getString("channel"),
        Status.valueOf(rs.getString("status")),
        previous == null ? null : TransactionProfile.fromJson(previous),
        TransactionProfile.fromJson(rs.getString("new_values")),
        reasons == null || reasons.isBlank() ? List.of() : List.of(reasons.split(",")),
        rs.getString("authentication"),
        rs.getString("declaration_version"),
        rs.getTimestamp("created_at").toLocalDateTime(),
        rs.getTimestamp("created_at_utc").toLocalDateTime(),
        decidedAt == null ? null : decidedAt.toLocalDateTime());
  }

  private static Long nullableLong(final ResultSet rs, final String column) throws SQLException {
    final long value = rs.getLong(column);
    return rs.wasNull() ? null : value;
  }
}
