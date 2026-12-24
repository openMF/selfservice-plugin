/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.support.domain;

import java.time.LocalDateTime;

/**
 * A message a user sent to an area of the institution. The contact data is a copy of what the
 * institution had on file at that moment, never what the client application sent.
 *
 * @param requestId identifier the client chose, so a repeated request is not stored twice
 * @param createdAt tenant clock, for people
 * @param createdAtUtc the same moment in UTC, for other systems
 */
public record SupportRequest(
    Long id,
    String folio,
    String requestId,
    Long userId,
    Long clientId,
    SupportTopic topic,
    String channel,
    String language,
    String subject,
    String message,
    Contact contact,
    LocalDateTime createdAt,
    LocalDateTime createdAtUtc) {

  /** Who wrote. {@code email} and {@code phone} are {@code null} when there are none on file. */
  public record Contact(
      String firstName, String lastName, String email, String phone, String accountNumber) {

    public String fullName() {
      return (nullToEmpty(firstName) + " " + nullToEmpty(lastName)).trim();
    }

    private static String nullToEmpty(final String value) {
      return value == null ? "" : value;
    }
  }
}
