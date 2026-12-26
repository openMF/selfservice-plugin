/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.api;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.selfservice.shareholder.domain.Shareholder;
import org.apache.fineract.selfservice.shareholder.domain.ShareholderDocumentKind;
import org.apache.fineract.selfservice.shareholder.exception.ShareholderException;
import org.apache.fineract.selfservice.shareholder.service.ShareholderRepository.StaffAction;
import org.apache.fineract.selfservice.shareholder.service.ShareholderRepository.StoredDocument;
import org.apache.fineract.selfservice.shareholder.service.ShareholderSections;
import org.apache.fineract.selfservice.shareholder.service.ShareholderVerificationService;

/** How a shareholder looks for the person and for staff. */
final class ShareholderResponses {

  static final Gson GSON = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();

  private ShareholderResponses() {}

  /** The shape of an application of the online banking, which shows it with the same screens. */
  static JsonObject forPerson(final Shareholder shareholder, final List<StoredDocument> documents) {
    final JsonObject out = new JsonObject();
    out.addProperty("folio", shareholder.folio());
    out.addProperty("personType", "fisica");
    // The result of the review is never told here: it could alert somebody.
    out.addProperty("status", shareholder.status().isOpen() ? "borrador" : "en_revision");
    out.addProperty("companyName", shareholder.companyName());
    out.addProperty("fullName", shareholder.fullName());
    out.addProperty("percentage", shareholder.percentage());
    out.addProperty("correction", shareholder.correction());
    out.add("sections", GSON.toJsonTree(ShareholderSections.ALL));
    // Once sent there is nothing to edit, so it does not travel again.
    out.add(
        "data",
        shareholder.status().isOpen()
            ? ShareholderVerificationService.dataOf(shareholder)
            : new JsonObject());
    final JsonArray files = new JsonArray();
    for (final ShareholderDocumentKind kind :
        ShareholderVerificationService.requiredDocuments(shareholder)) {
      final JsonObject file = new JsonObject();
      file.addProperty("kind", kind.key());
      file.addProperty("required", true);
      final StoredDocument stored =
          documents.stream().filter(d -> d.kind() == kind).findFirst().orElse(null);
      file.addProperty("uploaded", stored != null);
      if (stored != null) {
        file.addProperty("ext", StringUtils.substringAfter(stored.mediaType(), "/"));
        file.addProperty("bytes", stored.size());
      }
      files.add(file);
    }
    out.add("documents", files);
    return out;
  }

  /** Without personal data. */
  static JsonObject states(final Shareholder shareholder) {
    final JsonObject out = new JsonObject();
    out.addProperty("folio", shareholder.folio());
    out.addProperty("status", shareholder.status().name());
    out.addProperty("inviteStatus", shareholder.inviteStatus());
    return out;
  }

  static JsonObject summary(final Shareholder shareholder) {
    final JsonObject out = new JsonObject();
    out.addProperty("folio", shareholder.folio());
    out.addProperty("clientId", shareholder.clientId());
    out.addProperty("companyName", shareholder.companyName());
    out.addProperty("fullName", shareholder.fullName());
    out.addProperty("percentage", shareholder.percentage());
    out.addProperty("phone", shareholder.phone());
    out.addProperty("email", shareholder.email());
    out.addProperty("status", shareholder.status().name());
    out.addProperty("declaredAt", String.valueOf(shareholder.declaredAt()));
    out.addProperty("inviteStatus", shareholder.inviteStatus());
    out.addProperty("invitedAt", text(shareholder.invitedAt()));
    out.addProperty("submittedAt", text(shareholder.submittedAt()));
    out.addProperty("decidedAt", text(shareholder.decidedAt()));
    return out;
  }

  static JsonObject detail(
      final Shareholder shareholder,
      final List<StoredDocument> documents,
      final String consents,
      final List<StaffAction> history) {
    final JsonObject out = summary(shareholder);
    final JsonObject data = ShareholderVerificationService.dataOf(shareholder);
    out.add("data", data);
    out.add(
        "submission",
        shareholder.submission() == null ? null : JsonParser.parseString(shareholder.submission()));
    out.add("consents", consents == null ? null : JsonParser.parseString(consents));
    out.addProperty("nameMatches", nameMatches(shareholder.fullName(), data));
    out.addProperty("correction", shareholder.correction());
    out.addProperty("decidedBy", shareholder.decidedBy());
    out.addProperty("decisionNote", shareholder.decisionNote());
    final JsonArray files = new JsonArray();
    documents.stream()
        .filter(document -> document.documentId() != null)
        .forEach(
            document -> {
              final JsonObject file = new JsonObject();
              file.addProperty("kind", document.kind().key());
              file.addProperty("documentId", document.documentId());
              files.add(file);
            });
    out.add("documents", files);
    final JsonArray actions = new JsonArray();
    for (final StaffAction action : history) {
      final JsonObject row = new JsonObject();
      row.addProperty("command", action.command().toLowerCase(Locale.ROOT));
      row.addProperty("staffId", action.staffId());
      row.addProperty("at", text(action.at()));
      row.addProperty("previousEmail", action.previousEmail());
      row.addProperty("note", action.note());
      actions.add(row);
    }
    out.add("history", actions);
    return out;
  }

  /**
   * Whether the name the company declared is the one the person captured, in any order and without
   * accents; {@code null} while there is none.
   */
  static Boolean nameMatches(final String declared, final JsonObject data) {
    final JsonElement person = data.get(ShareholderSections.PERSON);
    if (person == null) {
      return null;
    }
    final StringBuilder name = new StringBuilder();
    for (final String field : List.of("nombre", "primerApellido", "segundoApellido")) {
      final JsonElement value = person.getAsJsonObject().get(field);
      name.append(' ').append(value == null ? "" : value.getAsString());
    }
    return words(declared).equals(words(name.toString()));
  }

  /** Sorted, with the repeated ones: two equal surnames are two words. */
  private static List<String> words(final String name) {
    return Arrays.stream(
            Normalizer.normalize(name, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toUpperCase(Locale.ROOT)
                .trim()
                .split("[^\\p{L}]+"))
        .filter(word -> !word.isEmpty())
        .sorted()
        .toList();
  }

  /** The body of a request. */
  static JsonObject object(final String body) {
    try {
      final JsonElement element = StringUtils.isBlank(body) ? null : JsonParser.parseString(body);
      if (element != null && element.isJsonObject()) {
        return element.getAsJsonObject();
      }
    } catch (JsonParseException e) {
      // reported below
    }
    throw ShareholderException.incomplete("La solicitud no es válida.");
  }

  static String string(final JsonObject json, final String name) {
    final JsonElement value = json.get(name);
    return value == null || !value.isJsonPrimitive() ? "" : value.getAsString().trim();
  }

  private static String text(final Object value) {
    return value == null ? null : value.toString();
  }
}
