/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.chat.service;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.selfservice.chat.domain.ChatConversation;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Where each chat lives in Chatwoot ({@code m_selfservice_chat_conversation}). Its folio, its owner
 * and its CRM event are those of a request with the topic {@code CHAT}. The messages are not here.
 */
@Component
@RequiredArgsConstructor
public class ChatConversationRepository {

  private static final String SELECT =
      "SELECT r.id, r.folio, c.inbox_identifier, c.source_id, c.conversation_id, r.created_at"
          + " FROM m_selfservice_chat_conversation c"
          + " JOIN m_selfservice_support_request r ON r.id = c.support_request_id WHERE ";

  private final JdbcTemplate jdbcTemplate;

  public void insert(
      final Long requestId, final String inbox, final String sourceId, final long conversationId) {
    jdbcTemplate.update(
        "INSERT INTO m_selfservice_chat_conversation"
            + " (support_request_id, inbox_identifier, source_id, conversation_id)"
            + " VALUES (?, ?, ?, ?)",
        requestId,
        inbox,
        sourceId,
        conversationId);
  }

  public Optional<ChatConversation> findByRequest(final Long requestId) {
    return one("r.id = ?", requestId);
  }

  /** Only a chat of {@code userId}: a folio alone never opens somebody else's conversation. */
  public Optional<ChatConversation> findByFolio(final Long userId, final String folio) {
    return one("r.appuser_id = ? AND r.folio = ?", userId, folio);
  }

  /** The newest chat of the user started after {@code utc}. */
  public Optional<ChatConversation> findLatest(final Long userId, final LocalDateTime utc) {
    return one(
        "r.appuser_id = ? AND r.created_at_utc > ? ORDER BY r.id DESC LIMIT 1",
        userId,
        Timestamp.valueOf(utc));
  }

  /**
   * Removes the chats of the user that were stored before {@code utc} and never opened, because the
   * node stopped in between.
   */
  public void deleteUnopened(final Long userId, final LocalDateTime utc) {
    jdbcTemplate.update(
        "DELETE FROM m_selfservice_support_request"
            + " WHERE appuser_id = ? AND topic = 'CHAT' AND created_at_utc < ?"
            + " AND NOT EXISTS (SELECT 1 FROM m_selfservice_chat_conversation c"
            + " WHERE c.support_request_id = m_selfservice_support_request.id)",
        userId,
        Timestamp.valueOf(utc));
  }

  /** Chats started after {@code utc}, with those that are being opened right now. */
  public int countSince(final Long userId, final LocalDateTime utc) {
    final Integer count =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM m_selfservice_support_request"
                + " WHERE appuser_id = ? AND topic = 'CHAT' AND created_at_utc > ?",
            Integer.class,
            userId,
            Timestamp.valueOf(utc));
    return count == null ? 0 : count;
  }

  private Optional<ChatConversation> one(final String where, final Object... args) {
    return jdbcTemplate
        .query(
            SELECT + where,
            (rs, i) ->
                new ChatConversation(
                    rs.getLong("id"),
                    rs.getString("folio"),
                    rs.getString("inbox_identifier"),
                    rs.getString("source_id"),
                    rs.getLong("conversation_id"),
                    rs.getTimestamp("created_at").toLocalDateTime()),
            args)
        .stream()
        .findFirst();
  }
}
