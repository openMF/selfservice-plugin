/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.faq.data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Help usage of one channel since {@code from} (UTC): the most opened questions (with their «Was
 * this helpful?» answers), the most searched phrases and the searches that found nothing, which are
 * the candidates to extend the catalog. Counts are anonymous (no user is stored).
 */
public final class FaqStatsData {

  private final String channel;
  private final int days;
  private final String from;
  private final List<QuestionUsage> questions;
  private final List<SearchUsage> searches;
  private final List<SearchUsage> unanswered;

  public FaqStatsData(
      final String channel,
      final int days,
      final LocalDateTime from,
      final List<QuestionUsage> questions,
      final List<SearchUsage> searches,
      final List<SearchUsage> unanswered) {
    this.channel = channel;
    this.days = days;
    this.from = from.toString();
    this.questions = List.copyOf(questions);
    this.searches = List.copyOf(searches);
    this.unanswered = List.copyOf(unanswered);
  }

  public String getChannel() {
    return channel;
  }

  public int getDays() {
    return days;
  }

  public String getFrom() {
    return from;
  }

  public List<QuestionUsage> getQuestions() {
    return questions;
  }

  public List<SearchUsage> getSearches() {
    return searches;
  }

  public List<SearchUsage> getUnanswered() {
    return unanswered;
  }

  /** Usage of one question. {@code question} is null when it is no longer published. */
  public static final class QuestionUsage {
    private final String key;
    private final int number;
    private final String question;
    private final long views;
    private final long helpful;
    private final long notHelpful;

    public QuestionUsage(
        final String key,
        final int number,
        final String question,
        final long views,
        final long helpful,
        final long notHelpful) {
      this.key = key;
      this.number = number;
      this.question = question;
      this.views = views;
      this.helpful = helpful;
      this.notHelpful = notHelpful;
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

    public long getViews() {
      return views;
    }

    public long getHelpful() {
      return helpful;
    }

    public long getNotHelpful() {
      return notHelpful;
    }
  }

  /** A normalized search phrase, how often it was searched and how often it found nothing. */
  public static final class SearchUsage {
    private final String query;
    private final long count;
    private final long withoutResults;

    public SearchUsage(final String query, final long count, final long withoutResults) {
      this.query = query;
      this.count = count;
      this.withoutResults = withoutResults;
    }

    public String getQuery() {
      return query;
    }

    public long getCount() {
      return count;
    }

    public long getWithoutResults() {
      return withoutResults;
    }
  }
}
