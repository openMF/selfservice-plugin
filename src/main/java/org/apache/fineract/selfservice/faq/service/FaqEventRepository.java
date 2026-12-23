/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.faq.service;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.selfservice.faq.data.FaqEventType;
import org.apache.fineract.selfservice.faq.data.FaqStatsData.SearchUsage;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Anonymous help usage events in {@code m_selfservice_faq_event} (one row per event, no user, no
 * IP). Times are UTC.
 */
@Component
@RequiredArgsConstructor
public class FaqEventRepository {

  static final String TABLE = "m_selfservice_faq_event";

  /** Views and «Was this helpful?» answers of one question number. */
  public record QuestionCounts(int number, long views, long helpful, long notHelpful) {}

  private final JdbcTemplate jdbcTemplate;

  public void insert(
      final String channel,
      final FaqEventType type,
      final Integer faqNumber,
      final String query,
      final Integer resultCount,
      final String language,
      final LocalDateTime createdAt) {
    jdbcTemplate.update(
        "INSERT INTO "
            + TABLE
            + " (channel, event_type, faq_number, query_text, result_count, language_code,"
            + " created_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
        channel,
        type.name(),
        faqNumber,
        query,
        resultCount,
        language,
        Timestamp.valueOf(createdAt));
  }

  /** Questions by number of views, most viewed first. */
  public List<QuestionCounts> questionCounts(
      final String channel, final LocalDateTime from, final int limit) {
    return jdbcTemplate.query(
        "SELECT faq_number,"
            + " SUM(CASE WHEN event_type = 'VIEW' THEN 1 ELSE 0 END) AS views,"
            + " SUM(CASE WHEN event_type = 'HELPFUL' THEN 1 ELSE 0 END) AS helpful,"
            + " SUM(CASE WHEN event_type = 'NOT_HELPFUL' THEN 1 ELSE 0 END) AS not_helpful"
            + " FROM "
            + TABLE
            + " WHERE channel = ? AND created_at >= ? AND faq_number IS NOT NULL"
            + " GROUP BY faq_number"
            + " ORDER BY views DESC, faq_number ASC"
            + " LIMIT ?",
        (rs, i) ->
            new QuestionCounts(
                rs.getInt("faq_number"),
                rs.getLong("views"),
                rs.getLong("helpful"),
                rs.getLong("not_helpful")),
        channel,
        Timestamp.valueOf(from),
        limit);
  }

  /**
   * Search phrases, most searched first; with {@code onlyWithoutResults}, only phrases that found
   * nothing at least once, ordered by those misses.
   */
  public List<SearchUsage> searches(
      final String channel,
      final LocalDateTime from,
      final int limit,
      final boolean onlyWithoutResults) {
    final String misses = "SUM(CASE WHEN result_count = 0 THEN 1 ELSE 0 END)";
    return jdbcTemplate.query(
        "SELECT query_text, COUNT(*) AS searches, "
            + misses
            + " AS misses"
            + " FROM "
            + TABLE
            + " WHERE channel = ? AND created_at >= ? AND event_type = 'SEARCH'"
            + " AND query_text IS NOT NULL"
            + " GROUP BY query_text"
            + (onlyWithoutResults ? " HAVING " + misses + " > 0" : "")
            + (onlyWithoutResults
                ? " ORDER BY misses DESC, searches DESC, query_text ASC"
                : " ORDER BY searches DESC, query_text ASC")
            + " LIMIT ?",
        (rs, i) ->
            new SearchUsage(
                rs.getString("query_text"), rs.getLong("searches"), rs.getLong("misses")),
        channel,
        Timestamp.valueOf(from),
        limit);
  }

  /** Removes events older than {@code before}; returns how many. */
  public int deleteOlderThan(final LocalDateTime before) {
    return jdbcTemplate.update(
        "DELETE FROM " + TABLE + " WHERE created_at < ?", Timestamp.valueOf(before));
  }
}
