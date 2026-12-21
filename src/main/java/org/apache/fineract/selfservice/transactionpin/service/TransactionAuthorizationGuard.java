/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.service;

import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;
import org.apache.fineract.selfservice.stepup.exception.StepUpException;
import org.apache.fineract.selfservice.stepup.service.StepUpRequestSupport;
import org.apache.fineract.selfservice.stepup.service.StepUpSessionResolver;
import org.apache.fineract.selfservice.transactionpin.exception.TransactionPinException;
import org.springframework.stereotype.Component;

/**
 * Backend enforcement of the transaction PIN on protected operations (SR-05). It is what the
 * execution paths call, so a client that skips the PIN is refused whatever it sends.
 *
 * <p>Call it inside the operation's transaction, after input validation and right before the
 * operation takes effect: if the operation then fails and rolls back, the consumption rolls back
 * with it.
 */
@Component
@RequiredArgsConstructor
public class TransactionAuthorizationGuard {

  /** Header carrying the single-use authorization token on protected requests. */
  public static final String HEADER = "X-Transaction-Authorization";

  private final TransactionPinService pinService;
  private final TransactionAuthorizationService authorizationService;
  private final PlatformSelfServiceSecurityContext securityContext;
  private final StepUpSessionResolver sessionResolver;

  /** {@code true} when the tenant protects {@code action} with the transaction PIN. */
  public boolean isProtected(final StepUpAction action) {
    return pinService.requiresPin(action);
  }

  /**
   * Requires and consumes a valid authorization when the PIN protects {@code action}.
   *
   * @param payloadHash digest of the REAL request; only evaluated when a check is needed
   * @param amount the real amount, {@code null} when the operation moves no money
   * @return {@code true} when the PIN protects the action (and the request carried a valid grant);
   *     {@code false} when it does not, so the caller applies its other protections
   * @throws TransactionPinException {@code transaction.authorization.required} without a token and
   *     the invalid / expired / consumed / operation.mismatch / additional.factor.required errors
   */
  public boolean requireIfProtected(
      final StepUpAction action,
      final HttpServletRequest request,
      final Supplier<String> payloadHash,
      final BigDecimal amount) {
    if (!isProtected(action)) {
      return false;
    }
    final String sessionHash =
        sessionResolver.sessionHash(request).orElseThrow(StepUpException::sessionRequired);
    final String token =
        token(request).orElseThrow(() -> TransactionPinException.authorizationRequired(action));
    authorizationService.consume(
        token,
        securityContext.authenticatedSelfServiceUser().getId(),
        sessionHash,
        action,
        payloadHash.get(),
        amount,
        StepUpRequestSupport.clientIp(request));
    return true;
  }

  private static Optional<String> token(final HttpServletRequest request) {
    final String value = request == null ? null : request.getHeader(HEADER);
    return StringUtils.isBlank(value) ? Optional.empty() : Optional.of(value.trim());
  }
}
