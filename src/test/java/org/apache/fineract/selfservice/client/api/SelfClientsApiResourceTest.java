/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.client.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;
import jakarta.ws.rs.core.UriInfo;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.imageio.ImageIO;
import org.apache.fineract.infrastructure.contentstore.detector.ContentDetectorContext;
import org.apache.fineract.infrastructure.contentstore.detector.ContentDetectorManager;
import org.apache.fineract.infrastructure.contentstore.exception.ContentDetectorException;
import org.apache.fineract.infrastructure.contentstore.processor.Base64EncoderContentProcessor;
import org.apache.fineract.infrastructure.contentstore.processor.ContentProcessorContext;
import org.apache.fineract.infrastructure.contentstore.processor.DataUrlEncoderContentProcessor;
import org.apache.fineract.infrastructure.contentstore.processor.ImageResizeContentProcessor;
import org.apache.fineract.infrastructure.contentstore.util.ContentPipe;
import org.apache.fineract.infrastructure.core.api.ApiRequestParameterHelper;
import org.apache.fineract.infrastructure.core.config.FineractProperties;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.serialization.ApiRequestJsonSerializationSettings;
import org.apache.fineract.infrastructure.core.serialization.DefaultToApiJsonSerializer;
import org.apache.fineract.infrastructure.core.serialization.ToApiJsonSerializer;
import org.apache.fineract.infrastructure.core.service.Page;
import org.apache.fineract.infrastructure.core.service.SearchParameters;
import org.apache.fineract.infrastructure.documentmanagement.data.DocumentContent;
import org.apache.fineract.infrastructure.documentmanagement.data.ImageCreateRequest;
import org.apache.fineract.infrastructure.documentmanagement.data.ImageCreateResponse;
import org.apache.fineract.infrastructure.documentmanagement.data.ImageDeleteResponse;
import org.apache.fineract.infrastructure.documentmanagement.service.ImageReadPlatformService;
import org.apache.fineract.infrastructure.documentmanagement.service.ImageWritePlatformService;
import org.apache.fineract.infrastructure.security.exception.NoAuthorizationException;
import org.apache.fineract.portfolio.accountdetails.data.AccountSummaryCollectionData;
import org.apache.fineract.portfolio.accountdetails.service.AccountDetailsReadPlatformService;
import org.apache.fineract.portfolio.client.api.ClientApiConstants;
import org.apache.fineract.portfolio.client.data.ClientChargeData;
import org.apache.fineract.portfolio.client.data.ClientData;
import org.apache.fineract.portfolio.client.data.ClientTransactionData;
import org.apache.fineract.portfolio.client.service.ClientChargeReadPlatformService;
import org.apache.fineract.portfolio.client.service.ClientTransactionReadPlatformService;
import org.apache.fineract.portfolio.loanaccount.guarantor.data.ObligeeData;
import org.apache.fineract.portfolio.loanaccount.guarantor.service.GuarantorReadPlatformService;
import org.apache.fineract.selfservice.activity.domain.ActivityOutcome;
import org.apache.fineract.selfservice.activity.domain.ActivityType;
import org.apache.fineract.selfservice.activity.service.ActivityLogService;
import org.apache.fineract.selfservice.client.data.SelfClientDataValidator;
import org.apache.fineract.selfservice.client.service.SelfServiceClientReadPlatformService;
import org.apache.fineract.selfservice.client.service.SelfServiceSearchParameters;
import org.apache.fineract.selfservice.security.guard.SelfServiceOwnershipGuard;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.glassfish.jersey.media.multipart.FormDataBodyPart;
import org.glassfish.jersey.media.multipart.FormDataContentDisposition;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unchecked")
class SelfClientsApiResourceTest {

