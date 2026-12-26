/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.selfservice.shareholder.domain.DeclaredShareholder;
import org.apache.fineract.selfservice.shareholder.domain.Shareholder;
import org.apache.fineract.selfservice.shareholder.domain.Shareholder.Status;
import org.apache.fineract.selfservice.shareholder.domain.ShareholderDocumentKind;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The declared owners of each company ({@code m_selfservice_company_ownership}, {@code
 * m_selfservice_shareholder}) and the files they upload until they are sent. Links, sessions and
 * deliveries use UTC; what people read uses the clock of the tenant.
 */
@Component
@RequiredArgsConstructor
public class ShareholderRepository {

  private static final String OWNERSHIP = "m_selfservice_company_ownership";
  private static final String TABLE = "m_selfservice_shareholder";
  private static final String DOCUMENT = "m_selfservice_shareholder_document";
  private static final String ACTION = "m_selfservice_shareholder_action";

  /** The companies of an office and of the ones below it, as everywhere else in Fineract. */
  private static final String IN_OFFICE =
      "c.office_id IN (SELECT o.id FROM m_office o WHERE o.hierarchy LIKE ?)";

  private static final String SELECT =
      "SELECT s.id, s.folio, s.client_id, c.display_name, s.full_name, s.percentage, s.phone,"
          + " s.email, s.status, s.declared_at, s.invite_status, s.invited_at, s.token_expires_at,"
          + " s.phone_failures, s.kyc_data, s.submission, s.submitted_at, s.correction,"
          + " s.decided_by, s.decided_at, s.decision_note FROM "
          + TABLE
          + " s JOIN m_client c ON c.id = s.client_id WHERE ";

  private final JdbcTemplate jdbcTemplate;

  /** A file: {@code documentId} is set once it is in the documents of the client. */
  public record StoredDocument(
      Long id, ShareholderDocumentKind kind, String mediaType, long size, Long documentId) {}

  /**
   * Something staff did.
   *
   * @param previousEmail the address a new one replaced, {@code null} when it did not change
   */
  public record StaffAction(
      String command, Long staffId, LocalDateTime at, String previousEmail, String note) {}

  /** What the company declared; once per company, in the transaction of its enrolment. */
  public void insertOwnership(
      final Long clientId, final boolean none, final LocalDateTime tenantNow) {
    jdbcTemplate.update(
        "INSERT INTO "
            + OWNERSHIP
            + " (client_id, no_major_shareholders, declared_at) VALUES (?, ?, ?)",
        clientId,
        none,
        Timestamp.valueOf(tenantNow));
  }

  /** {@code true}: declared that nobody has 25 %; empty when it was never asked. */
  public Optional<Boolean> findNoMajorShareholders(final Long clientId) {
    return jdbcTemplate
        .query(
            "SELECT no_major_shareholders FROM " + OWNERSHIP + " WHERE client_id = ?",
            (rs, i) -> rs.getBoolean(1),
            clientId)
        .stream()
        .findFirst();
  }

  /** A declared shareholder, not invited yet; in the transaction of the enrolment. */
  public void insert(
      final Long clientId,
      final String folio,
      final DeclaredShareholder declared,
      final LocalDateTime tenantNow) {
    jdbcTemplate.update(
        "INSERT INTO "
            + TABLE
            + " (folio, client_id, full_name, percentage, phone, email, status, declared_at,"
            + " phone_failures, invite_status, invite_attempts)"
            + " VALUES (?, ?, ?, ?, ?, ?, 'DECLARED', ?, 0, 'WAITING', 0)",
        folio,
        clientId,
        declared.fullName(),
        declared.percentage(),
        declared.phone(),
        declared.email(),
        Timestamp.valueOf(tenantNow));
  }

  /**
   * Finds one for staff.
   *
   * @param hierarchy the one of the office of the staff member
   */
  public Optional<Shareholder> findByFolio(final String folio, final String hierarchy) {
    return list("s.folio = ? AND " + IN_OFFICE, 1, 0, folio, hierarchy + "%").stream().findFirst();
  }

  /** The one whose current link has this hash, also when it is over. */
  public Optional<Shareholder> findByTokenHash(final String hash) {
    return list("s.token_hash = ?", 1, 0, hash).stream().findFirst();
  }

  /** The one with this session, while it is open. */
  public Optional<Shareholder> findBySession(final String hash, final LocalDateTime utc) {
    return list(
            "s.session_hash = ? AND s.session_expires_at > ?", 1, 0, hash, Timestamp.valueOf(utc))
        .stream()
        .findFirst();
  }

  /** The declared shareholders of a company. */
  public List<Shareholder> findByClient(final Long clientId) {
    return list("s.client_id = ?", 100, 0, clientId);
  }

