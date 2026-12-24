/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.chat.exception;

import java.util.Map;
import org.apache.fineract.selfservice.stepup.exception.StepUpException;

/**
 * Errors of the chat ({@code error.msg.selfservice.chat.*}). It is a {@link StepUpException} so the
 * same mapper renders it.
 */
public final class ChatException extends StepUpException {

  public static final String PREFIX = "error.msg.selfservice.chat.";

  private ChatException(
      final String suffix,
      final int status,
      final String message,
      final Map<String, Object> details) {
    super(details, PREFIX + suffix, status, message);
  }

  /** The tenant has not switched the chat on, or its configuration is not complete. */
  public static ChatException disabled() {
    return new ChatException("disabled", 400, "The chat is not available.", Map.of());
  }

  /** Chatwoot, or the gateway in front of it, did not answer as expected. */
  public static ChatException unavailable() {
    return new ChatException("unavailable", 503, "The chat is not available right now.", Map.of());
  }

  public static ChatException rateLimited(final long retryAfterSeconds) {
    return new ChatException(
        "rate.limited",
        429,
        "Too many conversations. Try again later.",
        Map.of("retryAfterSeconds", retryAfterSeconds));
  }

  /** Unknown folio, or one of another user: the answer is the same for both. */
  public static ChatException notFound() {
    return new ChatException(
        "not.found", 404, "There is no conversation with that folio.", Map.of());
  }
}
