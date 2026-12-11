/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.UriInfo;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.fineract.infrastructure.core.api.ApiRequestParameterHelper;
import org.apache.fineract.infrastructure.core.serialization.CommandProcessingResultJsonSerializer;
import org.apache.fineract.infrastructure.core.serialization.DefaultToApiJsonSerializer;
import org.apache.fineract.infrastructure.core.serialization.ExcludeNothingWithPrettyPrintingOffJsonSerializerGoogleGson;
import org.apache.fineract.infrastructure.core.serialization.GoogleGsonSerializerHelper;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.infrastructure.security.service.SqlValidator;
import org.apache.fineract.organisation.office.data.OfficeData;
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
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Verifies actual JSON serialization contracts for {@link SelfOfficesApiResource} using real
 * Fineract {@link DefaultToApiJsonSerializer} and {@link ApiRequestParameterHelper} instances.
 */
@ExtendWith(MockitoExtension.class)
class SelfOfficesApiSerializationTest {

  @Mock private SelfOfficeSwaggerMapper officeSwaggerMapper;
  @Mock private PlatformSecurityContext context;
  @Mock private OfficeReadPlatformService readPlatformService;
  @Mock private SqlValidator sqlValidator;
  @Mock private SelfServiceOfficeReadPlatformService selfServiceOfficeReadPlatformService;

  private SelfOfficesApiResource resource;

  @BeforeEach
  void setUp() {
    DefaultToApiJsonSerializer<Object> realSerializer =
        new DefaultToApiJsonSerializer<>(
            new ExcludeNothingWithPrettyPrintingOffJsonSerializerGoogleGson(),
            new CommandProcessingResultJsonSerializer(),
            new GoogleGsonSerializerHelper());
    ApiRequestParameterHelper realParamHelper = new ApiRequestParameterHelper();
    resource =
        new SelfOfficesApiResource(
            officeSwaggerMapper,
            context,
            readPlatformService,
            realSerializer,
            realParamHelper,
            sqlValidator,
            selfServiceOfficeReadPlatformService);

    AppUser user = mock(AppUser.class);
    when(context.authenticatedUser()).thenReturn(user);
  }

  @Test
  void emptyAddressAndGeolocationSerializeAsEmptyJsonObjectNotNull() {
    when(selfServiceOfficeReadPlatformService.retrieveOfficeAddress(1L)).thenReturn(null);
    when(selfServiceOfficeReadPlatformService.retrieveOfficeGeolocation(1L)).thenReturn(null);

    assertEquals("{}", resource.retrieveOfficeAddress(1L));
    assertEquals("{}", resource.retrieveOfficeGeolocation(1L));
  }

  @Test
  void scheduleSerializesIsoTimesAndEmptyDaysArray() {
    SelfOfficeWorkingHoursData schedule =
        SelfOfficeWorkingHoursData.instance(
            1L,
            List.of(
                SelfOfficeWorkingHoursDayData.instance("MONDAY", true, "09:00", "17:00"),
                SelfOfficeWorkingHoursDayData.instance("SUNDAY", false, null, null)));
    when(selfServiceOfficeReadPlatformService.retrieveOfficeSchedule(1L)).thenReturn(schedule);

    JsonObject json =
        JsonParser.parseString(resource.retrieveOfficeSchedules(1L)).getAsJsonObject();
    assertEquals(1L, json.get("officeId").getAsLong());
    JsonArray days = json.getAsJsonArray("days");
    assertEquals(2, days.size());
    assertEquals("MONDAY", days.get(0).getAsJsonObject().get("weekday").getAsString());
    assertEquals("09:00", days.get(0).getAsJsonObject().get("openingTime").getAsString());
    assertEquals("17:00", days.get(0).getAsJsonObject().get("closingTime").getAsString());
    assertFalse(days.get(1).getAsJsonObject().get("enabled").getAsBoolean());

    when(selfServiceOfficeReadPlatformService.retrieveOfficeSchedule(2L))
        .thenReturn(SelfOfficeWorkingHoursData.instance(2L, List.of()));
    JsonObject emptyJson =
        JsonParser.parseString(resource.retrieveOfficeSchedules(2L)).getAsJsonObject();
    assertEquals(2L, emptyJson.get("officeId").getAsLong());
    assertEquals(0, emptyJson.getAsJsonArray("days").size());
  }

