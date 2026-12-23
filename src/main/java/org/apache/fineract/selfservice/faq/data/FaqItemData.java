/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.faq.data;

/**
 * One published question.
 *
 * <p>{@code answer} is plain text with {@code \n} line breaks (clients must render it as text,
 * never as HTML). {@code key} ({@code <CHANNEL>_<n>}) is what the client reports in usage events.
 */
public final class FaqItemData {

  private final String key;
  private final int number;
  private final String question;
  private final String answer;

  public FaqItemData(
      final String key, final int number, final String question, final String answer) {
    this.key = key;
    this.number = number;
    this.question = question;
    this.answer = answer;
  }

  public String getKey() {
    return key;
  }

  public int getNumber() {
    return number;
  }

  public String getQuestion() {
    return question;
  }

  public String getAnswer() {
    return answer;
  }
}
