/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.support.domain;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.random.RandomGenerator;
import java.util.regex.Pattern;

/**
 * Tracking number of a request, for example {@code UNE-20261224-7K3M9Q}: area, date and six random
 * characters without the ones people confuse (I, L, O, U). It is not a sequence, so it does not
 * reveal how many requests there are.
 */
public final class SupportFolio {

  public static final Pattern FORMAT = Pattern.compile("[A-Z]{3,4}-\\d{8}-[0-9A-HJKMNP-TV-Z]{6}");

  private static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
  private static final int RANDOM_LENGTH = 6;

  private SupportFolio() {}

  public static String next(
      final SupportTopic topic, final LocalDate date, final RandomGenerator random) {
    return next(topic.folioPrefix(), date, random);
  }

  /** For what is not a contact request; {@code prefix} has three or four capital letters. */
  public static String next(
      final String prefix, final LocalDate date, final RandomGenerator random) {
    final StringBuilder folio =
        new StringBuilder(prefix)
            .append('-')
            .append(date.format(DateTimeFormatter.BASIC_ISO_DATE))
            .append('-');
    for (int i = 0; i < RANDOM_LENGTH; i++) {
      folio.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
    }
    return folio.toString();
  }

  public static boolean isValid(final String folio) {
    return folio != null && FORMAT.matcher(folio).matches();
  }
}
