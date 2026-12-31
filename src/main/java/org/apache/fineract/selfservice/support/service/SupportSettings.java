/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.support.service;

import java.net.URI;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.apache.fineract.selfservice.support.domain.SupportTopic;

/**
 * Tenant configuration of the contact requests, read from the external service {@value
 * #SERVICE_NAME}. Off by default: a tenant must set its own mailboxes before customers' messages go
 * anywhere.
 *
 * @param emails mailbox of each area; an area without a valid one is not offered
 * @param acknowledgeCustomer also send the person an e-mail with the folio
 * @param maxPerHour requests one user may send in an hour
 * @param crm where the events go, empty when the CRM is off or its address is not usable
 */
public record SupportSettings(
    boolean enabled,
    Map<SupportTopic, String> emails,
    boolean acknowledgeCustomer,
    int maxPerHour,
    Optional<Crm> crm) {

  public static final String SERVICE_NAME = "SELF_SERVICE_SUPPORT";

  private static final Pattern EMAIL = Pattern.compile("[^\\s@<>,;]+@[^\\s@<>,;]+\\.[^\\s@<>,;]+");

  /**
   * CRM webhook.
   *
   * @param apiKey sent in {@code apiKeyHeader} ({@code Bearer} when it is {@code Authorization});
   *     empty when the endpoint needs none
   * @param secret key of the HMAC-SHA256 signature; empty when the events are not signed
   * @param includeMessage whether the event carries the text of the message or only its folio
   */
  public record Crm(
      URI url, String apiKeyHeader, String apiKey, String secret, boolean includeMessage) {

    /** Never prints the credentials. */
    @Override
    public String toString() {
      return "Crm[url=" + url + "]";
    }
  }

  public static SupportSettings defaults() {
    return fromProperties(Map.of());
  }

  public static SupportSettings fromProperties(final Map<String, String> properties) {
    final Map<SupportTopic, String> emails = new EnumMap<>(SupportTopic.class);
    for (final SupportTopic topic : SupportTopic.values()) {
      if (topic.emailProperty() == null) {
        continue;
      }
      final String email = text(properties, topic.emailProperty());
      if (EMAIL.matcher(email).matches()) {
        emails.put(topic, email);
      }
    }
    return new SupportSettings(
        flag(properties, "enabled", false),
        Map.copyOf(emails),
        flag(properties, "acknowledgeCustomer", true),
        number(properties, "maxPerHour", 5, 1, 100),
        crm(properties));
  }

  /** The mailbox of {@code topic}, empty when requests are off or the area has none. */
  public Optional<String> emailOf(final SupportTopic topic) {
    return enabled ? Optional.ofNullable(emails.get(topic)) : Optional.empty();
  }

  private static Optional<Crm> crm(final Map<String, String> properties) {
    if (!flag(properties, "crmEnabled", false)) {
      return Optional.empty();
    }
    final String header = text(properties, "crmApiKeyHeader");
    return usableUrl(text(properties, "crmUrl"))
        .map(
            url ->
                new Crm(
                    url,
                    header.isEmpty() ? "Authorization" : header,
                    text(properties, "crmApiKey"),
                    text(properties, "crmSecret"),
                    includeMessage(properties)));
  }

  /** Personal data only travels over https; plain http is accepted for a CRM on this machine. */
  public static Optional<URI> usableUrl(final String raw) {
    try {
      final URI uri = URI.create(raw);
      final boolean local = "localhost".equals(uri.getHost()) || "127.0.0.1".equals(uri.getHost());
      final boolean secure = "https".equalsIgnoreCase(uri.getScheme());
      return uri.getHost() != null
              && (secure || (local && "http".equalsIgnoreCase(uri.getScheme())))
          ? Optional.of(uri)
          : Optional.empty();
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }

  private static String text(final Map<String, String> properties, final String key) {
    final String value = properties.get(key);
    return value == null ? "" : value.trim();
  }

  // An unrecognized value must not send message contents to the CRM.
  private static boolean includeMessage(final Map<String, String> properties) {
    final String value = text(properties, "crmIncludeMessage");
    return value.isEmpty() || "true".equalsIgnoreCase(value);
  }

  private static boolean flag(
      final Map<String, String> properties, final String key, final boolean fallback) {
    final String value = text(properties, key);
    return switch (value.toLowerCase(java.util.Locale.ROOT)) {
      case "true" -> true;
      case "false" -> false;
      default -> fallback;
    };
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
