/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.UriInfo;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.fineract.infrastructure.core.api.ApiRequestParameterHelper;
import org.apache.fineract.infrastructure.core.api.ApiRequestParameterHelper;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.serialization.ApiRequestJsonSerializationSettings;
import org.apache.fineract.infrastructure.core.serialization.DefaultToApiJsonSerializer;
import org.apache.fineract.infrastructure.core.service.SearchParameters;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.infrastructure.security.service.SqlValidator;
import org.apache.fineract.organisation.office.data.OfficeData;
import org.apache.fineract.organisation.office.exception.OfficeNotFoundException;
import org.apache.fineract.organisation.office.service.OfficeReadPlatformService;
import org.apache.fineract.selfservice.office.data.NearestOfficeData;
import org.apache.fineract.selfservice.office.data.NearestOfficeSearch;
import org.apache.fineract.selfservice.office.data.OfficeDetailsData;
import org.apache.fineract.selfservice.office.data.OfficeGeolocationData;
import org.apache.fineract.selfservice.office.data.OfficeServiceData;
import org.apache.fineract.selfservice.office.data.SelfOfficeAddressData;
import org.apache.fineract.selfservice.office.data.SelfOfficeWorkingHoursData;
import org.apache.fineract.selfservice.office.data.SelfOfficeWorkingHoursDayData;
import org.apache.fineract.selfservice.office.service.SelfServiceOfficeReadPlatformService;
import org.apache.fineract.useradministration.domain.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class SelfOfficesApiResourceTest {

  @Mock private SelfOfficeSwaggerMapper officeSwaggerMapper;
  @Mock private PlatformSecurityContext context;
  @Mock private OfficeReadPlatformService readPlatformService;
  @Mock private DefaultToApiJsonSerializer<Object> toApiJsonSerializer;
  @Mock private ApiRequestParameterHelper apiRequestParameterHelper;
  @Mock private SqlValidator sqlValidator;
  @Mock private SelfServiceOfficeReadPlatformService selfServiceOfficeReadPlatformService;

  private final MockEnvironment environment = new MockEnvironment();

  private SelfOfficesApiResource resource;

  private static final Long OFFICE_ID = 1L;
  private static final String FULL_NAME =
      "Centro de Servicios Administrativos de Ciudad Nezahualcóyotl";

  @BeforeEach
  void setUp() {
    resource =
        new SelfOfficesApiResource(
            officeSwaggerMapper,
            context,
            readPlatformService,
            toApiJsonSerializer,
            apiRequestParameterHelper,
            sqlValidator,
            selfServiceOfficeReadPlatformService,
            environment);
  }

  private void mockAuthenticatedUserWithPermission() {
    AppUser user = mock(AppUser.class);
    when(context.authenticatedUser()).thenReturn(user);
  }

  @Test
  void retrieveOfficeDetails_validId_returnsProfileWithEmptySections() {
    mockAuthenticatedUserWithPermission();
    OfficeDetailsData data = OfficeDetailsData.instance(OFFICE_ID, "Head Office", "HO-001");
    when(selfServiceOfficeReadPlatformService.retrieveOfficeDetails(eq(OFFICE_ID), isNull()))
        .thenReturn(data);
    when(toApiJsonSerializer.serialize(data)).thenReturn("{}");

    String result = resource.retrieveOfficeDetails(OFFICE_ID, null);

    assertNotNull(result);
    verify(selfServiceOfficeReadPlatformService).retrieveOfficeDetails(OFFICE_ID, null);
  }

  @Test
  void retrieveOfficeDetails_withFields_passesParsedSections() {
    mockAuthenticatedUserWithPermission();
    OfficeDetailsData data = OfficeDetailsData.instance(OFFICE_ID, "Head Office", "HO-001");
    when(selfServiceOfficeReadPlatformService.retrieveOfficeDetails(
            eq(OFFICE_ID), eq(Set.of("address", "schedule"))))
        .thenReturn(data);
    when(toApiJsonSerializer.serialize(data)).thenReturn("{}");

    String result = resource.retrieveOfficeDetails(OFFICE_ID, "address, schedule");

    assertNotNull(result);
    verify(selfServiceOfficeReadPlatformService)
        .retrieveOfficeDetails(OFFICE_ID, Set.of("address", "schedule"));
    when(selfServiceOfficeReadPlatformService.retrieveOfficeDetails(OFFICE_ID)).thenReturn(data);

    JsonNode profile = new ObjectMapper().readTree(resource.retrieveOfficeDetails(OFFICE_ID, null));

    assertEquals("Head Office", profile.get("name").asString());
    assertTrue(profile.get("fullName").isNull());
    assertTrue(profile.get("address").isEmpty());
    assertTrue(profile.get("geolocation").isEmpty());
    assertTrue(profile.get("schedule").get("days").isEmpty());
    assertTrue(profile.get("services").isEmpty());
  }

  @Test
  void retrieveOfficeDetails_fields_filtersProfileSections() {
    mockAuthenticatedUserWithPermission();
    OfficeDetailsData data = OfficeDetailsData.instance(OFFICE_ID, "Head Office", "HO-001");
    when(selfServiceOfficeReadPlatformService.retrieveOfficeDetails(OFFICE_ID)).thenReturn(data);

    JsonNode profile =
        new ObjectMapper().readTree(resource.retrieveOfficeDetails(OFFICE_ID, "address, schedule"));

    assertTrue(profile.has("id"));
    assertTrue(profile.has("address"));
    assertTrue(profile.has("schedule"));
    assertFalse(profile.has("services"));
    assertFalse(profile.has("geolocation"));
  }

  @Test
  void retrieveOfficeDetails_invalidId_throws() {
    mockAuthenticatedUserWithPermission();
    assertThrows(OfficeNotFoundException.class, () -> resource.retrieveOfficeDetails(-1L, null));
    verify(selfServiceOfficeReadPlatformService, never()).retrieveOfficeDetails(any(), any());
    verify(selfServiceOfficeReadPlatformService, never()).retrieveOfficeDetails(any());
  }

  @Test
  void retrieveOfficeDetails_nullId_throws() {
    mockAuthenticatedUserWithPermission();
    assertThrows(OfficeNotFoundException.class, () -> resource.retrieveOfficeDetails(null, null));
  }

  @Test
  void retrieveOfficeServices_validId_returnsList() {
    mockAuthenticatedUserWithPermission();
    List<OfficeServiceData> data =
        List.of(OfficeServiceData.instance(1L, "Loans", "SVC-001", "Mon-Fri 09:00-17:00"));
    when(selfServiceOfficeReadPlatformService.retrieveOfficeServices(OFFICE_ID)).thenReturn(data);
    when(toApiJsonSerializer.serializeResult(data)).thenReturn("[]");

    String result = resource.retrieveOfficeServices(OFFICE_ID);

    assertNotNull(result);
    verify(selfServiceOfficeReadPlatformService).retrieveOfficeServices(OFFICE_ID);
  }

  @Test
  void retrieveOfficeServices_invalidId_throws() {
    mockAuthenticatedUserWithPermission();
    assertThrows(OfficeNotFoundException.class, () -> resource.retrieveOfficeServices(0L));
  }

  @Test
  void retrieveOfficeGeolocation_validId_returnsData() {
    mockAuthenticatedUserWithPermission();
    OfficeGeolocationData data =
        OfficeGeolocationData.instance(
            new BigDecimal("19.4326077"),
            new BigDecimal("-99.1332080"),
            OfficeGeolocationData.SOURCE_OFFICE_GEOLOCATION);
    when(selfServiceOfficeReadPlatformService.retrieveOfficeGeolocation(OFFICE_ID))
        .thenReturn(data);
    when(toApiJsonSerializer.serialize(data)).thenReturn("{}");

    String result = resource.retrieveOfficeGeolocation(OFFICE_ID);

    assertNotNull(result);
  }

  @Test
  void retrieveOfficeGeolocation_unconfigured_serializesEmptyObjectNotNull() {
    mockAuthenticatedUserWithPermission();
    when(selfServiceOfficeReadPlatformService.retrieveOfficeGeolocation(OFFICE_ID))
        .thenReturn(null);
    ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
    when(toApiJsonSerializer.serialize(captor.capture())).thenReturn("{}");

    String result = resource.retrieveOfficeGeolocation(OFFICE_ID);

    assertEquals("{}", result);
    assertNotNull(captor.getValue());
  }

  @Test
  void retrieveOfficeGeolocation_invalidId_throws() {
    mockAuthenticatedUserWithPermission();
    assertThrows(OfficeNotFoundException.class, () -> resource.retrieveOfficeGeolocation(-5L));
  }

  @Test
  void retrieveOfficeAddress_validId_returnsData() {
    mockAuthenticatedUserWithPermission();
    SelfOfficeAddressData data =
        SelfOfficeAddressData.instance("Av. Reforma 505", "06500", "CDMX", "CDMX", "Mexico");
    when(selfServiceOfficeReadPlatformService.retrieveOfficeAddress(OFFICE_ID)).thenReturn(data);
    when(toApiJsonSerializer.serialize(data)).thenReturn("{}");

    String result = resource.retrieveOfficeAddress(OFFICE_ID);

    assertNotNull(result);
  }

  @Test
  void retrieveOfficeAddress_unconfigured_serializesEmptyObjectNotNull() {
    mockAuthenticatedUserWithPermission();
    when(selfServiceOfficeReadPlatformService.retrieveOfficeAddress(OFFICE_ID)).thenReturn(null);
    ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
    when(toApiJsonSerializer.serialize(captor.capture())).thenReturn("{}");

    String result = resource.retrieveOfficeAddress(OFFICE_ID);

    assertEquals("{}", result);
    assertNotNull(captor.getValue());
  }

  @Test
  void retrieveOfficeAddress_invalidId_throws() {
    mockAuthenticatedUserWithPermission();
    assertThrows(OfficeNotFoundException.class, () -> resource.retrieveOfficeAddress(-1L));
  }

  @Test
  void retrieveOfficeSchedules_validId_returnsSchedule() {
    mockAuthenticatedUserWithPermission();
    SelfOfficeWorkingHoursData data =
        SelfOfficeWorkingHoursData.instance(
            OFFICE_ID,
            List.of(SelfOfficeWorkingHoursDayData.instance("MONDAY", true, "09:00", "17:00")));
    when(selfServiceOfficeReadPlatformService.retrieveOfficeSchedule(OFFICE_ID)).thenReturn(data);
    when(toApiJsonSerializer.serializeResult(data)).thenReturn("{\"officeId\":1,\"days\":[]}");

    String result = resource.retrieveOfficeSchedules(OFFICE_ID);

    assertNotNull(result);
    verify(selfServiceOfficeReadPlatformService).retrieveOfficeSchedule(OFFICE_ID);
  }

  @Test
  void retrieveOfficeSchedules_invalidId_throws() {
    mockAuthenticatedUserWithPermission();
    assertThrows(OfficeNotFoundException.class, () -> resource.retrieveOfficeSchedules(0L));
    verify(selfServiceOfficeReadPlatformService, never()).retrieveOfficeSchedule(any());
  }

  @Test
  void retrieveOffices_withScheduleAndServicesFields_enrichesBulkSections() {
    mockAuthenticatedUserWithPermission();
    OfficeData office = OfficeData.testInstance(OFFICE_ID, "Head Office");
    when(readPlatformService.retrieveAllOffices(eq(false), any())).thenReturn(List.of(office));

    UriInfo uriInfo = mock(UriInfo.class);
    when(uriInfo.getQueryParameters()).thenReturn(new MultivaluedHashMap<>());
    ApiRequestJsonSerializationSettings settings = mock(ApiRequestJsonSerializationSettings.class);
    when(settings.isPartialResponseRequired()).thenReturn(true);
    when(settings.getParametersForPartialResponse())
        .thenReturn(Set.of("id", "name", "schedule", "services"));
    when(apiRequestParameterHelper.process(any())).thenReturn(settings);

    when(selfServiceOfficeReadPlatformService.retrieveOfficeSchedules(List.of(OFFICE_ID)))
        .thenReturn(Map.of(OFFICE_ID, SelfOfficeWorkingHoursData.instance(OFFICE_ID, List.of())));
    when(selfServiceOfficeReadPlatformService.retrieveOfficeServices(List.of(OFFICE_ID)))
        .thenReturn(Map.of(OFFICE_ID, List.of()));
    when(toApiJsonSerializer.serialize(eq(settings), any(java.util.Collection.class), any()))
        .thenReturn("[{}]");

    String result = resource.retrieveOffices(uriInfo, false, null, null);

    assertEquals("[{}]", result);
    verify(selfServiceOfficeReadPlatformService).retrieveOfficeSchedules(List.of(OFFICE_ID));
    verify(selfServiceOfficeReadPlatformService).retrieveOfficeServices(List.of(OFFICE_ID));
    verify(selfServiceOfficeReadPlatformService, never()).retrieveOfficeAddresses(any());
  void retrieveOffices_includesOfficeExtensionsByDefault() {
    mockAuthenticatedUserWithPermission();

    UriInfo uriInfo = mock(UriInfo.class);
    MultivaluedMap<String, String> queryParameters = mock(MultivaluedMap.class);
    ApiRequestJsonSerializationSettings settings = mock(ApiRequestJsonSerializationSettings.class);

    OfficeData office = mock(OfficeData.class);
    when(office.getId()).thenReturn(OFFICE_ID);

    when(uriInfo.getQueryParameters()).thenReturn(queryParameters);
    when(queryParameters.getFirst("fields")).thenReturn(null);
    when(apiRequestParameterHelper.process(queryParameters)).thenReturn(settings);

    List<OfficeData> offices = List.of(office);

    when(readPlatformService.retrieveAllOffices(anyBoolean(), any(SearchParameters.class)))
        .thenReturn(offices);

    when(toApiJsonSerializer.serialize(any(), anyCollection(), anySet()))
        .thenReturn("[{\"id\":1,\"name\":\"Head Office\"}]");

    when(selfServiceOfficeReadPlatformService.retrieveOfficeAddresses(List.of(OFFICE_ID)))
        .thenReturn(
            Map.of(
                OFFICE_ID,
                SelfOfficeAddressData.instance(
                    "Av. Reforma 505", "06500", "CDMX", "CDMX", "Mexico")));

    when(selfServiceOfficeReadPlatformService.retrieveOfficeGeolocations(List.of(OFFICE_ID)))
        .thenReturn(
            Map.of(
                OFFICE_ID,
                OfficeGeolocationData.instance(
                    new BigDecimal("19.4326077"), new BigDecimal("-99.1332080"))));

    when(selfServiceOfficeReadPlatformService.retrieveOfficeFullNames(List.of(OFFICE_ID)))
        .thenReturn(Map.of(OFFICE_ID, FULL_NAME));

    String result = resource.retrieveOffices(uriInfo, false, null, null);

    assertNotNull(result);
    assertTrue(result.contains("\"address\""));
    assertTrue(result.contains("\"geolocation\""));

    assertEquals(FULL_NAME, new ObjectMapper().readTree(result).get(0).get("fullName").asString());

    verify(selfServiceOfficeReadPlatformService).retrieveOfficeAddresses(List.of(OFFICE_ID));
    verify(selfServiceOfficeReadPlatformService).retrieveOfficeGeolocations(List.of(OFFICE_ID));
  }

  private String nearest(String latitude, String longitude, String limit, String fields) {
    return resource.retrieveNearestOffices(
        latitude, longitude, limit, null, null, null, null, null, null, null, fields);
  }

  @Test
  void retrieveOffice_includesFullNameWhenRequested() {
    mockAuthenticatedUserWithPermission();
    UriInfo uriInfo = officeQuery("id, fullName");
    OfficeData office = mock(OfficeData.class);
    when(readPlatformService.retrieveOffice(OFFICE_ID)).thenReturn(office);
    when(toApiJsonSerializer.serialize(any(), eq(office), anySet())).thenReturn("{\"id\":1}");
    when(selfServiceOfficeReadPlatformService.retrieveOfficeFullNames(List.of(OFFICE_ID)))
        .thenReturn(Map.of(OFFICE_ID, FULL_NAME));

    JsonNode response = new ObjectMapper().readTree(resource.retrieveOffice(OFFICE_ID, uriInfo));

    assertEquals(FULL_NAME, response.get("fullName").asString());
  }

  @Test
  void retrieveOffice_respectsFieldSelection() {
    mockAuthenticatedUserWithPermission();
    UriInfo uriInfo = officeQuery("id");
    OfficeData office = mock(OfficeData.class);
    when(readPlatformService.retrieveOffice(OFFICE_ID)).thenReturn(office);
    when(toApiJsonSerializer.serialize(any(), eq(office), anySet())).thenReturn("{\"id\":1}");

    assertFalse(
        new ObjectMapper().readTree(resource.retrieveOffice(OFFICE_ID, uriInfo)).has("fullName"));
    verify(selfServiceOfficeReadPlatformService, never()).retrieveOfficeFullNames(any());
  }

  @Test
  void retrieveOfficeByExternalId_withoutFields_preservesDefaultResponse() {
    mockAuthenticatedUserWithPermission();
    OfficeData office = mockOfficeByExternalId();
    when(office.getId()).thenReturn(OFFICE_ID);
    when(selfServiceOfficeReadPlatformService.retrieveOfficeFullNames(List.of(OFFICE_ID)))
        .thenReturn(Map.of(OFFICE_ID, FULL_NAME));

    var response = resource.retrieveOfficeByExternalId("HO-001", officeQuery(null));

    assertEquals(OFFICE_ID, response.id);
    assertEquals("District Office", response.name);
    assertEquals(FULL_NAME, response.fullName);
    assertNull(response.parentName);
  }

  @Test
  void retrieveOfficeByExternalId_withoutFullName_skipsFullNameLookup() {
    mockAuthenticatedUserWithPermission();
    mockOfficeByExternalId();

    var response = resource.retrieveOfficeByExternalId("HO-001", officeQuery("id"));

    assertNull(response.fullName);
    verify(selfServiceOfficeReadPlatformService, never()).retrieveOfficeFullNames(any());
  }

  @Test
  void retrieveOfficeByExternalId_withFullName_populatesRequestedFullName() {
    mockAuthenticatedUserWithPermission();
    OfficeData office = mockOfficeByExternalId();
    when(office.getId()).thenReturn(OFFICE_ID);
    when(selfServiceOfficeReadPlatformService.retrieveOfficeFullNames(List.of(OFFICE_ID)))
        .thenReturn(Map.of(OFFICE_ID, FULL_NAME));

    var response = resource.retrieveOfficeByExternalId("HO-001", officeQuery("id, fullName "));

    assertEquals(FULL_NAME, response.fullName);
  }

  @Test
  void retrieveOfficeByExternalId_returnsDocumentedParentNameWhenRequested() {
    mockAuthenticatedUserWithPermission();
    OfficeData office = mockOfficeByExternalId();
    when(office.getParentName()).thenReturn("Head Office");

    var response = resource.retrieveOfficeByExternalId("HO-001", officeQuery("id,name,parentName"));

    assertEquals("Head Office", response.parentName);
  }

  private OfficeData mockOfficeByExternalId() {
    OfficeData office = mock(OfficeData.class);
    when(readPlatformService.retrieveOfficeWithExternalId(any())).thenReturn(office);
    var response = new SelfOfficesApiResourceSwagger.GetOfficesResponse();
    response.id = OFFICE_ID;
    response.name = "District Office";
    when(officeSwaggerMapper.toGetOfficesResponse(office)).thenReturn(response);
    return office;
  }

  private UriInfo officeQuery(String fields) {
    UriInfo uriInfo = mock(UriInfo.class);
    MultivaluedMap<String, String> parameters = new MultivaluedHashMap<>();
    if (fields != null) {
      parameters.putSingle("fields", fields);
    }
    when(uriInfo.getQueryParameters()).thenReturn(parameters);
    when(apiRequestParameterHelper.process(parameters)).thenCallRealMethod();
    return uriInfo;
  }

  @Test
  void retrieveNearestOffices_checksReadPermissionBeforeSearching() {
    AppUser user = mock(AppUser.class);
    when(context.authenticatedUser()).thenReturn(user);
    doThrow(new IllegalStateException("denied")).when(user).validateHasReadPermission("OFFICE");

    assertThrows(IllegalStateException.class, () -> nearest("19.4", "-99.1", null, null));
    verify(selfServiceOfficeReadPlatformService, never()).retrieveNearestOffices(any());
  }

  @Test
  void retrieveNearestOffices_passesValidatedSearchAndWritesOpenNowEvenWhenNull() {
    mockAuthenticatedUserWithPermission();
    when(selfServiceOfficeReadPlatformService.retrieveNearestOffices(any()))
        .thenReturn(
            List.of(
                new NearestOfficeData(
                    2L,
                    "Downtown",
                    "BR-001",
                    1L,
                    "Head Office",
                    1240,
                    null,
                    null,
                    null,
                    null,
                    null)));

    JsonNode offices = new ObjectMapper().readTree(nearest("19.4", "-99.1", "3", "address"));

    ArgumentCaptor<NearestOfficeSearch> search = ArgumentCaptor.forClass(NearestOfficeSearch.class);
    verify(selfServiceOfficeReadPlatformService).retrieveNearestOffices(search.capture());
    assertEquals(19.4, search.getValue().latitude());
    assertEquals(-99.1, search.getValue().longitude());
    assertEquals(3, search.getValue().limit());
    assertTrue(search.getValue().includes(NearestOfficeSearch.Section.ADDRESS));
    assertFalse(search.getValue().includes(NearestOfficeSearch.Section.SERVICES));

    assertEquals(1, offices.size());
    assertEquals(1240, offices.get(0).get("distanceMeters").asLong());
    assertTrue(offices.get(0).has("openNow"));
    assertTrue(offices.get(0).get("openNow").isNull());
    assertFalse(offices.get(0).has("address"));
  }

  @Test
  void retrieveNearestOffices_limitAboveConfiguredMaximum_isRejected() {
    mockAuthenticatedUserWithPermission();
    environment.setProperty(SelfOfficesApiResource.NEAREST_MAX_LIMIT_PROPERTY, "8");

    assertThrows(
        PlatformApiDataValidationException.class, () -> nearest("19.4", "-99.1", "9", null));
    verify(selfServiceOfficeReadPlatformService, never()).retrieveNearestOffices(any());
  }

  @Test
  void retrieveNearestOffices_limitWithinConfiguredMaximum_isAccepted() {
    mockAuthenticatedUserWithPermission();
    environment.setProperty(SelfOfficesApiResource.NEAREST_MAX_LIMIT_PROPERTY, "8");
    when(selfServiceOfficeReadPlatformService.retrieveNearestOffices(any())).thenReturn(List.of());

    assertEquals("[]", nearest("19.4", "-99.1", "8", null));
  }
}