  @Mock private PlatformSelfServiceSecurityContext context;
  @Mock private SelfServiceClientReadPlatformService selfServiceClientReadPlatformService;
  @Mock private AccountDetailsReadPlatformService accountDetailsReadPlatformService;
  @Mock private ClientChargeReadPlatformService clientChargeReadPlatformService;
  @Mock private ClientTransactionReadPlatformService clientTransactionReadPlatformService;
  @Mock private GuarantorReadPlatformService guarantorReadPlatformService;
  @Mock private ToApiJsonSerializer<ClientData> clientSerializer;
  @Mock private ToApiJsonSerializer<AccountSummaryCollectionData> accountSummarySerializer;
  @Mock private DefaultToApiJsonSerializer<ClientChargeData> clientChargeSerializer;
  @Mock private DefaultToApiJsonSerializer<ClientTransactionData> clientTransactionSerializer;
  @Mock private DefaultToApiJsonSerializer<ObligeeData> obligeeSerializer;
  @Mock private ApiRequestParameterHelper apiRequestParameterHelper;
  @Mock private SelfServiceOwnershipGuard selfServiceOwnershipGuard;
  @Mock private SelfClientDataValidator dataValidator;
  @Mock private ImageReadPlatformService imageReadPlatformService;
  @Mock private ImageWritePlatformService imageWritePlatformService;
  @Mock private ContentDetectorManager contentDetectorManager;
  @Mock private ActivityLogService activityLogService;
  @Mock private UriInfo uriInfo;

  private ExecutorService contentExecutor;
  private ImageResizeContentProcessor imageResizeContentProcessor;
  private SelfClientsApiResource resource;

  private static final Long USER_ID = 10L;
  private static final Long CLIENT_ID = 5L;

  @BeforeEach
  void setUp() {
    contentExecutor = Executors.newCachedThreadPool();
    FineractProperties properties = new FineractProperties();
    properties.setContent(new FineractProperties.FineractContentProperties());
    ContentPipe contentPipe = new ContentPipe(contentExecutor, properties);
    imageResizeContentProcessor = spy(new ImageResizeContentProcessor(contentPipe));
    Base64EncoderContentProcessor base64EncoderContentProcessor =
        new Base64EncoderContentProcessor(contentPipe, properties);
    DataUrlEncoderContentProcessor dataUrlEncoderContentProcessor =
        new DataUrlEncoderContentProcessor(contentPipe, properties);

    resource =
        new SelfClientsApiResource(
            context,
            selfServiceClientReadPlatformService,
            accountDetailsReadPlatformService,
            clientChargeReadPlatformService,
            clientTransactionReadPlatformService,
            guarantorReadPlatformService,
            clientSerializer,
            accountSummarySerializer,
            clientChargeSerializer,
            clientTransactionSerializer,
            obligeeSerializer,
            apiRequestParameterHelper,
            selfServiceOwnershipGuard,
            dataValidator,
            imageReadPlatformService,
            imageWritePlatformService,
            imageResizeContentProcessor,
            base64EncoderContentProcessor,
            null, // base64DecoderContentProcessor
            dataUrlEncoderContentProcessor,
            null, // dataUrlDecoderContentProcessor
            null, // sizeContentProcessor
            contentDetectorManager,
            activityLogService);

    org.mockito.Mockito.lenient()
        .when(uriInfo.getQueryParameters())
        .thenReturn(new MultivaluedHashMap<>());
    org.mockito.Mockito.lenient()
        .when(apiRequestParameterHelper.process(any()))
        .thenReturn(mock(ApiRequestJsonSerializationSettings.class));
  }

  @AfterEach
  void tearDown() {
    if (contentExecutor != null) {
      contentExecutor.shutdownNow();
    }
  }

  private void mockAuthenticatedUser() {
    AppSelfServiceUser user = mock(AppSelfServiceUser.class);
    org.mockito.Mockito.lenient().when(user.getId()).thenReturn(USER_ID);
    org.mockito.Mockito.lenient().when(context.authenticatedSelfServiceUser()).thenReturn(user);
  }

  private void mockClientMapped() {
    // do nothing
  }

  private void mockClientNotMapped() {
    org.mockito.Mockito.doThrow(
            new org.apache.fineract.portfolio.client.exception.ClientNotFoundException(CLIENT_ID))
        .when(selfServiceOwnershipGuard)
        .validateClientOwnership(CLIENT_ID);
  }

