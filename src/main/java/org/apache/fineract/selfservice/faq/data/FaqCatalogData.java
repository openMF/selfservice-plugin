/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.faq.data;

import java.util.List;

/** The questions of one channel, in the language that was asked for (Spanish when missing). */
public final class FaqCatalogData {

  private final String channel;
  private final String language;
  private final List<FaqItemData> items;

  public FaqCatalogData(
      final String channel, final String language, final List<FaqItemData> items) {
    this.channel = channel;
    this.language = language;
    this.items = List.copyOf(items);
  }

  public String getChannel() {
    return channel;
  }

  public String getLanguage() {
    return language;
  }

  public List<FaqItemData> getItems() {
    return items;
  }
}
