/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.faq.service;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Turns what a person typed in the help search into a short, comparable and anonymous phrase before
 * it is counted: lower case, no accents, no punctuation, single spaces, at most {@link #MAX_LENGTH}
 * characters. E-mail addresses become {@code @} and every run of 3 or more digits becomes {@code
 * #}, so account numbers, CLABEs, card or phone numbers someone pastes by mistake are never stored.
 *
 * <p>Pure Java (no Spring) so it can be unit tested without the platform.
 */
public final class FaqQueryNormalizer {

  public static final int MAX_LENGTH = 80;

  /** Shorter phrases say nothing about what people look for. */
  public static final int MIN_LENGTH = 2;

  private static final Pattern EMAIL = Pattern.compile("\\S+@\\S+");
  private static final Pattern DIGITS = Pattern.compile("\\d[\\d\\s.-]*\\d|\\d");
  private static final Pattern MARKS = Pattern.compile("\\p{M}+");
  private static final Pattern NOT_ALLOWED = Pattern.compile("[^a-z0-9#@ñ ]+");
  private static final Pattern SPACES = Pattern.compile("\\s+");

  private FaqQueryNormalizer() {}

  /** The phrase to count, or {@code null} when nothing meaningful is left. */
  public static String normalize(final String raw) {
    if (raw == null) {
      return null;
    }
    String text = raw.toLowerCase(Locale.ROOT);
    text = EMAIL.matcher(text).replaceAll(" @ ");
    text = maskDigits(text);
    // Keep ñ: decompose, drop accents, then put the tilde of the n back.
    text = text.replace('ñ', '\u0001');
    text = MARKS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD)).replaceAll("");
    text = text.replace('\u0001', 'ñ');
    text = NOT_ALLOWED.matcher(text).replaceAll(" ");
    text = SPACES.matcher(text).replaceAll(" ").trim();
    if (text.length() > MAX_LENGTH) {
      text = text.substring(0, MAX_LENGTH).trim();
    }
    final String letters = text.replace("#", "").replace("@", "").replace(" ", "");
    return letters.length() < MIN_LENGTH ? null : text;
  }

  /** Runs of 3+ digits (spaces, dots or dashes between them included) become a single {@code #}. */
  private static String maskDigits(final String text) {
    final var m = DIGITS.matcher(text);
    final StringBuilder out = new StringBuilder();
    while (m.find()) {
      final long digits = m.group().chars().filter(Character::isDigit).count();
      m.appendReplacement(out, digits >= 3 ? " # " : m.group());
    }
    m.appendTail(out);
    return out.toString();
  }
}