  // --- retrieveAll ---

  @Test
  void retrieveAll_checksPermission() {
    Page<ClientData> page = mock(Page.class);
    when(selfServiceClientReadPlatformService.retrieveAll(any(SelfServiceSearchParameters.class)))
        .thenReturn(page);
    when(clientSerializer.serialize(any(), any(Page.class))).thenReturn("[]");

    resource.retrieveAll(uriInfo, null, null, null, null, null, null, null, null, null);

    verify(context).validateHasReadPermission(ClientApiConstants.CLIENT_RESOURCE_NAME);
    verify(selfServiceClientReadPlatformService)
        .retrieveAll(any(SelfServiceSearchParameters.class));
  }

  @Test
  void retrieveAll_throwsIfNoPermission() {
    doThrow(new NoAuthorizationException("no auth")).when(context).validateHasReadPermission(any());

    assertThrows(
        NoAuthorizationException.class,
        () -> resource.retrieveAll(uriInfo, null, null, null, null, null, null, null, null, null));
    verify(selfServiceClientReadPlatformService, never()).retrieveAll(any());
  }

  @Test
  void retrieveAll_withNegativeOffset_isRejectedBeforeQuerying() {
    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> resource.retrieveAll(uriInfo, null, null, null, -1, null, 10, null, null, null));

