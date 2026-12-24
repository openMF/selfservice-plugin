/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.exception;

import java.util.Map;
import org.apache.fineract.selfservice.stepup.exception.StepUpException;

/**
 * Errors of the transaction profile ({@code error.msg.selfservice.transactionprofile.*}). It is a
 * {@link StepUpException} so the same mapper renders it.
 */
public final class ProfileException extends StepUpException {

  public static final String PREFIX = "error.msg.selfservice.transactionprofile.";

  private ProfileException(
      final String suffix,
      final int status,
      final String message,
      final Map<String, Object> details) {
    super(details, PREFIX + suffix, status, message);
  }

  /** The tenant has not switched it on. */
  public static ProfileException disabled() {
    return new ProfileException(
        "disabled", 400, "The transaction profile is not available.", Map.of());
  }

  /** The user has no client. */
  public static ProfileException noClient() {
    return new ProfileException("no.client", 400, "This user has no client.", Map.of());
  }

  /** Neither the transaction PIN nor the verification codes are on: nobody could confirm it. */
  public static ProfileException authenticationUnavailable() {
    return new ProfileException(
        "authentication.unavailable",
        400,
        "The update needs the transaction PIN or a verification code, and both are off.",
        Map.of());
  }

  public static ProfileException unchanged() {
    return new ProfileException("unchanged", 400, "Nothing is different.", Map.of());
  }

  /** An earlier update is still being reviewed. */
  public static ProfileException pending(final String folio) {
    return new ProfileException(
        "pending", 409, "An earlier update is still being reviewed.", Map.of("folio", folio));
  }

  public static ProfileException rateLimited(final long retryAfterSeconds) {
    return new ProfileException(
        "rate.limited",
        429,
        "Too many updates. Try again later.",
        Map.of("retryAfterSeconds", retryAfterSeconds));
  }

  public static ProfileException notFound() {
    return new ProfileException("not.found", 404, "Not found.", Map.of());
  }

  /** An economic activity names a sector that is not in the catalogue. */
  public static ProfileException unknownSector(final String key) {
    return new ProfileException(
        "sector.unknown", 400, "Load the sector first: " + key, Map.of("parentKey", key));
  }

  /** Somebody already decided it. */
  public static ProfileException notPending() {
    return new ProfileException(
        "not.pending", 409, "The update is no longer waiting for a review.", Map.of());
  }
}
