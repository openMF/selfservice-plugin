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
import java.time.LocalDateTime;
import org.apache.fineract.infrastructure.core.domain.AbstractPersistableCustom;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;

/**
 * The single-use authorization issued after a verified PIN (SR-04). Only the SHA-256 digest of the
 * token is stored. It is bound to the user, session, operation, payload digest and the version of
 * the PIN credential it was issued under, so changing or recovering the PIN voids it.
 */
@Entity
@Table(name = "m_selfservice_transaction_authorization_grant")
public class TransactionAuthorizationGrant extends AbstractPersistableCustom<Long> {

  /** State of a grant. */
  public enum Status {
    ISSUED,
    CONSUMED,
    REVOKED
  }

  @Column(name = "challenge_id", nullable = false)
  private Long challengeId;

  @Column(name = "appuser_id", nullable = false)
  private Long appUserId;

  @Column(name = "session_hash", length = 64, nullable = false)
  private String sessionHash;

  @Enumerated(EnumType.STRING)
  @Column(name = "operation_type", length = 40, nullable = false)
  private StepUpAction operation;

  @Column(name = "payload_hash", length = 64, nullable = false)
  private String payloadHash;

  @Column(name = "grant_hash", length = 64, nullable = false, unique = true)
  private String grantHash;

  @Column(name = "credential_version", nullable = false)
  private long credentialVersion;

  /** {@code true} when an SMS, e-mail or authenticator grant was also consumed. */
  @Column(name = "additional_factor_verified", nullable = false)
  private boolean additionalFactorVerified;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", length = 20, nullable = false)
  private Status status;

  @Column(name = "expires_at", nullable = false)
  private LocalDateTime expiresAt;

  @Column(name = "consumed_at")
  private LocalDateTime consumedAt;

  @Column(name = "created_at", nullable = false)
  private LocalDateTime createdAt;

  @Version
  @Column(name = "version", nullable = false)
  private Long version;

  protected TransactionAuthorizationGrant() {
    // JPA
  }

  public static TransactionAuthorizationGrant issue(
      final TransactionAuthorizationChallenge challenge,
      final String grantHash,
      final long credentialVersion,
      final boolean additionalFactorVerified,
      final LocalDateTime now,
      final LocalDateTime expiresAt) {
    final TransactionAuthorizationGrant grant = new TransactionAuthorizationGrant();
    grant.challengeId = challenge.getId();
    grant.appUserId = challenge.getAppUserId();
    grant.sessionHash = challenge.getSessionHash();
    grant.operation = challenge.getOperation();
    grant.payloadHash = challenge.getPayloadHash();
    grant.grantHash = grantHash;
    grant.credentialVersion = credentialVersion;
    grant.additionalFactorVerified = additionalFactorVerified;
    grant.status = Status.ISSUED;
    grant.createdAt = now;
    grant.expiresAt = expiresAt;
    grant.version = 0L;
    return grant;
  }

  /** {@code true} when this grant is live and was issued for exactly this request. */
  public boolean isUsableFor(
      final Long userId,
      final String session,
      final StepUpAction action,
      final String payload,
      final LocalDateTime now) {
    return status == Status.ISSUED
        && appUserId.equals(userId)
        && sessionHash.equals(session)
        && operation == action
        && payloadHash.equals(payload)
        && expiresAt.isAfter(now);
  }

  public Long getChallengeId() {
    return challengeId;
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

  public long getCredentialVersion() {
    return credentialVersion;
  }

  public boolean isAdditionalFactorVerified() {
    return additionalFactorVerified;
  }

  public Status getStatus() {
    return status;
  }

  public LocalDateTime getExpiresAt() {
    return expiresAt;
  }

  /** Never includes the hash. */
  @Override
  public String toString() {
    return "TransactionAuthorizationGrant[appUserId="
        + appUserId
        + ", operation="
        + operation
        + ", status="
        + status
        + "]";
  }
}
