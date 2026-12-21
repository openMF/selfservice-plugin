/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.stepup.service;

import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;
import org.apache.fineract.selfservice.stepup.domain.StepUpChannel;
import org.apache.fineract.selfservice.stepup.exception.StepUpException;
import org.apache.fineract.selfservice.transactionpin.exception.TransactionPinException;
import org.apache.fineract.selfservice.transactionpin.service.TransactionPinService;
import org.springframework.stereotype.Component;

/**
 * Enforcement point called by the sensitive endpoints (transfers, password change).
 *
 * <p>When step-up is disabled, or the action is not in the tenant's protected list, the guard does
 * nothing, so the API behaves exactly as before. Otherwise the request must carry a valid {@code
 * X-Step-Up-Token} issued for this user, this session, this action and this exact payload; the
 * token is consumed atomically (it works once).
 *
 * <p>Call it inside the caller's transaction, after input validation and business limits and right
 * before the operation takes effect: if the operation then fails and rolls back, the consumption
 * rolls back with it, and an over-limit request never burns an OTP.
 */
@Component
@RequiredArgsConstructor
public class StepUpGuard {

  /** Channels that prove possession; accepted as the additional factor of a PIN operation. */
  static final Set<StepUpChannel> POSSESSION_CHANNELS =
      EnumSet.of(StepUpChannel.SMS, StepUpChannel.EMAIL, StepUpChannel.TOTP);

  private final StepUpSettingsProvider settingsProvider;
  private final StepUpChallengeService challengeService;
  private final PlatformSelfServiceSecurityContext securityContext;
  private final StepUpSessionResolver sessionResolver;
  private final TransactionPinService transactionPinService;

  /**
   * {@code true} when step-up is on for this tenant and protects {@code action}, either through its
   * own list or because the transaction PIN protects it.
   */
  public boolean isProtected(final StepUpAction action) {
    return settingsProvider.current().isProtected(action) || transactionPinService.protects(action);
  }

  /**
   * Requires and consumes a valid step-up grant when {@code action} is protected.
   *
   * @param payloadHash computes the digest of the REAL request (never taken from the client); only
   *     evaluated when a check is actually needed
   * @throws StepUpException {@code stepup.required} without a token, {@code
   *     stepup.session.required} for credential-based (non-session) authentication, {@code
   *     stepup.invalid} for any unknown/expired/used/mismatching token
   */
  public void requireIfProtected(
      final StepUpAction action,
      final HttpServletRequest request,
      final Supplier<String> payloadHash) {
    requireIfProtected(action, request, payloadHash, null);
  }

  /**
   * Like {@link #requireIfProtected(StepUpAction, HttpServletRequest, Supplier)}, for an operation
   * that moves {@code amount}. When the tenant protects {@code action} with the transaction PIN:
   *
   * <ul>
   *   <li>the {@code X-Step-Up-Token} must be the grant of a {@code TRANSACTION_PIN} challenge (a
   *       grant from SMS, e-mail or the authenticator is refused as invalid);
   *   <li>when the amount reaches the tenant threshold, or the PIN was recovered recently, the
   *       request must also carry {@code X-Step-Up-Second-Token}: the grant of an SMS, e-mail or
   *       authenticator challenge for the same action and payload (AC-11).
   * </ul>
   *
   * @param amount the amount of the REAL request, {@code null} when the operation moves no money
   * @throws TransactionPinException {@code transaction.authorization.pin.required} without a token,
   *     {@code transaction.authorization.additional.factor.required} without the second token
   */
  public void requireIfProtected(
      final StepUpAction action,
      final HttpServletRequest request,
      final Supplier<String> payloadHash,
      final BigDecimal amount) {
    if (!isProtected(action)) {
      return;
    }
    final String sessionHash =
        sessionResolver.sessionHash(request).orElseThrow(StepUpException::sessionRequired);
    final boolean pinRequired = transactionPinService.requiresPin(action);
    final String grantToken =
        StepUpRequestSupport.grantToken(request)
            .orElseThrow(
                () ->
                    pinRequired
                        ? TransactionPinException.authorizationRequired(action)
                        : StepUpException.required(action));
    final Long userId = securityContext.authenticatedSelfServiceUser().getId();
    final String ipAddress = StepUpRequestSupport.clientIp(request);
    if (action.managesTransactionPin()) {
      // Managing the PIN is never authorised by the PIN itself (FR-01, FR-07).
      challengeService.consumeGrant(
          grantToken,
          userId,
          sessionHash,
          action,
          payloadHash.get(),
          POSSESSION_CHANNELS,
          ipAddress);
      return;
    }
    if (!pinRequired) {
      challengeService.consumeGrant(
          grantToken, userId, sessionHash, action, payloadHash.get(), ipAddress);
      return;
    }
    final Optional<String> additionalFactor =
        transactionPinService.additionalFactorReason(userId, amount);
    final Optional<String> secondToken =
        additionalFactor.isPresent()
            ? StepUpRequestSupport.secondGrantToken(request)
            : Optional.empty();
    if (additionalFactor.isPresent() && secondToken.isEmpty()) {
      throw TransactionPinException.additionalFactorRequired(action, additionalFactor.get());
    }
    final String hash = payloadHash.get();
    challengeService.consumeGrant(
        grantToken,
        userId,
        sessionHash,
        action,
        hash,
        EnumSet.of(StepUpChannel.TRANSACTION_PIN),
        ipAddress);
    if (secondToken.isPresent()) {
      challengeService.consumeGrant(
          secondToken.get(), userId, sessionHash, action, hash, POSSESSION_CHANNELS, ipAddress);
    }
  }
}
