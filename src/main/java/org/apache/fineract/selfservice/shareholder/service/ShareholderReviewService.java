/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.service;

import com.google.gson.JsonParser;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.selfservice.shareholder.domain.Shareholder;
import org.apache.fineract.selfservice.shareholder.domain.Shareholder.Status;
import org.apache.fineract.selfservice.shareholder.exception.ShareholderException;
import org.apache.fineract.selfservice.shareholder.service.ShareholderRepository.StaffAction;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** What staff do with a shareholder. */
@Service
@RequiredArgsConstructor
public class ShareholderReviewService {

  /** Commands of the API. */
  public enum Command {
    /** A new link, to the same address or to a corrected one. */
    RESEND,
    /** The person has to correct something; the note is shown to them. */
    RETURN,
    APPROVE,
    /** The note is only for staff. */
    REJECT
  }

  private final ShareholderRepository repository;
  private final ShareholderInvitationService invitationService;
  private final TransactionDateUtil transactionDateUtil;
  private final TransactionTemplate transactionTemplate;

  /**
   * What staff send with a command.
   *
   * @param email corrected address for {@code RESEND}, {@code null} to keep the one it has
   * @param submittedAt legacy timestamp check for older clients
   * @param submissionVersion version from the reviewed submission, if supplied
   */
  public record Details(String email, String note, String submittedAt, String submissionVersion) {}

  private static boolean matchesReview(Shareholder locked, Details details) {
    if (details.submissionVersion() != null) {
      if (locked.submission() == null) {
        return false;
      }
      final var version =
          JsonParser.parseString(locked.submission()).getAsJsonObject().get("version");
      return version != null && details.submissionVersion().equals(version.getAsString());
    }
    return details.submittedAt() == null
        || details.submittedAt().equals(String.valueOf(locked.submittedAt()));
  }

  /**
   * Runs a command and records who did it.
   *
   * @param hierarchy of the office of the staff member: the others do not exist for them
   * @return the shareholder as it is now
   */
  public Shareholder run(
      final String folio,
      final String hierarchy,
      final Command command,
      final Long staffId,
      final Details details) {
    // Before the transaction: on MariaDB a read before the lock would freeze what is seen after it.
    final Long id =
        repository.findByFolio(folio, hierarchy).orElseThrow(ShareholderException::notFound).id();
    final String email = command == Command.RESEND ? details.email() : null;
    final Shareholder changed =
        transactionTemplate.execute(
            status -> {
              repository.lock(id);
              final Shareholder locked = repository.findById(id).orElseThrow();
              final boolean allowed =
                  command == Command.RESEND
                      ? locked.status().isOpen()
                      : locked.status() == Status.SUBMITTED;
              // While the company is not active nobody is written to.
              if (!allowed || "WAITING".equals(locked.inviteStatus())) {
                throw ShareholderException.badState(locked.status().name());
              }
              if (command != Command.RESEND && !matchesReview(locked, details)) {
                throw ShareholderException.changed();
              }
              apply(locked, command, staffId, email, details.note());
              repository.insertAction(
                  locked.id(),
                  new StaffAction(
                      command.name(),
                      staffId,
                      tenantNow(),
                      email == null || email.equals(locked.email()) ? null : locked.email(),
                      details.note()));
              return repository.findById(locked.id()).orElseThrow();
            });
    if (command == Command.RESEND || command == Command.RETURN) {
      invitationService.inviteSoon();
    }
    return changed;
  }

  private void apply(
      final Shareholder shareholder,
      final Command command,
      final Long staffId,
      final String email,
      final String note) {
    switch (command) {
      case RESEND ->
          repository.inviteAgain(
              shareholder.id(), email == null ? shareholder.email() : email, now());
      case RETURN -> {
        repository.decide(shareholder.id(), Status.IN_PROGRESS, staffId, null, note, tenantNow());
        repository.inviteAgain(shareholder.id(), shareholder.email(), now());
      }
      case APPROVE ->
          repository.decide(shareholder.id(), Status.APPROVED, staffId, note, null, tenantNow());
      case REJECT ->
          repository.decide(shareholder.id(), Status.REJECTED, staffId, note, null, tenantNow());
    }
  }

  private LocalDateTime tenantNow() {
    return transactionDateUtil.getCurrentTenantLocalDateTime().truncatedTo(ChronoUnit.SECONDS);
  }

  private static LocalDateTime now() {
    return LocalDateTime.now(ZoneOffset.UTC);
  }
}
