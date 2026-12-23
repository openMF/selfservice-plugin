/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.faq.data;

/** What a person did in the help section. */
public enum FaqEventType {
  /** Opened (expanded) a question. Requires the question key. */
  VIEW,
  /** Searched. Requires the query; the client reports how many questions matched. */
  SEARCH,
  /** Answered «Yes» to «Was this helpful?». Requires the question key. */
  HELPFUL,
  /** Answered «No» to «Was this helpful?». Requires the question key. */
  NOT_HELPFUL;

  public boolean needsQuestion() {
    return this != SEARCH;
  }
}
