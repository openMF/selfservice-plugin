/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.support.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.selfservice.support.domain.SupportDelivery;
import org.apache.fineract.selfservice.support.domain.SupportDelivery.Status;
import org.apache.fineract.selfservice.support.domain.SupportDelivery.Target;
import org.apache.fineract.selfservice.support.domain.SupportRequest;
import org.apache.fineract.selfservice.support.domain.SupportTopic;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Requests ({@code m_selfservice_support_request}) and what is left to send for them ({@code
 * m_selfservice_support_delivery}). Delivery times are UTC.
 */
@Component
@RequiredArgsConstructor
public class SupportRequestRepository {

  private static final String REQUEST = "m_selfservice_support_request";
  private static final String DELIVERY = "m_selfservice_support_delivery";
  private static final String COLUMNS =
      "id, folio, request_id, appuser_id, client_id, topic, channel, language_code, subject,"
          + " message, contact_first_name, contact_last_name, contact_email, contact_phone,"
          + " contact_account_no, created_at, created_at_utc";

  private final JdbcTemplate jdbcTemplate;

  /**
   * Makes the requests of one user wait for each other until the transaction ends, so that counting
   * them and storing the next one is a single step. Keep that transaction short: signing in needs
   * the same row.
   */
  public void lockUser(final Long userId) {
    jdbcTemplate.queryForList(
        "SELECT id FROM m_appselfservice_user WHERE id = ? FOR UPDATE", Long.class, userId);
  }

  /**
   * Stores the request and one pending delivery per target. Call it in a transaction, so a request
   * never exists without its deliveries.
   *
   * @return the id of the request
   * @throws org.springframework.dao.DuplicateKeyException when the folio, or the request id of the
   *     user, already exists
   */
  public Long insert(final SupportRequest request, final Collection<Target> targets) {
    final SupportRequest.Contact contact = request.contact();
    jdbcTemplate.update(
        "INSERT INTO "
            + REQUEST
            + " (folio, request_id, appuser_id, client_id, topic, channel, language_code, subject,"
            + " message, contact_first_name, contact_last_name, contact_email, contact_phone,"
            + " contact_account_no, created_at, created_at_utc)"
            + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        request.folio(),
        request.requestId(),
        request.userId(),
        request.clientId(),
        request.topic().name(),
        request.channel(),
        request.language(),
        request.subject(),
        request.message(),
        contact.firstName(),
        contact.lastName(),
        contact.email(),
        contact.phone(),
        contact.accountNumber(),
        Timestamp.valueOf(request.createdAt()),
        Timestamp.valueOf(request.createdAtUtc()));
    final Long id =
        jdbcTemplate.queryForObject(
            "SELECT id FROM " + REQUEST + " WHERE folio = ?", Long.class, request.folio());
    addDeliveries(id, targets, request.createdAtUtc());
    return id;
  }

  /** One pending delivery per target, due at {@code utc}. */
  public void addDeliveries(
      final Long id, final Collection<Target> targets, final LocalDateTime utc) {
    for (final Target target : targets) {
      jdbcTemplate.update(
          "INSERT INTO "
              + DELIVERY
              + " (support_request_id, target, status, attempts, next_attempt_at)"
              + " VALUES (?, ?, ?, 0, ?)",
          id,
          target.name(),
          Status.PENDING.name(),
          Timestamp.valueOf(utc));
    }
  }

  /** Only for a request without deliveries. */
  public void delete(final Long id) {
    jdbcTemplate.update("DELETE FROM " + REQUEST + " WHERE id = ?", id);
  }

  public Optional<SupportRequest> findById(final Long id) {
    return one("id = ?", id);
  }

  public Optional<SupportRequest> findByRequestId(final Long userId, final String requestId) {
    return one("appuser_id = ? AND request_id = ?", userId, requestId);
  }

  /** Only a request of {@code userId}: a folio alone never opens somebody else's message. */
  public Optional<SupportRequest> findByFolio(final Long userId, final String folio) {
    return one("appuser_id = ? AND folio = ?", userId, folio);
  }