  @Test
  void consolidatedDetailsSerializesAllSectionsAndSupportsFieldsFilter() {
    OfficeDetailsData full =
        OfficeDetailsData.instance(
            1L,
            "Reforma Branch",
            "HO-001",
            "2009-01-01",
            1L,
            "Head Office",
            SelfOfficeAddressData.empty(),
            OfficeGeolocationData.instance(
                new BigDecimal("19.4326077"),
                new BigDecimal("-99.1332080"),
                OfficeGeolocationData.SOURCE_OFFICE_ADDRESS),
            SelfOfficeWorkingHoursData.instance(1L, List.of()),
            List.of(
                OfficeServiceData.instance(
                    1L, "Account Opening", "SVC-001", "Mon-Fri 09:00-17:00")));
    when(selfServiceOfficeReadPlatformService.retrieveOfficeDetails(1L, null)).thenReturn(full);

    JsonObject json =
        JsonParser.parseString(resource.retrieveOfficeDetails(1L, null)).getAsJsonObject();
    assertEquals("2009-01-01", json.get("openingDate").getAsString());
    assertEquals("Head Office", json.get("parentName").getAsString());
    assertTrue(json.has("address"));
    assertEquals(0, json.getAsJsonObject("address").size());
    assertEquals("OFFICE_ADDRESS", json.getAsJsonObject("geolocation").get("source").getAsString());
    assertEquals(0, json.getAsJsonObject("schedule").getAsJsonArray("days").size());
    assertEquals(1, json.getAsJsonArray("services").size());

    OfficeDetailsData filtered =
        OfficeDetailsData.instance(
            1L,
            "Reforma Branch",
            "HO-001",
            "2009-01-01",
            1L,
            "Head Office",
            null,
            null,
            SelfOfficeWorkingHoursData.instance(1L, List.of()),
            List.of());
    when(selfServiceOfficeReadPlatformService.retrieveOfficeDetails(
            1L, Set.of("schedule", "services")))
        .thenReturn(filtered);

    JsonObject filteredJson =
        JsonParser.parseString(resource.retrieveOfficeDetails(1L, "schedule,services"))
            .getAsJsonObject();
    assertFalse(filteredJson.has("address"));
    assertFalse(filteredJson.has("geolocation"));
    assertTrue(filteredJson.has("schedule"));
    assertTrue(filteredJson.has("services"));
  }

  @Test
  void listOfficesSupportsFieldsParameterForAddressScheduleAndServices() {
    OfficeData office = OfficeData.testInstance(1L, "Head Office");
    when(readPlatformService.retrieveAllOffices(eq(false), any())).thenReturn(List.of(office));
    when(selfServiceOfficeReadPlatformService.retrieveOfficeAddresses(List.of(1L)))
        .thenReturn(
            Map.of(
                1L,
                SelfOfficeAddressData.instance(
                    "Av. Reforma 505", "06500", "Mexico City", "CDMX", "Mexico")));
    when(selfServiceOfficeReadPlatformService.retrieveOfficeSchedules(List.of(1L)))
        .thenReturn(Map.of(1L, SelfOfficeWorkingHoursData.instance(1L, List.of())));
    when(selfServiceOfficeReadPlatformService.retrieveOfficeServices(List.of(1L)))
        .thenReturn(Map.of(1L, List.of()));

    UriInfo uriInfo = mock(UriInfo.class);
    MultivaluedMap<String, String> queryParams = new MultivaluedHashMap<>();
    queryParams.add("fields", "id,name,address,schedule,services");
    when(uriInfo.getQueryParameters()).thenReturn(queryParams);

    JsonArray array =
        JsonParser.parseString(resource.retrieveOffices(uriInfo, false, null, null))
            .getAsJsonArray();
    assertEquals(1, array.size());
    JsonObject first = array.get(0).getAsJsonObject();
    assertEquals(1L, first.get("id").getAsLong());
    assertEquals("Head Office", first.get("name").getAsString());
    assertEquals("CDMX", first.getAsJsonObject("address").get("state").getAsString());
    assertEquals("Mexico", first.getAsJsonObject("address").get("country").getAsString());
    assertTrue(first.has("schedule"));
    assertTrue(first.has("services"));
  }
}
