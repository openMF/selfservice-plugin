/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.service;

import java.net.URI;
import java.util.Map;
import java.util.Optional;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.selfservice.support.service.SupportSettings;

/**
 * Tenant configuration of the verification of shareholders, read from the external service {@value
 * #SERVICE_NAME}. Off by default.
 *
 * @param enabled invitations are sent and the links work; it also needs an institution name and the
 *     address of the online banking
 * @param portalUrl address of the online banking, without a fragment
 * @param institution commercial name the person reads in the e-mail
 * @param replyTo mailbox that gets the answers to the e-mail, {@code null} for the sender
 * @param linkDays how long a link works
 * @param noticeVersion version of the privacy notice, the same the online banking shows
 */
public record ShareholderSettings(
    boolean enabled,
    String portalUrl,
    String institution,
    String replyTo,
    int linkDays,
    String noticeVersion) {

  public static final String SERVICE_NAME = "SELF_SERVICE_SHAREHOLDERS";

  static final String NOTICE_VERSION = "accionista-2026-12";

  private static final int DEFAULT_DAYS = 7;
  private static final int MAX_DAYS = 30;

  public static ShareholderSettings fromProperties(final Map<String, String> properties) {
    final Optional<String> url =
        SupportSettings.usableUrl(StringUtils.substringBefore(text(properties, "portalUrl"), "#"))
            .map(URI::toString);
    final String institution = OneLine.of(text(properties, "institutionName"));
    final String days = text(properties, "linkDays");
    final int linkDays = days.matches("\\d{1,3}") ? Integer.parseInt(days) : DEFAULT_DAYS;
    return new ShareholderSettings(
        Boolean.parseBoolean(text(properties, "enabled"))
            && url.isPresent()
            && !institution.isEmpty(),
        url.orElse(""),
        institution,
        StringUtils.trimToNull(text(properties, "replyTo")),
        linkDays < 1 || linkDays > MAX_DAYS ? DEFAULT_DAYS : linkDays,
        StringUtils.defaultIfBlank(text(properties, "noticeVersion"), NOTICE_VERSION));
  }

  /**
   * The personal link. The token goes in the fragment, which browsers never send: it stays out of
   * the logs of every server.
   */
  public String link(final String token) {
    return portalUrl + "#accionista/" + token;
  }

  private static String text(final Map<String, String> properties, final String key) {
    return StringUtils.trimToEmpty(properties.get(key));
  }

  /** Text that goes in a subject or in a line of an e-mail. */
  static final class OneLine {
    private OneLine() {}

    static String of(final String value) {
      return StringUtils.trimToEmpty(value).replaceAll("[\\p{Cntrl}\\u2028\\u2029]+", " ").trim();
    }
  }
}
