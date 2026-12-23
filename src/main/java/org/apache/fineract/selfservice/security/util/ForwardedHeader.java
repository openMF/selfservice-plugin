/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.security.util;

/** Parsing helpers for the X-Forwarded-For header. */
public final class ForwardedHeader {

  private ForwardedHeader() {}

  /** Returns the trimmed first entry, or null if that entry is missing or blank. */
  public static String firstAddress(final String header) {
    if (header == null) {
      return null;
    }
    final int separator = header.indexOf(',');
    final String first = (separator < 0 ? header : header.substring(0, separator)).trim();
    return first.isEmpty() ? null : first;
  }
}
