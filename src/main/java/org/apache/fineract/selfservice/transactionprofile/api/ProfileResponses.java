/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.api;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileChange;
import org.apache.fineract.selfservice.transactionprofile.service.ProfileRepository;

/** How a profile and its changes look in the answers. */
final class ProfileResponses {

  static final Gson GSON = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();

  private ProfileResponses() {}

  static Map<String, Object> current(final ProfileRepository.Current current) {
    final Map<String, Object> out = new LinkedHashMap<>(current.profile().toMap());
    out.put("updatedAt", current.updatedAt().toString());
    return out;
  }

  static Map<String, Object> summary(final ProfileChange change) {
    final Map<String, Object> out = new LinkedHashMap<>();
    out.put("folio", change.folio());
    out.put("status", change.status().name());
    out.put("channel", change.channel());
    out.put("createdAt", change.createdAt().toString());
    return out;
  }

  /** With what changed: before and after of each field. */
  static Map<String, Object> detail(final ProfileChange change) {
    final Map<String, Object> out = summary(change);
    out.put("first", change.previous() == null);
    out.put(
        "changes",
        change.changedFields().stream()
            .map(
                field -> {
                  final Map<String, Object> row = new LinkedHashMap<>();
                  row.put("field", field.key());
                  row.put(
                      "previous",
                      change.previous() == null ? null : change.previous().typed(field));
                  row.put("current", change.updated().typed(field));
                  return row;
                })
            .toList());
    return out;
  }

  /** For staff: also who, how it was confirmed and which rules it met. */
  static Map<String, Object> staffDetail(final ProfileChange change) {
    final Map<String, Object> out = detail(change);
    out.put("clientId", change.clientId());
    out.put("userId", change.userId());
    out.put("staffId", change.staffId());
    out.put("authentication", change.authentication());
    out.put("reviewReasons", change.reviewReasons());
    out.put("decidedAt", change.decidedAt() == null ? null : change.decidedAt().toString());
    return out;
  }

  static List<Map<String, Object>> staffDetails(final List<ProfileChange> changes) {
    return changes.stream().map(ProfileResponses::staffDetail).toList();
  }
}
