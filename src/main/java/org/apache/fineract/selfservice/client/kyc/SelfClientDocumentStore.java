/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.client.kyc;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.infrastructure.documentmanagement.data.DocumentCreateRequest;
import org.apache.fineract.infrastructure.documentmanagement.data.DocumentCreateResponse;
import org.apache.fineract.infrastructure.documentmanagement.service.DocumentReadPlatformService;
import org.apache.fineract.infrastructure.documentmanagement.service.DocumentWritePlatformService;
import org.springframework.stereotype.Component;

/**
 * The only place that talks to Fineract's document management for KYC files. The files end up in
 * the tenant's configured content repository (file system or S3), attached to the client, and are
 * visible to back-office staff in the client's Documents tab.
 *
 * <p>Kept separate from the API resource on purpose: if the core document API changes between
 * Fineract versions, only this class has to follow it.
 */
@Component
@RequiredArgsConstructor
public class SelfClientDocumentStore {

  /** Fineract entity type of client documents ({@code /clients/{clientId}/documents}). */
  static final String CLIENT_ENTITY_TYPE = "clients";

  private static final Gson GSON = new Gson();

  private final DocumentWritePlatformService documentWritePlatformService;
  private final DocumentReadPlatformService documentReadPlatformService;

  /** Stores the file and returns the new Fineract document id. */
  public Long save(
      final Long clientId,
      final String name,
      final String fileName,
      final ValidatedKycDocument document,
      final String description) {
    final DocumentCreateResponse response =
        documentWritePlatformService.createDocument(
            DocumentCreateRequest.builder()
                .entityType(CLIENT_ENTITY_TYPE)
                .entityId(clientId)
                .name(name)
                .fileName(fileName)
                .size(document.size())
                .type(document.mediaType())
                .description(description)
                .stream(new ByteArrayInputStream(document.content()))
                .build());
    return response.getResourceId();
  }

  /**
   * The client's KYC documents (name starting with {@link KycDocumentType#NAME_PREFIX}), as plain
   * JSON objects with the fields Fineract returns (id, name, fileName, size, type, description).
   */
  public List<JsonObject> listKyc(final Long clientId) {
    final List<JsonObject> result = new ArrayList<>();
    for (Object document : documentReadPlatformService.retrieveAllDocuments(CLIENT_ENTITY_TYPE, clientId)) {
      final JsonElement json = GSON.toJsonTree(document);
      if (!json.isJsonObject()) {
        continue;
      }
      final JsonObject object = json.getAsJsonObject();
      final JsonElement name = object.get("name");
      if (name != null
          && !name.isJsonNull()
          && KycDocumentType.fromDocumentName(name.getAsString()).isPresent()) {
        result.add(object);
      }
    }
    return result;
  }
}
