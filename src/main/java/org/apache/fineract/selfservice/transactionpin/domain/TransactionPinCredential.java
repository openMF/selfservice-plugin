/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.apache.fineract.infrastructure.core.domain.AbstractPersistableCustom;

/**
 * The transaction PIN of one self-service user: only the Argon2id hash and its pepper version are
 * kept, never the PIN. The wrong-PIN counter lives here, per user, so starting a new challenge, a
 * new session or a restart never resets it (FR-05).
 */
@Entity
@Table(name = "m_selfservice_transaction_pin")
public class TransactionPinCredential extends AbstractPersistableCustom<Long> {

  /** Stored state; {@code TEMPORARILY_LOCKED} and {@code NOT_ENROLLED} are derived. */
  public enum State {
    ACTIVE,
    RESET_REQUIRED,
    DISABLED
  }

  @Column(name = "appuser_id", nullable = false, unique = true)
  private Long appUserId;

  @Column(name = "pin_hash", length = 255, nullable = false)
  private String pinHash;

  @Column(name = "pepper_version", nullable = false)
  private int pepperVersion;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", length = 20, nullable = false)
  private State state;

  @Column(name = "failed_attempts", nullable = false)
  private int failedAttempts;

  @Column(name = "locked_until")
  private LocalDateTime lockedUntil;

  @Column(name = "last_failed_at")
  private LocalDateTime lastFailedAt;

  @Column(name = "enrolled_at", nullable = false)
  private LocalDateTime enrolledAt;

  @Column(name = "changed_at")
  private LocalDateTime changedAt;

  @Column(name = "reset_at")
  private LocalDateTime resetAt;

  /**
   * Raised whenever the PIN is changed or recovered. A grant remembers the version it was issued
   * under, so it can never be used after the PIN changed (AC-14).
   */
  @Column(name = "credential_version", nullable = false)
  private long credentialVersion;

  /** Amount authorized with the PIN on {@link #dailyAmountDate}. */
  @Column(name = "daily_amount", precision = 19, scale = 6, nullable = false)
  private BigDecimal dailyAmount = BigDecimal.ZERO;

  @Column(name = "daily_amount_date")
  private LocalDate dailyAmountDate;

  @Version
  @Column(name = "version", nullable = false)
  private Long version;

  protected TransactionPinCredential() {
    // JPA
  }

  public static TransactionPinCredential enroll(
      final Long appUserId,
      final String pinHash,
      final int pepperVersion,
      final LocalDateTime now) {
    final TransactionPinCredential credential = new TransactionPinCredential();
    credential.appUserId = appUserId;
    credential.pinHash = pinHash;
    credential.pepperVersion = pepperVersion;
    credential.state = State.ACTIVE;
    credential.failedAttempts = 0;
    credential.enrolledAt = now;
    credential.credentialVersion = 1L;
    return credential;
  }

  /** Status as the client sees it at {@code now}. */
  public TransactionPinStatus status(final LocalDateTime now) {
    return switch (state) {
      case RESET_REQUIRED -> TransactionPinStatus.RESET_REQUIRED;
      case DISABLED -> TransactionPinStatus.DISABLED;
      case ACTIVE ->
          isLocked(now) ? TransactionPinStatus.TEMPORARILY_LOCKED : TransactionPinStatus.ACTIVE;
    };
  }

  public boolean isLocked(final LocalDateTime now) {
    return lockedUntil != null && lockedUntil.isAfter(now);
  }

  /** Clears a lock whose time is over, together with the counter that caused it. */
  public void releaseExpiredLock(final LocalDateTime now) {
    if (lockedUntil != null && !lockedUntil.isAfter(now)) {
      lockedUntil = null;
      failedAttempts = 0;
    }
  }

  /**
   * Counts a wrong PIN; locks when the maximum is reached.
   *
   * @return {@code true} if this failure locked the PIN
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

  public int attemptsRemaining(final int maxAttempts) {
    return Math.max(0, maxAttempts - failedAttempts);
  }

  public void registerSuccess() {
    failedAttempts = 0;
    lockedUntil = null;
  }

  /** Amount authorized on {@code day}; a total of another day no longer counts. */
  public BigDecimal dailyAmountOn(final LocalDate day) {
    return day.equals(dailyAmountDate) ? dailyAmount : BigDecimal.ZERO;
  }

  /** Adds an authorized amount to the total of {@code day}. The row must be locked. */
  public void addDailyAmount(final BigDecimal amount, final LocalDate day) {
    dailyAmount = dailyAmountOn(day).add(amount);
    dailyAmountDate = day;
  }

  /** Replaces the hash (change, recovery or a transparent re-hash); the counter starts over. */
  public void replaceHash(final String newHash, final int newPepperVersion) {
    this.pinHash = newHash;
    this.pepperVersion = newPepperVersion;
  }

  public void markChanged(final LocalDateTime now) {
    this.changedAt = now;
    this.state = State.ACTIVE;
    this.credentialVersion++;
    registerSuccess();
  }

  public void markRecovered(final LocalDateTime now) {
    this.resetAt = now;
    this.changedAt = now;
    this.state = State.ACTIVE;
    this.credentialVersion++;
    registerSuccess();
  }

  /** Staff action: the PIN stops working until the user recovers it, and its grants are void. */
  public void markResetRequired() {
    this.state = State.RESET_REQUIRED;
    this.credentialVersion++;
  }

  /** Staff action: the PIN stops working and the user cannot recover it. */
  public void markDisabled() {
    this.state = State.DISABLED;
    this.credentialVersion++;
  }

  public Long getAppUserId() {
    return appUserId;
  }

  public String getPinHash() {
    return pinHash;
  }

  public int getPepperVersion() {
    return pepperVersion;
  }

  public State getState() {
    return state;
  }

  public long getCredentialVersion() {
    return credentialVersion;
  }

  public int getFailedAttempts() {
    return failedAttempts;
  }

  public LocalDateTime getLockedUntil() {
    return lockedUntil;
  }

  public LocalDateTime getEnrolledAt() {
    return enrolledAt;
  }

  public LocalDateTime getChangedAt() {
    return changedAt;
  }

  public LocalDateTime getResetAt() {
    return resetAt;
  }

  /** Never includes the hash. */
  @Override
  public String toString() {
    return "TransactionPinCredential[appUserId="
        + appUserId
        + ", state="
        + state
        + ", failedAttempts="
        + failedAttempts
        + ", lockedUntil="
        + lockedUntil
        + "]";
  }
}