  /** Whether the client exists in the offices the staff member can see. */
  public boolean isVisible(final Long clientId, final String hierarchy) {
    return !jdbcTemplate
        .queryForList(
            "SELECT c.id FROM m_client c WHERE c.id = ? AND " + IN_OFFICE,
            Long.class,
            clientId,
            hierarchy + "%")
        .isEmpty();
  }

  /** A page for staff, oldest first. */
  public List<Shareholder> findByStatus(
      final Status status, final String hierarchy, final int limit, final int offset) {
    return list("s.status = ? AND " + IN_OFFICE, limit, offset, status.name(), hierarchy + "%");
  }

  /**
   * Changes of one person go one after another. Call it before any other read of the transaction:
   * MariaDB and MySQL would go on showing what there was at the first read.
   */
  public void lock(final Long id) {
    jdbcTemplate.queryForList(
        "SELECT id FROM " + TABLE + " WHERE id = ? FOR UPDATE", Long.class, id);
  }

  // Invitations ---------------------------------------------------------------------------------

  /** Books the invitations of the companies whose representative already activated the access. */
  public void releaseActivated(final LocalDateTime utc) {
    jdbcTemplate.update(
        "UPDATE "
            + TABLE
            + " SET invite_status = 'PENDING', invite_next_at = ? WHERE invite_status = 'WAITING'"
            + " AND client_id IN (SELECT m.client_id FROM m_selfservice_user_client_mapping m"
            + " JOIN m_appselfservice_user u ON u.id = m.appuser_id WHERE u.enabled = ?)",
        Timestamp.valueOf(utc),
        true);
  }

  /** Invitations to send now. */
  public List<Long> dueInvitations(final LocalDateTime utc, final int limit) {
    return jdbcTemplate.queryForList(
        "SELECT id FROM "
            + TABLE
            + " WHERE invite_status = 'PENDING' AND invite_next_at <= ? ORDER BY id LIMIT "
            + limit,
        Long.class,
        Timestamp.valueOf(utc));
  }

  /**
   * Takes an invitation: of two nodes at once, only one gets it. Every attempt has a new link, and
   * the previous one stops working.
   *
   * @return which attempt this is, empty when another node has it
   */
  public Optional<Integer> claimInvitation(
      final Long id,
      final String tokenHash,
      final LocalDateTime tokenExpiresAt,
      final LocalDateTime utc,
      final LocalDateTime nextUtc) {
    final int claimed =
        jdbcTemplate.update(
            "UPDATE "
                + TABLE
                + " SET token_hash = ?, token_expires_at = ?, phone_failures = 0,"
                + " invite_attempts = invite_attempts + 1, invite_next_at = ?"
                + " WHERE id = ? AND invite_status = 'PENDING' AND invite_next_at <= ?",
            tokenHash,
            Timestamp.valueOf(tokenExpiresAt),
            Timestamp.valueOf(nextUtc),
            id,
            Timestamp.valueOf(utc));
    return claimed == 0
        ? Optional.empty()
        : jdbcTemplate
            .query(
                "SELECT invite_attempts FROM " + TABLE + " WHERE id = ? AND token_hash = ?",
                (rs, i) -> rs.getInt(1),
                id,
                tokenHash)
            .stream()
            .findFirst();
  }

  /** By its internal id, for any office. */
  public Optional<Shareholder> findById(final Long id) {
    return list("s.id = ?", 1, 0, id).stream().findFirst();
  }

  /** The e-mail went out; it does nothing when the link was replaced meanwhile. */
  public void markInvited(final Long id, final String tokenHash, final LocalDateTime tenantNow) {
    jdbcTemplate.update(
        "UPDATE "
            + TABLE
            + " SET invite_status = 'SENT', invited_at = ?, invite_error = NULL"
            + " WHERE id = ? AND token_hash = ?",
        Timestamp.valueOf(tenantNow),
        id,
        tokenHash);
  }

  /** The e-mail did not go out; it does nothing when the link was replaced meanwhile. */
  public void markInviteError(
      final Long id,
      final String tokenHash,
      final String error,
      final LocalDateTime nextUtc,
      final boolean last) {
    jdbcTemplate.update(
        "UPDATE "
            + TABLE
            + " SET invite_status = ?, invite_error = ?, invite_next_at = ?"
            + " WHERE id = ? AND token_hash = ?",
        last ? "FAILED" : "PENDING",
        error,
        Timestamp.valueOf(nextUtc),
        id,
        tokenHash);
  }

