/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.support.exception;

import java.util.Map;
import org.apache.fineract.selfservice.stepup.exception.StepUpException;

/**
 * Errors of the contact requests ({@code error.msg.selfservice.support.*}). It is a {@link
 * StepUpException} so the same mapper renders it: Fineract error body and {@code Retry-After} on
 * 429.
 */
public final class SupportException extends StepUpException {

  public static final String PREFIX = "error.msg.selfservice.support.";

  private SupportException(
      final String suffix,
      final int status,
      final String message,
      final Map<String, Object> details) {
    super(details, PREFIX + suffix, status, message);
  }

  /** Requests are off for the tenant, or this area has no mailbox. */
  public static SupportException unavailable() {
    return new SupportException(
        "unavailable", 400, "This area does not receive requests from the app.", Map.of());
  }

  public static SupportException rateLimited(final long retryAfterSeconds) {
    return new SupportException(
        "rate.limited",
        429,
        "Too many requests. Try again later.",
        Map.of("retryAfterSeconds", retryAfterSeconds));
  }

  /** Unknown folio, or one of another user: the answer is the same for both. */
  public static SupportException notFound() {
    return new SupportException("not.found", 404, "There is no request with that folio.", Map.of());
  }
}
