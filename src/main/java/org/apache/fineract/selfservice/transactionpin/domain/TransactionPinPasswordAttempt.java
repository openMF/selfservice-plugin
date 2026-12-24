/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.LocalDateTime;
import org.apache.fineract.infrastructure.core.domain.AbstractPersistableCustom;

/**
 * Wrong account passwords entered when enrolling or changing the transaction PIN, per user. Kept in
 * the database (not in memory) so the limit holds across nodes and restarts, and read under a row
 * lock so parallel guesses cannot all slip under it. Holds no password and no hash.
 */
@Entity
@Table(name = "m_selfservice_transaction_pin_password_attempt")
public class TransactionPinPasswordAttempt extends AbstractPersistableCustom<Long> {

  @Column(name = "appuser_id", nullable = false, unique = true)
  private Long appUserId;

  @Column(name = "failed_attempts", nullable = false)
  private int failedAttempts;

  @Column(name = "locked_until")
  private LocalDateTime lockedUntil;

  @Column(name = "last_failed_at")
  private LocalDateTime lastFailedAt;

  @Version
  @Column(name = "version", nullable = false)
  private Long version;

  protected TransactionPinPasswordAttempt() {
    // JPA
  }

  public static TransactionPinPasswordAttempt forUser(final Long appUserId) {
    final TransactionPinPasswordAttempt attempt = new TransactionPinPasswordAttempt();
    attempt.appUserId = appUserId;
    attempt.version = 0L;
    return attempt;
  }

  public boolean isLocked(final LocalDateTime now) {
    return lockedUntil != null && now.isBefore(lockedUntil);
  }

  /** A lock that has run out starts the count again. */
  public void releaseExpiredLock(final LocalDateTime now) {
    if (lockedUntil != null && !now.isBefore(lockedUntil)) {
      lockedUntil = null;
      failedAttempts = 0;
    }
  }

  /**
   * @return {@code true} when this failure locked the re-authentication
   */
  public boolean registerFailure(
      final LocalDateTime now, final int maxAttempts, final int lockoutSeconds) {
    failedAttempts++;
    lastFailedAt = now;
    if (failedAttempts >= maxAttempts) {
      lockedUntil = now.plusSeconds(lockoutSeconds);
      return true;
    }
    return false;
  }

  public void registerSuccess() {
    failedAttempts = 0;
    lockedUntil = null;
  }

  public Long getAppUserId() {
    return appUserId;
  }

  public int getFailedAttempts() {
    return failedAttempts;
  }

  public LocalDateTime getLockedUntil() {
    return lockedUntil;
  }

  @Override
  public String toString() {
    return "TransactionPinPasswordAttempt[userId="
        + appUserId
        + ", failedAttempts="
        + failedAttempts
        + "]";
  }
}
