/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.service;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileChange;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileField;

/** The event the transaction monitoring receives for a change. The format is ours and versioned. */
public final class ProfileEvent {

  /** 2: income with its period, ranges, lists, and occupation, sector and activity. */
  public static final int VERSION = 2;

  private static final Gson GSON =
      new GsonBuilder().serializeNulls().disableHtmlEscaping().create();

  private ProfileEvent() {}

  /** One id per change and outcome: the same event keeps it in every attempt. */
  public static String id(final ProfileChange change) {
    return change.folio() + ":" + change.status().name();
  }

  public static String type(final ProfileChange change) {
    return switch (change.status()) {
      case APPLIED -> "transaction-profile.updated";
      case PENDING_REVIEW -> "transaction-profile.review.pending";
      case REJECTED -> "transaction-profile.rejected";
    };
  }

  public static String toJson(
      final ProfileChange change, final String tenant, final String currency) {
    final Map<String, Object> event = new LinkedHashMap<>();
    event.put("event", type(change));
    event.put("version", VERSION);
    event.put("id", id(change));
    event.put(
        "occurredAt",
        DateTimeFormatter.ISO_INSTANT.format(change.createdAtUtc().toInstant(ZoneOffset.UTC)));
    event.put("tenant", tenant);
    event.put("folio", change.folio());
    event.put("clientId", change.clientId());
    event.put("channel", change.channel());
    event.put("status", change.status().name());
    event.put("reviewReasons", change.reviewReasons());
    event.put("currency", currency);
    event.put("changedFields", change.changedFields().stream().map(ProfileField::key).toList());
    event.put("previous", change.previous() == null ? null : change.previous().toMap());
    event.put("current", change.updated().toMap());
    return GSON.toJson(event);
  }
}
