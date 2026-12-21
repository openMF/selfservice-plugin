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
import java.time.LocalDateTime;
import org.apache.fineract.infrastructure.core.domain.AbstractPersistableCustom;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;

/**
 * A request to authorize one operation with the transaction PIN. It is bound to the user, the
 * session, the operation and the digest of the operation's parameters (FR-04); nothing about the
 * PIN is stored here. {@link #getPublicId()} is the opaque identifier the client sees.
 */
@Entity
@Table(name = "m_selfservice_transaction_authorization_challenge")
public class TransactionAuthorizationChallenge extends AbstractPersistableCustom<Long> {

  @Column(name = "public_id", length = 36, nullable = false, unique = true)
  private String publicId;

  @Column(name = "appuser_id", nullable = false)
  private Long appUserId;

  @Column(name = "session_hash", length = 64, nullable = false)
  private String sessionHash;

  @Enumerated(EnumType.STRING)
  @Column(name = "operation_type", length = 40, nullable = false)
  private StepUpAction operation;

  @Column(name = "payload_hash", length = 64, nullable = false)
  private String payloadHash;

  /** Amount of the operation, {@code null} when it moves no money. */
  @Column(name = "amount", precision = 19, scale = 6)
  private BigDecimal amount;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", length = 30, nullable = false)
  private TransactionAuthorizationStatus status;

  @Column(name = "additional_factor_reason", length = 30)
  private String additionalFactorReason;

  @Column(name = "failed_attempts", nullable = false)
  private int failedAttempts;

  @Column(name = "max_attempts", nullable = false)
  private int maxAttempts;

  @Column(name = "expires_at", nullable = false)
  private LocalDateTime expiresAt;

  @Column(name = "verified_at")
  private LocalDateTime verifiedAt;

  @Column(name = "ip_address", length = 45)
  private String ipAddress;

  /** Display-only details the client sent (JSON object of strings); never part of the binding. */
  @Column(name = "details_json", length = 1000)
  private String detailsJson;

  @Column(name = "created_at", nullable = false)
  private LocalDateTime createdAt;

  @Version
  @Column(name = "version", nullable = false)
  private Long version;

  protected TransactionAuthorizationChallenge() {
    // JPA
  }

  public static TransactionAuthorizationChallenge issue(
      final String publicId,
      final Long appUserId,
      final String sessionHash,
      final StepUpAction operation,
      final String payloadHash,
      final BigDecimal amount,
      final int maxAttempts,
      final LocalDateTime now,
      final LocalDateTime expiresAt,
      final String ipAddress,
      final String detailsJson) {
    final TransactionAuthorizationChallenge challenge = new TransactionAuthorizationChallenge();
    challenge.publicId = publicId;
    challenge.appUserId = appUserId;
    challenge.sessionHash = sessionHash;
    challenge.operation = operation;
    challenge.payloadHash = payloadHash;
    challenge.amount = amount;
    challenge.status = TransactionAuthorizationStatus.PENDING;
    challenge.maxAttempts = maxAttempts;
    challenge.createdAt = now;
    challenge.expiresAt = expiresAt;
    challenge.ipAddress = ipAddress;
    challenge.detailsJson = detailsJson;
    challenge.version = 0L;
    return challenge;
  }

  public boolean isPending() {
    return status == TransactionAuthorizationStatus.PENDING;
  }

  public boolean isAwaitingAdditionalFactor() {
    return status == TransactionAuthorizationStatus.AWAITING_ADDITIONAL_FACTOR;
  }

  public boolean isExpired(final LocalDateTime now) {
    return !now.isBefore(expiresAt);
  }

  public int attemptsRemaining() {
    return Math.max(0, maxAttempts - failedAttempts);
  }

  /**
   * Counts a wrong PIN on this challenge; a challenge never allows more guesses than the policy.
   *
   * @return {@code true} when this failure locked the challenge
   */
  public boolean registerFailedAttempt() {
    failedAttempts++;
    if (failedAttempts >= maxAttempts) {
      status = TransactionAuthorizationStatus.LOCKED;
      return true;
    }
    return false;
  }

  /** The PIN was right but another factor is needed; the user gets a new window to provide it. */
  public void markAwaitingAdditionalFactor(
      final String reason, final LocalDateTime now, final LocalDateTime newExpiresAt) {
    this.status = TransactionAuthorizationStatus.AWAITING_ADDITIONAL_FACTOR;
    this.additionalFactorReason = reason;
    this.verifiedAt = now;
    this.expiresAt = newExpiresAt;
  }

  public void markAuthorized(final LocalDateTime now) {
    this.status = TransactionAuthorizationStatus.AUTHORIZED;
    if (verifiedAt == null) {
      this.verifiedAt = now;
    }
  }

  public void markExpired() {
    this.status = TransactionAuthorizationStatus.EXPIRED;
  }

  public void supersede() {
    this.status = TransactionAuthorizationStatus.SUPERSEDED;
  }

  public String getPublicId() {
    return publicId;
  }

  public Long getAppUserId() {
    return appUserId;
  }

  public String getSessionHash() {
    return sessionHash;
  }

  public StepUpAction getOperation() {
    return operation;
  }

  public String getPayloadHash() {
    return payloadHash;
  }

  public BigDecimal getAmount() {
    return amount;
  }

  public TransactionAuthorizationStatus getStatus() {
    return status;
  }

  public String getAdditionalFactorReason() {
    return additionalFactorReason;
  }

  public String getDetailsJson() {
    return detailsJson;
  }

  public int getFailedAttempts() {
    return failedAttempts;
  }

  public LocalDateTime getExpiresAt() {
    return expiresAt;
  }

  @Override
  public String toString() {
    return "TransactionAuthorizationChallenge[publicId="
        + publicId
        + ", operation="
        + operation
        + ", status="
        + status
        + "]";
  }
}
