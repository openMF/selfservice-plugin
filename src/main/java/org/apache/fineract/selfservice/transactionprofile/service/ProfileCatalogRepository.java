/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.service;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileCatalog;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileField;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileOption;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The catalogues of the profile of each tenant ({@code m_selfservice_transaction_profile_option}).
 */
@Component
@RequiredArgsConstructor
public class ProfileCatalogRepository {

  private static final String TABLE = "m_selfservice_transaction_profile_option";
  private static final String COLUMNS =
      "o.field, o.option_key, o.name, o.name_en, o.parent_key, o.min_value, o.max_value, o.active";
  private static final String ACTIVITY = ProfileField.ECONOMIC_ACTIVITY.key();
  private static final int MAX_WORDS = 6;

  private final JdbcTemplate jdbcTemplate;

  public ProfileCatalog load() {
    final List<ProfileOption> options =
        jdbcTemplate
            .query(
                "SELECT "
                    + COLUMNS
                    + " FROM "
                    + TABLE
                    + " o WHERE o.field <> ? ORDER BY o.position, o.id",
                ProfileCatalogRepository::toOption,
                ACTIVITY)
            .stream()
            .flatMap(Optional::stream)
            .toList();
    final boolean hasActivities =
        !jdbcTemplate
            .queryForList(
                "SELECT id FROM " + TABLE + " WHERE field = ? AND active = ? LIMIT 1",
                Long.class,
                ACTIVITY,
                true)
            .isEmpty();
    return new ProfileCatalog(options, hasActivities, this::findActivity);
  }

  /** Activities whose name, code or sector has every word of {@code text}. */
  public List<ProfileOption> searchActivities(final String text, final int limit) {
    final StringBuilder sql =
        new StringBuilder("SELECT ")
            .append(COLUMNS)
            .append(" FROM ")
            .append(TABLE)
            .append(" o JOIN ")
            .append(TABLE)
            .append(" s ON s.field = ? AND s.option_key = o.parent_key")
            .append(" WHERE o.field = ? AND o.active = ? AND s.active = ?");
    final List<Object> args =
        new ArrayList<>(List.of(ProfileField.ACTIVITY_SECTOR.key(), ACTIVITY, true, true));
    Arrays.stream(searchable(text).split(" "))
        .filter(word -> !word.isEmpty())
        .limit(MAX_WORDS)
        .forEach(
            word -> {
              sql.append(" AND (o.search_text LIKE ? OR s.search_text LIKE ?)");
              args.add("%" + word + "%");
              args.add("%" + word + "%");
            });
    sql.append(" ORDER BY o.position, o.id LIMIT ").append(limit);
    return jdbcTemplate
        .query(sql.toString(), ProfileCatalogRepository::toOption, args.toArray())
        .stream()
        .flatMap(Optional::stream)
        .toList();
  }

  /** Every option of a catalogue, also those that are off. */
  public List<ProfileOption> list(final ProfileField field, final int limit, final int offset) {
    return jdbcTemplate
        .query(
            "SELECT "
                + COLUMNS
                + " FROM "
                + TABLE
                + " o WHERE o.field = ? ORDER BY o.position, o.id LIMIT "
                + limit
                + " OFFSET "
                + offset,
            ProfileCatalogRepository::toOption,
            field.key())
        .stream()
        .flatMap(Optional::stream)
        .toList();
  }

  /**
   * Leaves {@code options} as the catalogue of the field, in that order. Those that are not in it
   * are switched off, never deleted: the history needs their names. Call it in a transaction.
   */
  public void replace(final ProfileField field, final List<ProfileOption> options) {
    jdbcTemplate.update("UPDATE " + TABLE + " SET active = ? WHERE field = ?", false, field.key());
    int position = 0;
    for (final ProfileOption option : options) {
      position++;
      final String search =
          searchable(
              option.key()
                  + " "
                  + option.name()
                  + " "
                  + StringUtils.defaultString(option.nameEn()));
      final int updated =
          jdbcTemplate.update(
              "UPDATE "
                  + TABLE
                  + " SET name = ?, name_en = ?, parent_key = ?, min_value = ?, max_value = ?,"
                  + " position = ?, search_text = ?, active = ? WHERE field = ? AND option_key = ?",
              option.name(),
              option.nameEn(),
              option.parentKey(),
              option.min(),
              option.max(),
              position,
              search,
              true,
              field.key(),
              option.key());
      if (updated == 0) {
        jdbcTemplate.update(
            "INSERT INTO "
                + TABLE
                + " (name, name_en, parent_key, min_value, max_value, position, search_text,"
                + " active, field, option_key) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            option.name(),
            option.nameEn(),
            option.parentKey(),
            option.min(),
            option.max(),
            position,
            search,
            true,
            field.key(),
            option.key());
      }
    }
  }

  /** Without accents, capitals or signs, so «Ganadería» is found with «ganaderia». */
  static String searchable(final String text) {
    return Normalizer.normalize(StringUtils.defaultString(text), Normalizer.Form.NFD)
        .replaceAll("\\p{M}+", "")
        .toLowerCase(Locale.ROOT)
        .replaceAll("[^a-z0-9]+", " ")
        .trim();
  }

  private Optional<ProfileOption> findActivity(final String key) {
    return jdbcTemplate
        .query(
            "SELECT " + COLUMNS + " FROM " + TABLE + " o WHERE o.field = ? AND o.option_key = ?",
            ProfileCatalogRepository::toOption,
            ACTIVITY,
            key)
        .stream()
        .flatMap(Optional::stream)
        .findFirst();
  }

  /** Empty for a field that this version does not know. */
  private static Optional<ProfileOption> toOption(final ResultSet rs, final int row)
      throws SQLException {
    final Optional<ProfileField> field = ProfileField.of(rs.getString("field"));
    if (field.isEmpty()) {
      return Optional.empty();
    }
    final BigDecimal min = rs.getBigDecimal("min_value");
    final BigDecimal max = rs.getBigDecimal("max_value");
    return Optional.of(
        new ProfileOption(
            field.get(),
            rs.getString("option_key"),
            rs.getString("name"),
            rs.getString("name_en"),
            rs.getString("parent_key"),
            min,
            max,
            rs.getBoolean("active")));
  }
}