    assertEquals("offset", ex.getErrors().get(0).getParameterName());
    verifyNoInteractions(selfServiceClientReadPlatformService);
  }

  @Test
  void retrieveAllClientCharges_withNegativeOffset_isRejectedBeforeQuerying() {
    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> resource.retrieveAllClientCharges(CLIENT_ID, "all", null, uriInfo, 5, -1));

    assertEquals("offset", ex.getErrors().get(0).getParameterName());
    verifyNoInteractions(clientChargeReadPlatformService);
  }

  @Test
  void retrieveAllClientTransactions_withNegativeOffset_isRejectedBeforeQuerying() {
    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> resource.retrieveAllClientTransactions(CLIENT_ID, uriInfo, -1, 5));

    assertEquals("offset", ex.getErrors().get(0).getParameterName());
    verifyNoInteractions(clientTransactionReadPlatformService);
  }

  // --- retrieveOne ---

  @Test
  void retrieveOne_checksPermission() {
    mockClientMapped();
    ClientData clientData = ClientData.emptyInstance(CLIENT_ID);
    when(selfServiceClientReadPlatformService.retrieveOne(CLIENT_ID)).thenReturn(clientData);
    when(clientSerializer.serialize(any(), eq(clientData))).thenReturn("{\"id\":5}");

    resource.retrieveOne(CLIENT_ID, uriInfo);

    verify(context).validateHasReadPermission(ClientApiConstants.CLIENT_RESOURCE_NAME);
  }

  @Test
  void retrieveOne_throwsIfNoPermission() {
    mockClientMapped();
    doThrow(new NoAuthorizationException("no auth")).when(context).validateHasReadPermission(any());

    assertThrows(NoAuthorizationException.class, () -> resource.retrieveOne(CLIENT_ID, uriInfo));
    verify(selfServiceClientReadPlatformService, never()).retrieveOne(anyLong());
  }

  // --- retrieveAssociatedAccounts ---

  @Test
  void retrieveAssociatedAccounts_filtersParametersCorrectly() {
    mockClientMapped();
    AccountSummaryCollectionData accounts = mock(AccountSummaryCollectionData.class);
    when(accountDetailsReadPlatformService.retrieveClientAccountDetails(CLIENT_ID))
        .thenReturn(accounts);
    when(accountSummarySerializer.serialize(
            any(ApiRequestJsonSerializationSettings.class),
            eq(accounts),
            eq(ClientApiConstants.CLIENT_ACCOUNTS_DATA_PARAMETERS)))
        .thenReturn("{\"mocked\":true}");

    String result = resource.retrieveAssociatedAccounts(CLIENT_ID, uriInfo);

    verify(context).validateHasReadPermission(ClientApiConstants.CLIENT_RESOURCE_NAME);
    verify(accountDetailsReadPlatformService).retrieveClientAccountDetails(CLIENT_ID);
    assertNotNull(result);
  }

  // --- retrieveAllClientTransactions ---

  @Test
  void retrieveAllClientTransactions_checksPermissionAndDelegates() {
    mockClientMapped();
    Page<ClientTransactionData> page = mock(Page.class);
    when(clientTransactionReadPlatformService.retrieveAllTransactions(
            eq(CLIENT_ID), org.mockito.ArgumentMatchers.isA(SearchParameters.class)))
        .thenReturn(page);
    when(clientTransactionSerializer.serialize(any(), any(Page.class))).thenReturn("[]");

    resource.retrieveAllClientTransactions(CLIENT_ID, uriInfo, null, null);

    verify(context).validateHasReadPermission(ClientApiConstants.CLIENT_CHARGES_RESOURCE_NAME);
    verify(clientTransactionReadPlatformService)
        .retrieveAllTransactions(
            eq(CLIENT_ID), org.mockito.ArgumentMatchers.isA(SearchParameters.class));
  }

  @Test
  void retrieveAllClientTransactions_throwsIfNoPermission() {
    mockClientMapped();
    doThrow(new NoAuthorizationException("no auth")).when(context).validateHasReadPermission(any());

    assertThrows(
        NoAuthorizationException.class,
        () -> resource.retrieveAllClientTransactions(CLIENT_ID, uriInfo, null, null));
    verify(clientTransactionReadPlatformService, never())
        .retrieveAllTransactions(anyLong(), any(SearchParameters.class));
  }

  // --- addNewClientImage ---

  @Test
  void addNewClientImage_withoutAFilePart_isRejectedAsInvalid() {
    mockClientMapped();

    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> resource.addNewClientImage(CLIENT_ID, null, null, null, null));

    assertEquals("file", ex.getErrors().get(0).getParameterName());
    verifyNoInteractions(imageWritePlatformService);
  }

  // --- retrieveImage ---

  @Test
  void retrieveImage_withoutDimensions_returnsEncodedImageWithoutResizing() throws IOException {
    mockClientMapped();
    byte[] pngBytes = samplePngBytes();
    when(imageReadPlatformService.retrieveImage(
            SelfClientsApiResource.CLIENT_IMAGE_ENTITY_TYPE, CLIENT_ID))
        .thenReturn(
            DocumentContent.builder()
                .fileName("avatar.png")
                .contentType("image/png")
                .format("png")
                .stream(new ByteArrayInputStream(pngBytes))
                .build());
    when(contentDetectorManager.detect(any()))
        .thenReturn(
            ContentDetectorContext.builder()
                .fileName("avatar.png")
                .mimeType("image/png")
                .format("png")
                .build());

    Response response = resource.retrieveImage(CLIENT_ID, null, null, null);

    assertEquals(200, response.getStatus());
    String body = readResponseBody(response);
    assertEquals("data:image/png;base64," + Base64.getEncoder().encodeToString(pngBytes), body);
    verify(context).validateHasReadPermission("CLIENTIMAGE");
    verifyNoInteractions(imageResizeContentProcessor);
  }

  @Test
  void retrieveImage_withOnlyMaxWidth_returnsEncodedImageWithoutResizing() throws IOException {
    mockClientMapped();
    byte[] pngBytes = samplePngBytes();
    when(imageReadPlatformService.retrieveImage(
            SelfClientsApiResource.CLIENT_IMAGE_ENTITY_TYPE, CLIENT_ID))
        .thenReturn(
            DocumentContent.builder().fileName("avatar.png").stream(
                    new ByteArrayInputStream(pngBytes))
                .build());
    when(contentDetectorManager.detect(any()))
        .thenReturn(
            ContentDetectorContext.builder()
                .fileName("avatar.png")
                .mimeType("image/png")
                .format("png")
                .build());

    Response response = resource.retrieveImage(CLIENT_ID, 10, null, null);

    assertEquals(200, response.getStatus());
    assertEquals(
        "data:image/png;base64," + Base64.getEncoder().encodeToString(pngBytes),
        readResponseBody(response));
    verifyNoInteractions(imageResizeContentProcessor);
  }

  @Test
  void retrieveImage_withOnlyMaxHeight_returnsEncodedImageWithoutResizing() throws IOException {
    mockClientMapped();
    byte[] pngBytes = samplePngBytes();
    when(imageReadPlatformService.retrieveImage(
            SelfClientsApiResource.CLIENT_IMAGE_ENTITY_TYPE, CLIENT_ID))
        .thenReturn(
            DocumentContent.builder().fileName("avatar.png").stream(
                    new ByteArrayInputStream(pngBytes))
                .build());
    when(contentDetectorManager.detect(any()))
        .thenReturn(
            ContentDetectorContext.builder()
                .fileName("avatar.png")
                .mimeType("image/png")
                .format("png")
                .build());

    Response response = resource.retrieveImage(CLIENT_ID, null, 10, null);

    assertEquals(200, response.getStatus());
    assertEquals(
        "data:image/png;base64," + Base64.getEncoder().encodeToString(pngBytes),
        readResponseBody(response));
    verifyNoInteractions(imageResizeContentProcessor);
  }

  @Test
  void retrieveImage_withValidPositiveDimensions_resizesAndReturnsEncodedImage()
      throws IOException {
    mockClientMapped();
    byte[] pngBytes = samplePngBytes();
    when(imageReadPlatformService.retrieveImage(
            SelfClientsApiResource.CLIENT_IMAGE_ENTITY_TYPE, CLIENT_ID))
        .thenReturn(
            DocumentContent.builder().fileName("avatar.png").stream(
                    new ByteArrayInputStream(pngBytes))
                .build());
    when(contentDetectorManager.detect(any()))
        .thenReturn(
            ContentDetectorContext.builder()
                .fileName("avatar.png")
                .mimeType("image/png")
                .format("png")
                .build());

    Response response = resource.retrieveImage(CLIENT_ID, 10, 10, null);

    assertEquals(200, response.getStatus());
    String body = readResponseBody(response);
    assertTrue(body.startsWith("data:image/png;base64,"));
    byte[] decoded = Base64.getDecoder().decode(body.substring("data:image/png;base64,".length()));
    BufferedImage resized = ImageIO.read(new ByteArrayInputStream(decoded));
    assertNotNull(resized);
    assertTrue(resized.getWidth() <= 10 && resized.getHeight() <= 10);
    verify(imageResizeContentProcessor).process(any(ContentProcessorContext.class));
  }

  @ParameterizedTest
  @CsvSource({
    "0, , maxWidth",
    ", 0, maxHeight",
    "-5, , maxWidth",
    ", -5, maxHeight",
    "0, 100, maxWidth",
    "100, 0, maxHeight",
    "-1, 100, maxWidth",
    "100, -1, maxHeight"
  })
  void retrieveImage_withZeroOrNegativeDimensions_throwsValidationExceptionBeforeImageRead(
      Integer maxWidth, Integer maxHeight, String expectedParam) {
    mockClientMapped();

    PlatformApiDataValidationException exception =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> resource.retrieveImage(CLIENT_ID, maxWidth, maxHeight, null));

    assertEquals(expectedParam, exception.getErrors().get(0).getParameterName());
    verifyNoInteractions(
        imageReadPlatformService, contentDetectorManager, imageResizeContentProcessor);
  }

  @Test
  void retrieveImage_withMissingContentTypeAndFormat_fallsBackSafely() throws IOException {
    mockClientMapped();
    byte[] pngBytes = samplePngBytes();
    when(imageReadPlatformService.retrieveImage(
            SelfClientsApiResource.CLIENT_IMAGE_ENTITY_TYPE, CLIENT_ID))
        .thenReturn(
            DocumentContent.builder().fileName(null).contentType(null).format(null).stream(
                    new ByteArrayInputStream(pngBytes))
                .build());

    Response response = resource.retrieveImage(CLIENT_ID, null, null, null);

    assertEquals(200, response.getStatus());
    assertEquals(
        "data:application/octet-stream;base64," + Base64.getEncoder().encodeToString(pngBytes),
        readResponseBody(response));
    verifyNoInteractions(contentDetectorManager, imageResizeContentProcessor);
  }

  @Test
  void retrieveImage_whenDetectorThrowsAndMetadataMissing_fallsBackSafely() throws IOException {
    mockClientMapped();
    byte[] pngBytes = samplePngBytes();
    when(imageReadPlatformService.retrieveImage(
            SelfClientsApiResource.CLIENT_IMAGE_ENTITY_TYPE, CLIENT_ID))
        .thenReturn(
            DocumentContent.builder().fileName("avatar").stream(new ByteArrayInputStream(pngBytes))
                .build());
    when(contentDetectorManager.detect(any()))
        .thenThrow(new ContentDetectorException(new IllegalArgumentException("missing extension")));

    Response response = resource.retrieveImage(CLIENT_ID, null, null, null);

    assertEquals(200, response.getStatus());
    assertEquals(
        "data:application/octet-stream;base64," + Base64.getEncoder().encodeToString(pngBytes),
        readResponseBody(response));
    verifyNoInteractions(imageResizeContentProcessor);
  }

  @Test
  void retrieveImage_withUnsupportedResizeFormat_skipsResizingInsteadOfFailing()
      throws IOException {
    mockClientMapped();
    byte[] svgBytes =
        "<svg xmlns=\"http://www.w3.org/2000/svg\" />".getBytes(StandardCharsets.UTF_8);
    when(imageReadPlatformService.retrieveImage(
            SelfClientsApiResource.CLIENT_IMAGE_ENTITY_TYPE, CLIENT_ID))
        .thenReturn(
            DocumentContent.builder().fileName("avatar.svg").stream(
                    new ByteArrayInputStream(svgBytes))
                .build());
    when(contentDetectorManager.detect(any()))
        .thenReturn(
            ContentDetectorContext.builder()
                .fileName("avatar.svg")
                .mimeType("image/svg+xml")
                .format("svg")
                .build());

    Response response = resource.retrieveImage(CLIENT_ID, 50, 50, null);

    assertEquals(200, response.getStatus());
    assertEquals(
        "data:image/svg+xml;base64," + Base64.getEncoder().encodeToString(svgBytes),
        readResponseBody(response));
    verifyNoInteractions(imageResizeContentProcessor);
  }

  @Test
  void retrieveImage_throwsIfNoPermission() {
    mockClientMapped();
    doThrow(new NoAuthorizationException("no auth")).when(context).validateHasReadPermission(any());

    assertThrows(
        NoAuthorizationException.class, () -> resource.retrieveImage(CLIENT_ID, null, null, null));
    verifyNoInteractions(imageReadPlatformService, imageResizeContentProcessor);
  }

  private static byte[] samplePngBytes() throws IOException {
    BufferedImage image = new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(image, "png", out);
    return out.toByteArray();
  }

  private static String readResponseBody(Response response) throws IOException {
    StreamingOutput streamingOutput = (StreamingOutput) response.getEntity();
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    streamingOutput.write(out);
    return out.toString(StandardCharsets.UTF_8);
  }

  // --- addNewClientImage ---

  @Test
  void addNewClientImage_checksCreatePermissionAndDelegatesToImageWritePlatformService() {
    mockClientMapped();
    InputStream is = mock(InputStream.class);
    FormDataContentDisposition fileDetails = mock(FormDataContentDisposition.class);
    FormDataBodyPart filePart = mock(FormDataBodyPart.class);

    when(fileDetails.getFileName()).thenReturn("image.png");
    when(filePart.getMediaType()).thenReturn(MediaType.valueOf("image/png"));

    ImageCreateResponse response = new ImageCreateResponse(CLIENT_ID, "image-id");
    when(imageWritePlatformService.createImage(any(ImageCreateRequest.class))).thenReturn(response);

    ImageCreateResponse result =
        resource.addNewClientImage(CLIENT_ID, 123L, is, fileDetails, filePart);

    verify(context).validateHasCreatePermission("CLIENTIMAGE");
    assertNotNull(result);
  }

  @Test
  void addNewClientImage_isRecordedInTheActivityHistory() {
    mockClientMapped();
    mockAuthenticatedUser();
    FormDataContentDisposition fileDetails = mock(FormDataContentDisposition.class);
    FormDataBodyPart filePart = mock(FormDataBodyPart.class);
    when(fileDetails.getFileName()).thenReturn("image.png");
    when(filePart.getMediaType()).thenReturn(MediaType.valueOf("image/png"));
    when(imageWritePlatformService.createImage(any(ImageCreateRequest.class)))
        .thenReturn(new ImageCreateResponse(CLIENT_ID, "image-id"));

    resource.addNewClientImage(CLIENT_ID, 123L, mock(InputStream.class), fileDetails, filePart);

    verify(activityLogService)
        .record(
            ActivityType.PROFILE_IMAGE_CHANGED, ActivityOutcome.SUCCESS, USER_ID, CLIENT_ID, null);
  }

  @Test
  void addNewClientImage_aFailingHistory_doesNotFailTheUpload() {
    mockClientMapped();
    mockAuthenticatedUser();
    FormDataContentDisposition fileDetails = mock(FormDataContentDisposition.class);
    FormDataBodyPart filePart = mock(FormDataBodyPart.class);
    when(fileDetails.getFileName()).thenReturn("image.png");
    when(filePart.getMediaType()).thenReturn(MediaType.valueOf("image/png"));
    ImageCreateResponse response = new ImageCreateResponse(CLIENT_ID, "image-id");
    when(imageWritePlatformService.createImage(any(ImageCreateRequest.class))).thenReturn(response);
    doThrow(new IllegalStateException("history down"))
        .when(activityLogService)
        .record(any(), any(), any(), any(), any());

    ImageCreateResponse result =
        resource.addNewClientImage(CLIENT_ID, 123L, mock(InputStream.class), fileDetails, filePart);

    assertEquals(response, result);
  }

  @Test
  void deleteClientImage_isRecordedInTheActivityHistory() {
    mockClientMapped();
    mockAuthenticatedUser();
    when(imageWritePlatformService.deleteImage(any())).thenReturn(mock(ImageDeleteResponse.class));

    resource.deleteClientImage(CLIENT_ID);

    verify(activityLogService)
        .record(
            ActivityType.PROFILE_IMAGE_REMOVED, ActivityOutcome.SUCCESS, USER_ID, CLIENT_ID, null);
  }

  @Test
  void addNewClientImage_throwsIfNoCreatePermissionAndDoesNotWrite() {
    mockClientMapped();
    InputStream is = mock(InputStream.class);
    FormDataContentDisposition fileDetails = mock(FormDataContentDisposition.class);
    FormDataBodyPart filePart = mock(FormDataBodyPart.class);

    doThrow(new NoAuthorizationException("no auth"))
        .when(context)
        .validateHasCreatePermission("CLIENTIMAGE");

    assertThrows(
        NoAuthorizationException.class,
        () -> resource.addNewClientImage(CLIENT_ID, 123L, is, fileDetails, filePart));
    verify(imageWritePlatformService, never()).createImage(any());
    verify(activityLogService, never()).record(any(), any(), any(), any(), any());
  }

  // --- deleteClientImage ---

  @Test
  void deleteClientImage_throwsIfNoDeletePermission() {
    mockClientMapped();

    doThrow(new NoAuthorizationException("no auth"))
        .when(context)
        .validateHasDeletePermission("CLIENTIMAGE");

    assertThrows(NoAuthorizationException.class, () -> resource.deleteClientImage(CLIENT_ID));
    verify(imageWritePlatformService, never()).deleteImage(any());
  }
}
