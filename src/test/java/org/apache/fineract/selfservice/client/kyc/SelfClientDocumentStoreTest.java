/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.client.kyc;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.google.gson.JsonObject;
import java.io.ByteArrayInputStream;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import org.apache.fineract.infrastructure.documentmanagement.data.DocumentCreateRequest;
import org.apache.fineract.infrastructure.documentmanagement.data.DocumentCreateResponse;
import org.apache.fineract.infrastructure.documentmanagement.data.DocumentData;
import org.apache.fineract.infrastructure.documentmanagement.service.DocumentReadPlatformService;
import org.apache.fineract.infrastructure.documentmanagement.service.DocumentWritePlatformService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SelfClientDocumentStoreTest {

  private static final Long CLIENT_ID = 5L;
  private static final byte[] JPEG = {
    (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F'
  };

  @Mock private DocumentWritePlatformService writeService;
  @Mock private DocumentReadPlatformService readService;

  private SelfClientDocumentStore store;

  @BeforeEach
  void setUp() {
    store = new SelfClientDocumentStore(writeService, readService);
  }

  @Test
  void savesTheFileAsADocumentOfTheClient() throws Exception {
    when(writeService.createDocument(any())).thenReturn(new DocumentCreateResponse(77L, null));
    final ValidatedKycDocument document =
        new KycDocumentValidator()
            .validate("SELFIE", "image/jpeg", new ByteArrayInputStream(JPEG), null);

    final Long id = store.save(CLIENT_ID, "KYC_SELFIE_x", "selfie-x.jpg", document, "sha256=abc");

    assertEquals(77L, id);
    final ArgumentCaptor<DocumentCreateRequest> request =
        ArgumentCaptor.forClass(DocumentCreateRequest.class);
    verify(writeService).createDocument(request.capture());
    assertEquals("clients", request.getValue().getEntityType());
    assertEquals(CLIENT_ID, request.getValue().getEntityId());
    assertEquals("KYC_SELFIE_x", request.getValue().getName());
    assertEquals("selfie-x.jpg", request.getValue().getFileName());
    assertEquals((long) JPEG.length, request.getValue().getSize());
    assertEquals("image/jpeg", request.getValue().getType());
    assertEquals("sha256=abc", request.getValue().getDescription());
    assertArrayEquals(JPEG, request.getValue().getStream().readAllBytes());
  }

  @Test
  void listsOnlyKycDocumentsWithoutTheirStorageLocation() {
    final DocumentData kyc =
        DocumentData.builder()
            .id(9L)
            .parentEntityType("clients")
            .parentEntityId(CLIENT_ID)
            .name("KYC_ID_FRONT_20261213T070000Z")
            .fileName("id_front-20261213T070000Z.jpg")
            .size(10L)
            .type("image/jpeg")
            .description("sha256=abc;type=ID_FRONT")
            .location("/var/fineract/documents/clients/5/id_front.jpg")
            .storageType(1)
            .issuanceDate(LocalDateTime.of(2026, 12, 13, 7, 0))
            .build();
    final DocumentData backOffice = DocumentData.builder().id(10L).name("Contrato").build();
    final DocumentData unnamed = DocumentData.builder().id(11L).build();
    when(readService.retrieveAllDocuments("clients", CLIENT_ID))
        .thenReturn(Arrays.asList(kyc, backOffice, unnamed, null));

    final List<JsonObject> result = store.listKyc(CLIENT_ID);

    assertEquals(1, result.size());
    final JsonObject json = result.get(0);
    assertEquals(9L, json.get("id").getAsLong());
    assertEquals("KYC_ID_FRONT_20261213T070000Z", json.get("name").getAsString());
    assertEquals("id_front-20261213T070000Z.jpg", json.get("fileName").getAsString());
    assertEquals(10L, json.get("size").getAsLong());
    assertEquals("image/jpeg", json.get("type").getAsString());
    assertEquals("sha256=abc;type=ID_FRONT", json.get("description").getAsString());
    assertFalse(json.has("location"));
    assertFalse(json.has("storageType"));
    assertFalse(json.has("issuanceDate"));
  }
}
