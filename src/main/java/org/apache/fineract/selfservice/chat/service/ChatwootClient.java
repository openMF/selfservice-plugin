/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.chat.service;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.apache.fineract.selfservice.support.domain.SupportRequest;
import org.springframework.stereotype.Component;

/**
 * Opens conversations with the client API of Chatwoot ({@code /public/api/v1/inboxes}). Only this
 * step is done here, because it needs the key that proves who the person is; the messages go from
 * the client to Chatwoot.
 */
@Component
public class ChatwootClient {

  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
  private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(12);
  private static final Gson GSON = new Gson();

  private final HttpClient http =
      HttpClient.newBuilder()
          .connectTimeout(CONNECT_TIMEOUT)
          .followRedirects(HttpClient.Redirect.NEVER)
          .build();

  /** A new conversation: the contact made for it and its number. */
  public record Opened(String sourceId, long conversationId) {
    /** Never prints the contact: it opens the conversation. */
    @Override
    public String toString() {
      return "Opened[conversationId=" + conversationId + "]";
    }
  }

  /**
   * @param identifier stable id of the person, so all their conversations belong to one contact
   * @throws IOException when Chatwoot does not answer as expected; the message never holds the body
   *     or the keys
   */
  public Opened open(
      final ChatSettings settings,
      final String identifier,
      final SupportRequest.Contact person,
      final String folio)
      throws IOException, InterruptedException {
    final Map<String, Object> contact = new LinkedHashMap<>();
    contact.put("identifier", identifier);
    if (!settings.hmacToken().isEmpty()) {
      contact.put("identifier_hash", hash(settings.hmacToken(), identifier));
    }
    contact.put("name", person.fullName());
    if (person.email() != null) {
      contact.put("email", person.email());
    }
    final String inbox = settings.apiUrl() + "/public/api/v1/inboxes/" + encode(settings.inbox());
    final String sourceId =
        text(post(settings, inbox + "/contacts", contact, "contact"), "source_id");
    final JsonObject conversation =
        post(
            settings,
            inbox + "/contacts/" + encode(sourceId) + "/conversations",
            Map.of("custom_attributes", Map.of("folio", folio)),
            "conversation");
    try {
      return new Opened(sourceId, Long.parseLong(text(conversation, "id")));
    } catch (NumberFormatException e) {
      throw new IOException("Unexpected conversation id");
    }
  }

  /** Address of a conversation for the client; it adds {@code /messages}. */
  public static String conversationUrl(
      final String apiUrl, final String inbox, final String sourceId, final long conversationId) {
    return apiUrl
        + "/public/api/v1/inboxes/"
        + encode(inbox)
        + "/contacts/"
        + encode(sourceId)
        + "/conversations/"
        + conversationId;
  }

  private JsonObject post(
      final ChatSettings settings, final String url, final Object body, final String step)
      throws IOException, InterruptedException {
    final HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create(url))
            .timeout(REQUEST_TIMEOUT)
            .header("Content-Type", "application/json; charset=utf-8")
            .header("Accept", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(body), StandardCharsets.UTF_8));
    if (!settings.apiKey().isEmpty()) {
      request.header(settings.apiKeyHeader(), settings.apiKey());
    }
    final HttpResponse<String> response =
        http.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    if (response.statusCode() < 200 || response.statusCode() > 299) {
      throw new IOException("Creating the " + step + ": HTTP " + response.statusCode());
    }
    try {
      return JsonParser.parseString(response.body()).getAsJsonObject();
    } catch (RuntimeException e) {
      throw new IOException("Creating the " + step + ": the answer is not the expected JSON");
    }
  }

  private static String text(final JsonObject json, final String name) throws IOException {
    if (!json.has(name) || !json.get(name).isJsonPrimitive()) {
      throw new IOException("The answer has no " + name);
    }
    return json.get(name).getAsString();
  }

  private static String encode(final String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }

  /** Identity validation of Chatwoot: hex HMAC-SHA256 of the identifier. */
  static String hash(final String key, final String identifier) {
    try {
      final Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      return HexFormat.of().formatHex(mac.doFinal(identifier.getBytes(StandardCharsets.UTF_8)));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("HMAC-SHA256 is not available", e);
    }
  }
}
