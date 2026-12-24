/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.support.service;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.apache.fineract.selfservice.support.domain.SupportRequest;
import org.apache.fineract.selfservice.support.domain.SupportTopic;

/**
 * The event a CRM receives for a request. The format is ours and versioned, not the one of a given
 * CRM: the CRM maps it in its own workflow and finds the person by {@code person.email}.
 */
public final class CrmEvent {

  public static final String TYPE = "support.request.created";
  public static final String CHAT_TYPE = "chat.conversation.started";
  public static final int VERSION = 1;

  private static final Gson GSON =
      new GsonBuilder().serializeNulls().disableHtmlEscaping().create();

  private CrmEvent() {}

  public static String toJson(
      final SupportRequest request, final String tenant, final boolean includeMessage) {
    return toJson(request, tenant, includeMessage, null);
  }

  /**
   * @param conversationId number of the conversation in Chatwoot, only for a chat
   */
  public static String toJson(
      final SupportRequest request,
      final String tenant,
      final boolean includeMessage,
      final Long conversationId) {
    final boolean chat = request.topic() == SupportTopic.CHAT;
    final SupportRequest.Contact contact = request.contact();

    final Map<String, Object> person = new LinkedHashMap<>();
    person.put("email", contact.email());
    person.put("firstName", contact.firstName());
    person.put("lastName", contact.lastName());
    person.put("phone", contact.phone());
    person.put("clientId", request.clientId());
    person.put("accountNumber", contact.accountNumber());

    final Map<String, Object> event = new LinkedHashMap<>();
    event.put("event", chat ? CHAT_TYPE : TYPE);
    event.put("version", VERSION);
    event.put("id", request.folio());
    event.put(
        "occurredAt",
        DateTimeFormatter.ISO_INSTANT.format(request.createdAtUtc().toInstant(ZoneOffset.UTC)));
    event.put("tenant", tenant);
    event.put("folio", request.folio());
    event.put("topic", request.topic().name());
    event.put("topicName", request.topic().label("es"));
    event.put("channel", request.channel());
    event.put("language", request.language());
    event.put("subject", request.subject());
    event.put("message", includeMessage && !chat ? request.message() : null);
    if (chat) {
      event.put("conversationId", conversationId);
    }
    event.put("person", person);
    return GSON.toJson(event);
  }

  /** {@code sha256=<hex>} of {@code <timestamp>.<body>}, so an old event cannot be replayed. */
  public static String signature(final String secret, final String timestamp, final String body) {
    try {
      final Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      return "sha256="
          + HexFormat.of()
              .formatHex(mac.doFinal((timestamp + "." + body).getBytes(StandardCharsets.UTF_8)));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("HMAC-SHA256 is not available", e);
    }
  }
}
