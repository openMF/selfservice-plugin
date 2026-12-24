/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.chat.domain;

import java.time.LocalDateTime;

/**
 * A chat of a user, as the client needs it to go on talking.
 *
 * @param requestId id of the request that holds its folio
 * @param sourceId contact of Chatwoot made for this chat only: whoever has it can read and write in
 *     it, and in no other
 * @param conversationId number of the conversation in Chatwoot
 * @param startedAt tenant clock
 */
public record ChatConversation(
    Long requestId,
    String folio,
    String inbox,
    String sourceId,
    long conversationId,
    LocalDateTime startedAt) {

  /** Never prints the contact: it opens the conversation. */
  @Override
  public String toString() {
    return "ChatConversation[folio=" + folio + "]";
  }
}