  /** Messages of the user; the chats have their own limit. */
  public int countSince(final Long userId, final LocalDateTime utc) {
    final Integer count =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM "
                + REQUEST
                + " WHERE appuser_id = ? AND topic <> 'CHAT' AND created_at_utc > ?",
            Integer.class,
            userId,
            Timestamp.valueOf(utc));
    return count == null ? 0 : count;
  }

  /** {@code true} once the e-mail to the area left. */
  public boolean isDelivered(final Long requestId) {
    final Integer count =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM "
                + DELIVERY
                + " WHERE support_request_id = ? AND target = ? AND status = ?",
            Integer.class,
            requestId,
            Target.AREA_EMAIL.name(),
            Status.SENT.name());
    return count != null && count > 0;
  }

  /** What has to be sent now, oldest first. */
  public List<SupportDelivery> due(final LocalDateTime utc, final int limit) {
    return deliveries("next_attempt_at <= ?", limit, Timestamp.valueOf(utc));
  }

  public List<SupportDelivery> dueOf(final Long requestId, final LocalDateTime utc) {
    return deliveries(
        "next_attempt_at <= ? AND support_request_id = ?",
        Target.values().length,
        Timestamp.valueOf(utc),
        requestId);
  }

  /**
   * Takes a delivery for this attempt and books the next one. Of two nodes that try at once only
   * one gets {@code true}; if this node dies while sending, the booked attempt takes over.
   */
  public boolean claim(final SupportDelivery delivery, final LocalDateTime nextAttemptUtc) {
    return jdbcTemplate.update(
            "UPDATE "
                + DELIVERY
                + " SET attempts = attempts + 1, next_attempt_at = ?"
                + " WHERE id = ? AND status = ? AND attempts = ?",
            Timestamp.valueOf(nextAttemptUtc),
            delivery.id(),
            Status.PENDING.name(),
            delivery.attempts())
        == 1;
  }

  public void markSent(final Long deliveryId, final LocalDateTime utc) {
    jdbcTemplate.update(
        "UPDATE " + DELIVERY + " SET status = ?, sent_at = ?, last_error = NULL WHERE id = ?",
        Status.SENT.name(),
        Timestamp.valueOf(utc),
        deliveryId);
  }

  public void markError(final Long deliveryId, final String error, final boolean last) {
    jdbcTemplate.update(
        "UPDATE " + DELIVERY + " SET status = ?, last_error = ? WHERE id = ?",
        (last ? Status.FAILED : Status.PENDING).name(),
        error,
        deliveryId);
  }

  private Optional<SupportRequest> one(final String where, final Object... args) {
    return jdbcTemplate
        .query(
            "SELECT " + COLUMNS + " FROM " + REQUEST + " WHERE " + where,
            SupportRequestRepository::toRequest,
            args)
        .stream()
        .findFirst();
  }

  private List<SupportDelivery> deliveries(
      final String where, final int limit, final Object... args) {
    return jdbcTemplate.query(
        "SELECT id, support_request_id, target, attempts FROM "
            + DELIVERY
            + " WHERE status = 'PENDING' AND "
            + where
            + " ORDER BY next_attempt_at, id LIMIT "
            + limit,
        (rs, i) ->
            new SupportDelivery(
                rs.getLong("id"),
                rs.getLong("support_request_id"),
                Target.valueOf(rs.getString("target")),
                rs.getInt("attempts")),
        args);
  }

  private static SupportRequest toRequest(final ResultSet rs, final int row) throws SQLException {
    final long clientId = rs.getLong("client_id");
    final boolean noClient = rs.wasNull();
    return new SupportRequest(
        rs.getLong("id"),
        rs.getString("folio"),
        rs.getString("request_id"),
        rs.getLong("appuser_id"),
        noClient ? null : clientId,
        SupportTopic.valueOf(rs.getString("topic")),
        rs.getString("channel"),
        rs.getString("language_code"),
        rs.getString("subject"),
        rs.getString("message"),
        new SupportRequest.Contact(
            rs.getString("contact_first_name"),
            rs.getString("contact_last_name"),
            rs.getString("contact_email"),
            rs.getString("contact_phone"),
            rs.getString("contact_account_no")),
        rs.getTimestamp("created_at").toLocalDateTime(),
        rs.getTimestamp("created_at_utc").toLocalDateTime());
  }
}
