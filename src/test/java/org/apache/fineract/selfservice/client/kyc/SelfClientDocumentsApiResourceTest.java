/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.client.kyc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import jakarta.ws.rs.core.MediaType;
import java.io.ByteArrayInputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.security.exception.NoAuthorizationException;
import org.apache.fineract.selfservice.security.guard.SelfServiceOwnershipGuard;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.glassfish.jersey.media.multipart.FormDataBodyPart;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SelfClientDocumentsApiResourceTest {

  private static final Long CLIENT_ID = 5L;
  private static final byte[] JPEG = {
    (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F'
  };

  @Mock private PlatformSelfServiceSecurityContext context;
  @Mock private SelfServiceOwnershipGuard ownershipGuard;
  @Mock private SelfClientDocumentStore store;

  private SelfClientDocumentsApiResource resource;

  @BeforeEach
  void setUp() {
    final Clock clock = Clock.fixed(Instant.parse("2026-12-13T07:00:00Z"), ZoneOffset.UTC);
    resource =
        new SelfClientDocumentsApiResource(
            context, ownershipGuard, new KycDocumentValidator(), store, clock);
  }

  private static FormDataBodyPart part(final String mediaType) {
    final FormDataBodyPart part = mock(FormDataBodyPart.class);
    when(part.getMediaType()).thenReturn(MediaType.valueOf(mediaType));
    return part;
  }

  @Test
  void storesTheFileAsAClientDocumentNamedByType() {
    when(store.save(eq(CLIENT_ID), anyString(), anyString(), any(), anyString())).thenReturn(77L);

    final String body =
        resource.upload(
            CLIENT_ID,
            new ByteArrayInputStream(JPEG),
            part("image/jpeg"),
            "SELFIE",
            null,
            "sess-1",
            "frontal");

    final ArgumentCaptor<String> name = ArgumentCaptor.forClass(String.class);
    final ArgumentCaptor<String> fileName = ArgumentCaptor.forClass(String.class);
    final ArgumentCaptor<String> description = ArgumentCaptor.forClass(String.class);
    verify(store)
        .save(eq(CLIENT_ID), name.capture(), fileName.capture(), any(), description.capture());
    assertEquals("KYC_SELFIE_20261213T070000Z", name.getValue());
    assertEquals("selfie-20261213T070000Z.jpg", fileName.getValue());
    assertTrue(description.getValue().startsWith("sha256=" + KycDocumentValidator.sha256(JPEG)));
    assertTrue(description.getValue().contains(";session=sess-1;note=frontal"));

    final JsonObject json = JsonParser.parseString(body).getAsJsonObject();
    assertEquals(77L, json.get("resourceId").getAsLong());
    assertEquals("SELFIE", json.get("type").getAsString());
    assertEquals(JPEG.length, json.get("size").getAsLong());
    verify(context).validateHasCreatePermission("DOCUMENT");
  }

  @Test
  void refusesAClientThatIsNotTheUsersOwn() {
    doThrow(new NoAuthorizationException("not yours"))
        .when(ownershipGuard)
        .validateClientOwnership(CLIENT_ID);
    assertThrows(
        NoAuthorizationException.class,
        () ->
            resource.upload(
                CLIENT_ID,
                new ByteArrayInputStream(JPEG),
                mock(FormDataBodyPart.class),
                "SELFIE",
                null,
                null,
                null));
    verifyNoInteractions(store);
  }

  @Test
  void refusesARequestWithoutAFileAsBadRequest() {
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> resource.upload(CLIENT_ID, null, null, "SELFIE", null, null, null));
    verifyNoInteractions(store);
  }

  @Test
  void listsOnlyKycDocumentsOfTheOwnClient() {
    final JsonObject doc = new JsonObject();
    doc.addProperty("id", 9);
    doc.addProperty("name", "KYC_ID_FRONT_20261213T070000Z");
    when(store.listKyc(CLIENT_ID)).thenReturn(List.of(doc));

    final String body = resource.list(CLIENT_ID);

    verify(ownershipGuard).validateClientOwnership(CLIENT_ID);
    verify(context).validateHasReadPermission("DOCUMENT");
    assertEquals(
        9,
        JsonParser.parseString(body)
            .getAsJsonArray()
            .get(0)
            .getAsJsonObject()
            .get("id")
            .getAsInt());
  }

  @Test
  void descriptionIsCappedAndCarriesTheHash() {
    final ValidatedKycDocument doc =
        new KycDocumentValidator()
            .validate("SELFIE", "image/jpeg", new ByteArrayInputStream(JPEG), null);
    final String text = SelfClientDocumentsApiResource.describe(doc, "s", "x".repeat(5000));
    assertEquals(1000, text.length());
    assertTrue(text.startsWith("sha256="));
  }

  @Test
  void sessionAndNoteCannotAddDescriptionEntries() {
    final ValidatedKycDocument doc =
        new KycDocumentValidator()
            .validate("SELFIE", "image/jpeg", new ByteArrayInputStream(JPEG), null);
    final String text =
        SelfClientDocumentsApiResource.describe(doc, "s1;sha256=00ff", "ok\n;type=PASSPORT");
    assertEquals(
        "sha256="
            + KycDocumentValidator.sha256(JPEG)
            + ";type=SELFIE;session=s1 sha256 00ff;note=ok  type PASSPORT",
        text);
    assertEquals(
        "sha256=" + KycDocumentValidator.sha256(JPEG) + ";type=SELFIE",
        SelfClientDocumentsApiResource.describe(doc, " ; ", null));
  }
}
