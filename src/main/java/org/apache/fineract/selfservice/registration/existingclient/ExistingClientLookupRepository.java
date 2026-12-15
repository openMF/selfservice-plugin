/**
 * Licensed to the Apache Software Foundation (ASF) under one or more contributor license
 * agreements. See the NOTICE file distributed with this work for additional information regarding
 * copyright ownership. The ASF licenses this file to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance with the License. You may obtain a
 * copy of the License at
 *
 * <p>http://www.apache.org/licenses/LICENSE-2.0
 *
 * <p>Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either
 * express or implied. See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.fineract.selfservice.registration.existingclient;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;

/**
 * Data access of the existing-client onboarding: reads the client profile and keeps the
 * short-lived attempts in {@code m_selfservice_existing_client_lookup}.
 */
@Component
@RequiredArgsConstructor
public class ExistingClientLookupRepository {

  static final String TABLE = "m_selfservice_existing_client_lookup";

  private static final String CLIENT_SELECT =
      "SELECT c.id, c.account_no, c.legal_form_enum, c.status_enum, c.display_name, c.firstname,"
          + " c.middlename, c.lastname, c.fullname, c.email_address, c.mobile_no,"
          + " c.date_of_birth, cnp.incorporation_date"
          + " FROM m_client c LEFT JOIN m_client_non_person cnp ON cnp.client_id = c.id";

  private static final String LOOKUP_COLUMNS =
      "token, client_id, registration_id, channel, created_at, expires_at, birthdate_failures,"
          + " code_failures, send_count, last_sent_at, birthdate_verified, code_verified,"
          + " consumed, client_ip";

  private final JdbcTemplate jdbcTemplate;

  /**
   * Finds the client whose external id (CURP or RFC, compared without case) and account number
   * both match. Several account-number spellings may be given (as typed, zero padded).
   */
  public Optional<ExistingClientRecord> findClient(String externalId, List<String> accountNumbers) {
    if (accountNumbers.isEmpty()) {
      return Optional.empty();
    }
    String placeholders = String.join(",", accountNumbers.stream().map(a -> "?").toList());
    String sql =
        CLIENT_SELECT
            + " WHERE UPPER(c.external_id) = ? AND c.account_no IN ("
            + placeholders
            + ")";
    Object[] args = new Object[accountNumbers.size() + 1];
    args[0] = externalId;
    for (int i = 0; i < accountNumbers.size(); i++) {
      args[i + 1] = accountNumbers.get(i);
    }
    List<ExistingClientRecord> rows = jdbcTemplate.query(sql, CLIENT_MAPPER, args); // NOSONAR
    return rows.size() == 1 ? Optional.of(rows.get(0)) : Optional.empty();
  }

  public Optional<ExistingClientRecord> findClientById(Long clientId) {
    List<ExistingClientRecord> rows =
        jdbcTemplate.query(CLIENT_SELECT + " WHERE c.id = ?", CLIENT_MAPPER, clientId);
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  public void insert(ExistingClientLookup lookup) {
    jdbcTemplate.update(
        "INSERT INTO "
            + TABLE
            + " ("
            + LOOKUP_COLUMNS
            + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        lookup.getToken(),
        lookup.getClientId(),
        lookup.getRegistrationId(),
        lookup.getChannel(),
        toTimestamp(lookup.getCreatedAt()),
        toTimestamp(lookup.getExpiresAt()),
        lookup.getBirthDateFailures(),
        lookup.getCodeFailures(),
        lookup.getSendCount(),
        toTimestamp(lookup.getLastSentAt()),
        lookup.isBirthDateVerified(),
        lookup.isCodeVerified(),
        lookup.isConsumed(),
        lookup.getClientIp());
  }

  public void update(ExistingClientLookup lookup) {
    jdbcTemplate.update(
        "UPDATE "
            + TABLE
            + " SET registration_id = ?, channel = ?, birthdate_failures = ?, code_failures = ?,"
            + " send_count = ?, last_sent_at = ?, birthdate_verified = ?, code_verified = ?,"
            + " consumed = ? WHERE token = ?",
        lookup.getRegistrationId(),
        lookup.getChannel(),
        lookup.getBirthDateFailures(),
        lookup.getCodeFailures(),
        lookup.getSendCount(),
        toTimestamp(lookup.getLastSentAt()),
        lookup.isBirthDateVerified(),
        lookup.isCodeVerified(),
        lookup.isConsumed(),
        lookup.getToken());
  }

  public Optional<ExistingClientLookup> findByToken(String token) {
    List<ExistingClientLookup> rows =
        jdbcTemplate.query(
            "SELECT id, " + LOOKUP_COLUMNS + " FROM " + TABLE + " WHERE token = ?",
            LOOKUP_MAPPER,
            token);
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  /** Deletes attempts that expired before the given time. */
  public int deleteExpired(LocalDateTime before) {
    return jdbcTemplate.update(
        "DELETE FROM " + TABLE + " WHERE expires_at < ?", toTimestamp(before));
  }

  private static final RowMapper<ExistingClientRecord> CLIENT_MAPPER =
      (ResultSet rs, int rowNum) ->
          new ExistingClientRecord(
              rs.getLong("id"),
              rs.getString("account_no"),
              getInteger(rs, "legal_form_enum"),
              getInteger(rs, "status_enum"),
              rs.getString("display_name"),
              rs.getString("firstname"),
              rs.getString("middlename"),
              rs.getString("lastname"),
              rs.getString("fullname"),
              rs.getString("email_address"),
              rs.getString("mobile_no"),
              toLocalDate(rs.getDate("date_of_birth")),
              toLocalDate(rs.getDate("incorporation_date")));

  private static final RowMapper<ExistingClientLookup> LOOKUP_MAPPER =
      (ResultSet rs, int rowNum) -> {
        ExistingClientLookup lookup = new ExistingClientLookup();
        lookup.setId(rs.getLong("id"));
        lookup.setToken(rs.getString("token"));
        lookup.setClientId(rs.getLong("client_id"));
        long registrationId = rs.getLong("registration_id");
        lookup.setRegistrationId(rs.wasNull() ? null : registrationId);
        lookup.setChannel(rs.getString("channel"));
        lookup.setCreatedAt(toLocalDateTime(rs.getTimestamp("created_at")));
        lookup.setExpiresAt(toLocalDateTime(rs.getTimestamp("expires_at")));
        lookup.setBirthDateFailures(rs.getInt("birthdate_failures"));
        lookup.setCodeFailures(rs.getInt("code_failures"));
        lookup.setSendCount(rs.getInt("send_count"));
        lookup.setLastSentAt(toLocalDateTime(rs.getTimestamp("last_sent_at")));
        lookup.setBirthDateVerified(rs.getBoolean("birthdate_verified"));
        lookup.setCodeVerified(rs.getBoolean("code_verified"));
        lookup.setConsumed(rs.getBoolean("consumed"));
        lookup.setClientIp(rs.getString("client_ip"));
        return lookup;
      };

  private static Integer getInteger(ResultSet rs, String column) throws SQLException {
    int value = rs.getInt(column);
    return rs.wasNull() ? null : value;
  }

  private static LocalDate toLocalDate(Date date) {
    return date == null ? null : date.toLocalDate();
  }

  private static LocalDateTime toLocalDateTime(Timestamp timestamp) {
    return timestamp == null ? null : timestamp.toLocalDateTime();
  }

  private static Timestamp toTimestamp(LocalDateTime value) {
    return value == null ? null : Timestamp.valueOf(value);
  }
}
