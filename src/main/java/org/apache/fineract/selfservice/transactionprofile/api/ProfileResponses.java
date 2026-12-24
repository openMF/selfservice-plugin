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
import lombok.RequiredArgsConstructor;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileCatalog;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileChange;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileField;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileOption;
import org.apache.fineract.selfservice.transactionprofile.domain.TransactionProfile;
import org.apache.fineract.selfservice.transactionprofile.service.ProfileRepository;

/** How a profile, its changes and its catalogues look in the answers, in one language. */
@RequiredArgsConstructor
final class ProfileResponses {

  static final Gson GSON = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();

  private final ProfileCatalog catalog;
  private final String language;

  /** With the names of what was chosen, which may no longer be in the catalogues. */
  Map<String, Object> current(final ProfileRepository.Current current) {
    final Map<String, Object> names = new LinkedHashMap<>();
    ProfileField.withCatalog()
        .forEach(field -> names.put(field.key(), names(current.profile(), field)));
    final Map<String, Object> out = new LinkedHashMap<>(current.profile().toMap());
    out.put("names", names);
    out.put("updatedAt", current.updatedAt().toString());
    return out;
  }

  /** What can be chosen in each field. The economic activities are searched, not listed. */
  Map<String, Object> catalogs() {
    final Map<String, Object> out = new LinkedHashMap<>();
    ProfileField.withCatalog().stream()
        .filter(
            field ->
                field != ProfileField.ECONOMIC_ACTIVITY && field != ProfileField.ACTIVITY_SECTOR)
        .forEach(
            field ->
                out.put(
                    field.key(),
                    catalog.active(field).stream()
                        .map(o -> Map.of("key", o.key(), "name", o.label(language)))
                        .toList()));
    return out;
  }

  List<Map<String, String>> activities(final List<ProfileOption> found) {
    return found.stream()
        .map(
            activity ->
                Map.of(
                    "key",
                    activity.key(),
                    "name",
                    activity.label(language),
                    "sectorKey",
                    activity.parentKey(),
                    "sectorName",
                    name(ProfileField.ACTIVITY_SECTOR, activity.parentKey())))
        .toList();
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
  Map<String, Object> detail(final ProfileChange change) {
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
                  if (field.hasCatalog()) {
                    row.put("previousNames", names(change.previous(), field));
                    row.put("currentNames", names(change.updated(), field));
                  }
                  return row;
                })
            .toList());
    return out;
  }

  /** For staff: also who, how it was confirmed and which rules it met. */
  Map<String, Object> staffDetail(final ProfileChange change) {
    final Map<String, Object> out = detail(change);
    out.put("clientId", change.clientId());
    out.put("userId", change.userId());
    out.put("staffId", change.staffId());
    out.put("authentication", change.authentication());
    out.put("reviewReasons", change.reviewReasons());
    out.put("decidedAt", change.decidedAt() == null ? null : change.decidedAt().toString());
    return out;
  }

  List<Map<String, Object>> staffDetails(final List<ProfileChange> changes) {
    return changes.stream().map(this::staffDetail).toList();
  }

  private List<String> names(final TransactionProfile profile, final ProfileField field) {
    if (profile == null) {
      return List.of();
    }
    return catalog.inOrder(field, profile.keys(field)).stream()
        .map(key -> name(field, key))
        .toList();
  }

  /** The key itself when the catalogue does not have it. */
  private String name(final ProfileField field, final String key) {
    return catalog.find(field, key).map(option -> option.label(language)).orElse(key);
  }

  static Map<String, Object> option(final ProfileOption option) {
    final Map<String, Object> out = new LinkedHashMap<>();
    out.put("key", option.key());
    out.put("name", option.name());
    out.put("nameEn", option.nameEn());
    out.put("parentKey", option.parentKey());
    out.put("min", option.min());
    out.put("max", option.max());
    out.put("active", option.active());
    return out;
  }
}