  /** Sends a new link as soon as possible; the one the person has stops working. */
  public void inviteAgain(final Long id, final String email, final LocalDateTime utc) {
    jdbcTemplate.update(
        "UPDATE "
            + TABLE
            + " SET email = ?, token_hash = NULL, token_expires_at = NULL, session_hash = NULL,"
            + " session_expires_at = NULL, phone_failures = 0, invite_status = 'PENDING',"
            + " invite_attempts = 0, invite_next_at = ?, invite_error = NULL WHERE id = ?",
        email,
        Timestamp.valueOf(utc),
        id);
  }

  // What the person does -------------------------------------------------------------------------

  /** Call it with the row locked. */
  public void addPhoneFailure(final Long id) {
    jdbcTemplate.update(
        "UPDATE " + TABLE + " SET phone_failures = phone_failures + 1 WHERE id = ?", id);
  }

  /**
   * One session per person: opening the link again closes the earlier one. Once it was sent, the
   * consents stay as they were then.
   */
  public void openSession(
      final Long id, final String hash, final LocalDateTime expiresAt, final String consents) {
    jdbcTemplate.update(
        "UPDATE "
            + TABLE
            + " SET session_hash = ?, session_expires_at = ?, phone_failures = 0, consents = CASE"
            + " WHEN status IN ('DECLARED', 'IN_PROGRESS') THEN ? ELSE consents END, status = CASE"
            + " WHEN status = 'DECLARED' THEN 'IN_PROGRESS' ELSE status END WHERE id = ?",
        hash,
        Timestamp.valueOf(expiresAt),
        consents,
        id);
  }

  /** Keeps the open session for longer. */
  public void extendSession(final Long id, final LocalDateTime expiresAt) {
    jdbcTemplate.update(
        "UPDATE " + TABLE + " SET session_expires_at = ? WHERE id = ?",
        Timestamp.valueOf(expiresAt),
        id);
  }

  /** Replaces everything captured, JSON by section. Call it with the row locked. */
  public void saveData(final Long id, final String data) {
    jdbcTemplate.update("UPDATE " + TABLE + " SET kyc_data = ? WHERE id = ?", data, id);
  }

  /** Leaves it for staff. Call it with the row locked, once its files are with the client. */
  public void markSubmitted(final Long id, final String submission, final LocalDateTime tenantNow) {
    jdbcTemplate.update(
        "UPDATE "
            + TABLE
            + " SET status = 'SUBMITTED', submission = ?, submitted_at = ?, correction = NULL"
            + " WHERE id = ?",
        submission,
        Timestamp.valueOf(tenantNow),
        id);
  }

  /** The files of a person, without their content. */
  public List<StoredDocument> documents(final Long shareholderId) {
    return jdbcTemplate.query(
        "SELECT id, kind, media_type, file_size, document_id FROM "
            + DOCUMENT
            + " WHERE shareholder_id = ? ORDER BY id",
        (rs, i) ->
            new StoredDocument(
                rs.getLong("id"),
                ShareholderDocumentKind.valueOf(rs.getString("kind")),
                rs.getString("media_type"),
                rs.getLong("file_size"),
                nullableLong(rs, "document_id")),
        shareholderId);
  }

  /** Replaces the file of that kind. Two writes: call it in a transaction with the row locked. */
  public void putDocument(
      final Long shareholderId,
      final ShareholderDocumentKind kind,
      final String mediaType,
      final byte[] content) {
    removeDocument(shareholderId, kind);
    jdbcTemplate.update(
        "INSERT INTO "
            + DOCUMENT
            + " (shareholder_id, kind, media_type, file_size, content) VALUES (?, ?, ?, ?, ?)",
        shareholderId,
        kind.name(),
        mediaType,
        content.length,
        content);
  }

  /** What already reached the documents of the client stays there. */
  public void removeDocument(final Long shareholderId, final ShareholderDocumentKind kind) {
    jdbcTemplate.update(
        "DELETE FROM " + DOCUMENT + " WHERE shareholder_id = ? AND kind = ?",
        shareholderId,
        kind.name());
  }

  /** Of a file that was not sent yet. */
  public byte[] content(final Long documentRowId) {
    return jdbcTemplate
        .query(
            "SELECT content FROM " + DOCUMENT + " WHERE id = ?",
            (rs, i) -> rs.getBytes(1),
            documentRowId)
        .get(0);
  }

  /** The file is in the documents of the client: this copy is no longer needed. */
  public void moveDocument(final Long documentRowId, final Long documentId) {
    jdbcTemplate.update(
        "UPDATE " + DOCUMENT + " SET document_id = ?, content = NULL WHERE id = ?",
        documentId,
        documentRowId);
  }

