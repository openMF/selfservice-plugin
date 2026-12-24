/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.support.service;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Component;

/**
 * Posts an event to the CRM webhook of the tenant. Redirects are not followed, so the credentials
 * only reach the configured address. The event id is repeated in every attempt: the CRM can ignore
 * an event it already has.
 */
@Component
public class CrmWebhookClient {

  static final String ID_HEADER = "X-Webhook-Id";
  static final String TIMESTAMP_HEADER = "X-Webhook-Timestamp";
  static final String SIGNATURE_HEADER = "X-Webhook-Signature";

  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
  private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);

  private final HttpClient http =
      HttpClient.newBuilder()
          .connectTimeout(CONNECT_TIMEOUT)
          .followRedirects(HttpClient.Redirect.NEVER)
          .build();

  /**
   * @throws IOException when the CRM does not answer or does not answer 2xx; the message never
   *     holds the body or the credentials
   */
  public void send(final SupportSettings.Crm crm, final String eventId, final String body)
      throws IOException, InterruptedException {
    final String timestamp = String.valueOf(Instant.now().getEpochSecond());
    final HttpRequest.Builder request =
        HttpRequest.newBuilder(crm.url())
            .timeout(REQUEST_TIMEOUT)
            .header("Content-Type", "application/json; charset=utf-8")
            .header("Accept", "application/json")
            .header("User-Agent", "mifos-selfservice-plugin")
            .header(ID_HEADER, eventId)
            .header(TIMESTAMP_HEADER, timestamp)
            .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
    if (!crm.apiKey().isEmpty()) {
      final boolean bearer = "Authorization".equalsIgnoreCase(crm.apiKeyHeader());
      try {
        request.header(crm.apiKeyHeader(), (bearer ? "Bearer " : "") + crm.apiKey());
      } catch (IllegalArgumentException e) {
        // The original message repeats the value: it would end in the log and in the database.
        throw new IOException("The API key or its header has characters that are not allowed");
      }
    }
    if (!crm.secret().isEmpty()) {
      request.header(SIGNATURE_HEADER, CrmEvent.signature(crm.secret(), timestamp, body));
    }
    final int status =
        http.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    if (status < 200 || status > 299) {
      throw new IOException("The webhook answered HTTP " + status);
    }
  }
}
