/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.faq.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.fineract.selfservice.faq.data.FaqItemData;

/**
 * Builds the frequently asked questions of a channel from the tenant's message templates ({@code
 * m_template}), the same table the notifications use, so each tenant edits its answers with the
 * Fineract template API when limits, fees or features change.
 *
 * <p>Template names: {@code SELF_SERVICE_<CHANNEL>_FAQ_QUESTION_<n>} and {@code
 * SELF_SERVICE_<CHANNEL>_FAQ_RESPONSE_<n>}, for example {@code SELF_SERVICE_MOBILE_FAQ_QUESTION_1}.
 * The unsuffixed pair is Spanish (es-MX, the product default); a language variant adds {@code
 * _<LANG>} ({@code ..._QUESTION_1_EN}) and is preferred when the caller asks for that language.
 * Only complete pairs are published, ordered by {@code <n>}. A pair whose text is blank is hidden,
 * so a tenant can retire a question by emptying it.
 *
 * <p>Pure Java (no Spring) so it can be unit tested without the platform.
 */
public final class FaqCatalog {

  /** Default channel of the mobile app. */
  public static final String MOBILE = "MOBILE";

  /** Accepted channel spelling: upper case letters and underscores. */
  public static final Pattern CHANNEL = Pattern.compile("^[A-Z][A-Z_]{1,19}$");

  private static final Pattern NAME =
      Pattern.compile(
          "^SELF_SERVICE_([A-Z][A-Z_]{1,19})_FAQ_(QUESTION|RESPONSE)_(\\d{1,4})(?:_([A-Z]{2}))?$");

  /** A template as stored: its name and text. */
  public record Entry(String name, String text) {}

  private FaqCatalog() {}

  /**
   * Two-letter upper case language of a locale such as {@code es_MX}, {@code en-US} or {@code en};
   * {@code null} when blank.
   */
  public static String language(final String locale) {
    if (locale == null) {
      return null;
    }
    final String language = locale.trim().split("[_-]", -1)[0];
    return language.length() == 2 ? language.toUpperCase(Locale.ROOT) : null;
  }

  /** Public key of a question (stable across languages), e.g. {@code MOBILE_3}. */
  public static String key(final String channel, final int number) {
    return channel + "_" + number;
  }

  /**
   * The questions of {@code channel} in {@code language} (falls back to the unsuffixed Spanish
   * text, question and answer separately), ordered by number.
   */
  public static List<FaqItemData> build(
      final Iterable<Entry> templates, final String channel, final String language) {
    // number -> (QUESTION|RESPONSE) -> (language or "" for the base) -> text
    final Map<Integer, Map<String, Map<String, String>>> byNumber = new TreeMap<>();
    for (final Entry entry : templates) {
      if (entry == null || entry.name() == null) {
        continue;
      }
      final Matcher m = NAME.matcher(entry.name());
      if (!m.matches() || !m.group(1).equals(channel)) {
        continue;
      }
      final int number = Integer.parseInt(m.group(3));
      final String part = m.group(2);
      final String lang = m.group(4) == null ? "" : m.group(4);
      byNumber
          .computeIfAbsent(number, n -> new HashMap<>())
          .computeIfAbsent(part, p -> new HashMap<>())
          .put(lang, entry.text());
    }

    final List<FaqItemData> items = new ArrayList<>();
    for (final Map.Entry<Integer, Map<String, Map<String, String>>> e : byNumber.entrySet()) {
      final String question = pick(e.getValue().get("QUESTION"), language);
      final String answer = pick(e.getValue().get("RESPONSE"), language);
      if (isBlank(question) || isBlank(answer)) {
        continue;
      }
      items.add(
          new FaqItemData(
              key(channel, e.getKey()), e.getKey(), question.trim(), normalizeAnswer(answer)));
    }
    return items;
  }

  /** Language variant if present and not blank, otherwise the base text. */
  private static String pick(final Map<String, String> variants, final String language) {
    if (variants == null) {
      return null;
    }
    if (language != null) {
      final String localized = variants.get(language);
      if (!isBlank(localized)) {
        return localized;
      }
    }
    return variants.get("");
  }

  /** Unix line breaks, no trailing spaces per line, no blank lines at the ends. */
  static String normalizeAnswer(final String text) {
    final String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
    final StringBuilder out = new StringBuilder();
    for (final String line : lines) {
      if (out.length() > 0) {
        out.append('\n');
      }
      out.append(line.stripTrailing());
    }
    return out.toString().strip();
  }

  private static boolean isBlank(final String value) {
    return value == null || value.isBlank();
  }
}