  /** Files the final answers did not need: they never reach the client, so nothing keeps them. */
  public void removeUnsentDocuments(final Long shareholderId) {
    jdbcTemplate.update(
        "DELETE FROM " + DOCUMENT + " WHERE shareholder_id = ? AND document_id IS NULL",
        shareholderId);
  }

  /**
   * Deletes the data, consents and files of the people who never finished, and the files that were
   * not sent after a correction was asked.
   *
   * @param utc links that ended before this
   * @return how many people had something captured
   */
  public int purgeAbandoned(final LocalDateTime utc) {
    jdbcTemplate.update(
        "DELETE FROM "
            + DOCUMENT
            + " WHERE document_id IS NULL AND shareholder_id IN (SELECT id FROM "
            + TABLE
            + " WHERE status = 'IN_PROGRESS' AND token_expires_at < ?)",
        Timestamp.valueOf(utc));
    return jdbcTemplate.update(
        "UPDATE "
            + TABLE
            + " SET kyc_data = NULL, consents = NULL"
            + " WHERE (kyc_data IS NOT NULL OR consents IS NOT NULL) AND status = 'IN_PROGRESS'"
            + " AND submitted_at IS NULL AND token_expires_at < ?",
        Timestamp.valueOf(utc));
  }

  // Staff ----------------------------------------------------------------------------------------

  /** What staff decided. Call it with the row locked, on a submitted one. */
  public void decide(
      final Long id,
      final Status status,
      final Long staffId,
      final String note,
      final String correction,
      final LocalDateTime tenantNow) {
    jdbcTemplate.update(
        "UPDATE "
            + TABLE
            + " SET status = ?, decided_by = ?, decision_note = ?, correction = ?, decided_at = ?"
            + " WHERE id = ?",
        status.name(),
        staffId,
        note,
        correction,
        Timestamp.valueOf(tenantNow),
        id);
  }

  /** What the person accepted when opening the link, JSON; empty while nobody opened it. */
  public Optional<String> findConsents(final Long id) {
    return jdbcTemplate
        .queryForList("SELECT consents FROM " + TABLE + " WHERE id = ?", String.class, id)
        .stream()
        .filter(Objects::nonNull)
        .findFirst();
  }

  /** Adds to the history of staff, in the transaction of what they did. */
  public void insertAction(final Long shareholderId, final StaffAction action) {
    jdbcTemplate.update(
        "INSERT INTO "
            + ACTION
            + " (shareholder_id, command, staff_id, created_at, previous_email, note)"
            + " VALUES (?, ?, ?, ?, ?, ?)",
        shareholderId,
        action.command(),
        action.staffId(),
        Timestamp.valueOf(action.at()),
        action.previousEmail(),
        action.note());
  }

  /** Oldest first. */
  public List<StaffAction> actions(final Long shareholderId) {
    return jdbcTemplate.query(
        "SELECT command, staff_id, created_at, previous_email, note FROM "
            + ACTION
            + " WHERE shareholder_id = ? ORDER BY id",
        (rs, i) ->
            new StaffAction(
                rs.getString("command"),
                rs.getLong("staff_id"),
                time(rs, "created_at"),
                rs.getString("previous_email"),
                rs.getString("note")),
        shareholderId);
  }

  private List<Shareholder> list(
      final String where, final int limit, final int offset, final Object... args) {
    return jdbcTemplate.query(
        SELECT + where + " ORDER BY s.id LIMIT " + limit + " OFFSET " + offset,
        ShareholderRepository::toShareholder,
        args);
  }

  private static Shareholder toShareholder(final ResultSet rs, final int row) throws SQLException {
    return new Shareholder(
        rs.getLong("id"),
        rs.getString("folio"),
        rs.getLong("client_id"),
        rs.getString("display_name"),
        rs.getString("full_name"),
        rs.getBigDecimal("percentage"),
        rs.getString("phone"),
        rs.getString("email"),
        Status.valueOf(rs.getString("status")),
        time(rs, "declared_at"),
        rs.getString("invite_status"),
        time(rs, "invited_at"),
        time(rs, "token_expires_at"),
        rs.getInt("phone_failures"),
        rs.getString("kyc_data"),
        rs.getString("submission"),
        time(rs, "submitted_at"),
        rs.getString("correction"),
        nullableLong(rs, "decided_by"),
        time(rs, "decided_at"),
        rs.getString("decision_note"));
  }

  private static LocalDateTime time(final ResultSet rs, final String column) throws SQLException {
    final Timestamp value = rs.getTimestamp(column);
    return value == null ? null : value.toLocalDateTime();
  }

  private static Long nullableLong(final ResultSet rs, final String column) throws SQLException {
    final long value = rs.getLong(column);
    return rs.wasNull() ? null : value;
  }
}
