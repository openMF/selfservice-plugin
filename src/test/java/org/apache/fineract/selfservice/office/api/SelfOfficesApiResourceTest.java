/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.UriInfo;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.fineract.infrastructure.core.api.ApiRequestParameterHelper;
import org.apache.fineract.infrastructure.core.serialization.ApiRequestJsonSerializationSettings;
import org.apache.fineract.infrastructure.core.serialization.DefaultToApiJsonSerializer;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.infrastructure.security.service.SqlValidator;
import org.apache.fineract.organisation.office.data.OfficeData;
import org.apache.fineract.organisation.office.exception.OfficeNotFoundException;
import org.apache.fineract.organisation.office.service.OfficeReadPlatformService;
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

@ExtendWith(MockitoExtension.class)
class SelfOfficesApiResourceTest {

  @Mock private SelfOfficeSwaggerMapper officeSwaggerMapper;
  @Mock private PlatformSecurityContext context;
  @Mock private OfficeReadPlatformService readPlatformService;
  @Mock private DefaultToApiJsonSerializer<Object> toApiJsonSerializer;
  @Mock private ApiRequestParameterHelper apiRequestParameterHelper;
  @Mock private SqlValidator sqlValidator;
  @Mock private SelfServiceOfficeReadPlatformService selfServiceOfficeReadPlatformService;

  private SelfOfficesApiResource resource;

  private static final Long OFFICE_ID = 1L;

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
            selfServiceOfficeReadPlatformService);
  }

  private void mockAuthenticatedUserWithPermission() {
    AppUser user = mock(AppUser.class);
    when(context.authenticatedUser()).thenReturn(user);
  }

  @Test
  void retrieveOfficeDetails_validId_returnsData() {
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
  }

  @Test
  void retrieveOfficeDetails_invalidId_throws() {
    mockAuthenticatedUserWithPermission();
    assertThrows(OfficeNotFoundException.class, () -> resource.retrieveOfficeDetails(-1L, null));
    verify(selfServiceOfficeReadPlatformService, never()).retrieveOfficeDetails(any(), any());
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
  }
}
