/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.service;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.random.RandomGenerator;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.selfservice.shareholder.domain.CompanyActivatedEvent;
import org.apache.fineract.selfservice.shareholder.domain.CompanyEnrolledEvent;
import org.apache.fineract.selfservice.shareholder.domain.DeclaredShareholder;
import org.apache.fineract.selfservice.support.domain.SupportFolio;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** Joins the enrolment of a company with the verification of its shareholders. */
@Component
@RequiredArgsConstructor
public class ShareholderEnrollmentListener {

  static final String FOLIO_PREFIX = "ACC";

  private final RandomGenerator random = new SecureRandom();

  private final ShareholderRepository repository;
  private final ShareholderInvitationService invitationService;
  private final TransactionDateUtil transactionDateUtil;

  /**
   * In the transaction of the enrolment: both are stored, or none. Fineract runs a plain {@code
   * EventListener} in another thread, without the tenant and outside of the transaction.
   */
  @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
  public void onEnrolled(final CompanyEnrolledEvent event) {
    // Whole seconds: MySQL rounds a DATETIME.
    final LocalDateTime now =
        transactionDateUtil.getCurrentTenantLocalDateTime().truncatedTo(ChronoUnit.SECONDS);
    repository.insertOwnership(event.clientId(), event.ownership().none(), now);
    for (final DeclaredShareholder shareholder : event.ownership().shareholders()) {
      repository.insert(
          event.clientId(),
          SupportFolio.next(FOLIO_PREFIX, now.toLocalDate(), random),
          shareholder,
          now);
    }
  }

  /**
   * Nobody is written to before the representative confirms the e-mail: otherwise anybody could use
   * the public enrolment to send messages to other people.
   */
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onActivated(final CompanyActivatedEvent event) {
    invitationService.inviteSoon();
  }
}
