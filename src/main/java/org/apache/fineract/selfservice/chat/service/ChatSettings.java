/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.chat.service;

import java.net.URI;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Tenant configuration of the chat, read from the external service {@value #SERVICE_NAME}. Off by
 * default.
 *
 * @param apiUrl address of Chatwoot, or of the gateway in front of it, without the final slash
 * @param inbox identifier of the API inbox
 * @param hmacToken key of the inbox that proves who the contact is; empty when it is not used
 * @param apiKeyHeader header of {@code apiKey}
 * @param apiKey subscription key of the gateway, empty when it needs none. The client also needs
 *     it, so it reaches the phone: never put an access token of Chatwoot here
 * @param resumeHours for how long an unfinished chat is offered again
 * @param maxPerHour chats one user may start in an hour
 */
public record ChatSettings(
    boolean enabled,
    String apiUrl,
    String inbox,
    String hmacToken,
    String apiKeyHeader,
    String apiKey,
    int resumeHours,
    int maxPerHour) {

  public static final String SERVICE_NAME = "SELF_SERVICE_CHAT";

  private static final Pattern INBOX = Pattern.compile("[A-Za-z0-9_-]{8,100}");
  private static final Pattern HEADER = Pattern.compile("[A-Za-z0-9-]{1,60}");
  private static final Pattern KEY = Pattern.compile("[!-~]{0,900}");
  private static final String GATEWAY_HEADER = "X-Gravitee-Api-Key";

  public static ChatSettings fromProperties(final Map<String, String> properties) {
    final String apiUrl = text(properties, "apiUrl").replaceAll("/+$", "");
    final String inbox = text(properties, "inboxIdentifier");
    final String header = text(properties, "apiKeyHeader");
    final String apiKey = text(properties, "apiKey");
    final boolean complete =
        usable(apiUrl) && INBOX.matcher(inbox).matches() && KEY.matcher(apiKey).matches();
    return new ChatSettings(
        complete && Boolean.parseBoolean(text(properties, "enabled")),
        apiUrl,
        inbox,
        text(properties, "hmacToken"),
        HEADER.matcher(header).matches() ? header : GATEWAY_HEADER,
        apiKey,
        number(properties, "resumeHours", 24, 1, 720),
        number(properties, "maxPerHour", 10, 1, 100));
  }

  /** Never prints the keys. */
  @Override
  public String toString() {
    return "ChatSettings[enabled=" + enabled + "]";
  }

  /** What people write only travels over https; plain http is accepted on this machine. */
  private static boolean usable(final String url) {
    try {
      final URI uri = URI.create(url);
      final boolean local = "localhost".equals(uri.getHost()) || "127.0.0.1".equals(uri.getHost());
      return uri.getHost() != null
          && uri.getRawUserInfo() == null
          && uri.getQuery() == null
          && uri.getFragment() == null
          && ("https".equalsIgnoreCase(uri.getScheme())
              || (local && "http".equalsIgnoreCase(uri.getScheme())));
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  private static String text(final Map<String, String> properties, final String key) {
    final String value = properties.get(key);
    return value == null ? "" : value.trim();
  }

  private static int number(
      final Map<String, String> properties,
      final String key,
      final int fallback,
      final int min,
      final int max) {
    try {
      return Math.max(min, Math.min(max, Integer.parseInt(text(properties, key))));
    } catch (NumberFormatException e) {
      return fallback;
    }
  }
}
