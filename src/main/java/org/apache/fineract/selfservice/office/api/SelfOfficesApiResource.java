/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.api;

import static org.apache.fineract.selfservice.office.api.OfficeDiscovery.NEAREST_MAX_LIMIT_PROPERTY;
import static org.apache.fineract.selfservice.office.api.OfficeDiscovery.OFFICE_LOOKUP_RESPONSE_DATA_PARAMETERS;
import static org.apache.fineract.selfservice.office.api.OfficeDiscovery.RESPONSE_DATA_PARAMETERS;
import static org.apache.fineract.selfservice.office.api.OfficeDiscovery.includesFullName;
import static org.apache.fineract.selfservice.office.api.OfficeDiscovery.putProfile;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.UriInfo;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.Locale;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.infrastructure.core.annotation.PartialResponseParameters;
import org.apache.fineract.infrastructure.core.api.ApiRequestParameterHelper;
import org.apache.fineract.infrastructure.core.serialization.ApiRequestJsonSerializationSettings;
import org.apache.fineract.infrastructure.core.serialization.DefaultToApiJsonSerializer;
import org.apache.fineract.infrastructure.core.service.ExternalIdFactory;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.organisation.office.data.OfficeData;
import org.apache.fineract.organisation.office.exception.OfficeNotFoundException;
import org.apache.fineract.organisation.office.service.OfficeReadPlatformService;
import org.apache.fineract.selfservice.office.data.BranchData;
import org.apache.fineract.selfservice.office.data.NearestOfficeData;
import org.apache.fineract.selfservice.office.data.NearestOfficeSearch;
import org.apache.fineract.selfservice.office.data.OfficeDetailsData;
import org.apache.fineract.selfservice.office.data.OfficeGeolocationData;
import org.apache.fineract.selfservice.office.data.OfficeServiceData;
import org.apache.fineract.selfservice.office.data.SelfOfficeAddressData;
import org.apache.fineract.selfservice.office.data.SelfOfficeWorkingHoursData;
import org.apache.fineract.selfservice.office.service.SelfServiceOfficeReadPlatformService;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * JAX-RS resource exposing self-service office endpoints under {@code /v1/self/offices}.
 *
 * <p>Provides read-only access to office information for authenticated self-service users. All
 * endpoints enforce hierarchy-based security scoping so that a user can only query offices within
 * their own organizational hierarchy.
 */
@Path("/v1/self/offices")
@Component
@Tag(
    name = "Offices",
    description =
        "Offices are used to model an MFIs structure. A hierarchical representation of offices is"
            + " supported. There will always be at least one office (which represents the MFI or an"
            + " MFIs head office). All subsequent offices added must have a parent office.")
@RequiredArgsConstructor
public class SelfOfficesApiResource {

  private static final String RESOURCE_NAME_FOR_PERMISSIONS = "OFFICE";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  private final SelfOfficeSwaggerMapper officeSwaggerMapper;
  private final PlatformSecurityContext context;
  private final OfficeReadPlatformService readPlatformService;
  private final DefaultToApiJsonSerializer<OfficeData> toApiJsonSerializer;
  private final ApiRequestParameterHelper apiRequestParameterHelper;

  private final SelfServiceOfficeReadPlatformService selfServiceOfficeReadPlatformService;
  private final OfficeDiscovery offices;

  /**
   * Lists all offices visible to the authenticated self-service user, including address and
   * geolocation information when available.
   */
  @GET
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "List active offices",
      parameters =
          @Parameter(
              name = "serviceCode",
              in = io.swagger.v3.oas.annotations.enums.ParameterIn.QUERY,
              description =
                  "Active catalog service code, 1 to 100 characters. Filters the offices selected"
                      + " by includeAllOffices."),
      description =
          "Example Requests:\n"
              + "\n"
              + "offices\n"
              + "\n"
              + "\n"
              + "offices?fields=id,name,openingDate,address,geolocation")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              array =
                  @ArraySchema(
                      schema =
                          @Schema(
                              implementation =
                                  SelfOfficesApiResourceSwagger.GetOfficesResponse.class))))
  public String retrieveOffices(
      @Context final UriInfo uriInfo,
      @DefaultValue("false")
          @QueryParam("includeAllOffices")
          @Parameter(description = "includeAllOffices")
          final boolean includeAllOffices,
      @QueryParam("orderBy") @Parameter(description = "orderBy") final String orderBy,
      @QueryParam("sortOrder") @Parameter(description = "sortOrder") final String sortOrder) {

    context.authenticatedUser().validateHasReadPermission(RESOURCE_NAME_FOR_PERMISSIONS);
    return offices.listOffices(
        uriInfo,
        includeAllOffices,
        orderBy,
        sortOrder,
        uriInfo.getQueryParameters().getFirst("serviceCode"));
  }

  /**
   * Finds the offices nearest to a point, ordered by distance, within the authenticated user's
   * office hierarchy.
   */
  @GET
  @Path("nearest")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Find Nearest Offices",
      description =
          "Returns the offices nearest to the given coordinates, closest first, with the"
              + " straight-line distance in meters. Offices without coordinates are skipped. Fixed"
              + " offices use the pin or active address. Mobile offices use nextStop coordinates"
              + " and visit times.\n\n"
              + "Filters combine: services must all be offered; for fixed branches openNow uses the"
              + " weekly schedule in the tenant's time zone and drops offices without one. openNow"
              + " is null for fixed offices without a weekly schedule. For mobile offices it"
              + " indicates whether the next stop is ongoing. fields selects the optional sections"
              + " (address, geolocation, schedule, services); all are included by default.\n\n"
              + "Example Requests:\n\n"
              + "self/offices/nearest?latitude=19.4326&longitude=-99.1332\n\n"
              + "self/offices/nearest?latitude=19.4326&longitude=-99.1332&limit=3&radiusKm=10&services=cash,withdrawal&openNow=true\n\n"
              + "self/offices/nearest?latitude=19.4326&longitude=-99.1332&name=centro"
              + "&fields=address")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              array =
                  @ArraySchema(
                      schema =
                          @Schema(
                              implementation =
                                  SelfOfficesApiResourceSwagger.GetNearestOfficesResponse.class))))
  @ApiResponse(responseCode = "400", description = "A parameter is missing or invalid")
  public String retrieveNearestOffices(
      @QueryParam("latitude")
          @Parameter(description = "Latitude in decimal degrees, -90 to 90", required = true)
          final String latitude,
      @QueryParam("longitude")
          @Parameter(description = "Longitude in decimal degrees, -180 to 180", required = true)
          final String longitude,
      @QueryParam("limit")
          @Parameter(
              description =
                  "Maximum number of offices to return. Defaults to 5, which is also the"
                      + " default maximum ("
                      + NEAREST_MAX_LIMIT_PROPERTY
                      + ").")
          final String limit,
      @QueryParam("radiusKm")
          @Parameter(description = "Only return offices within this many kilometers")
          final String radiusKm,
      @QueryParam("services")
          @Parameter(
              description =
                  "Catalog codes, service external IDs or names, comma-separated or repeated,"
                      + " case-insensitive. An office must offer all of them. At most 10.")
          final List<String> services,
      @QueryParam("openNow") @Parameter(description = "true to return only offices open now")
          final String openNow,
      @QueryParam("name") @Parameter(description = "Part of the office name, case-insensitive")
          final String name,
      @QueryParam("externalId") @Parameter(description = "The office external ID, exact match")
          final String externalId,
      @QueryParam("city")
          @Parameter(
              description = "Registered office city, including mobile branches, case-insensitive")
          final String city,
      @QueryParam("state")
          @Parameter(
              description =
                  "Registered office state or province, including mobile branches,"
                      + " case-insensitive")
          final String state,
      @QueryParam("fields")
          @Parameter(
              description = "Comma-separated sections: address, geolocation, schedule, services")
          final String fields) {
    context.authenticatedUser().validateHasReadPermission(RESOURCE_NAME_FOR_PERMISSIONS);
    final NearestOfficeSearch search =
        NearestOfficeSearch.parse(
            latitude,
            longitude,
            limit,
            radiusKm,
            services,
            openNow,
            name,
            externalId,
            city,
            state,
            fields,
            offices.nearestMaxLimit());
    final List<NearestOfficeData> offices =
        selfServiceOfficeReadPlatformService.retrieveNearestOffices(search);
    return OBJECT_MAPPER.writeValueAsString(offices);
  }

  /**
   * Retrieves the office creation template containing default fields and allowed parent offices.
   */
  @GET
  @Path("template")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Retrieve Office Details Template",
      description =
          "This is a convenience resource. It can be useful when building maintenance user"
              + " interface screens for client applications. The template data returned consists of"
              + " any or all of:\n"
              + "\n"
              + "Field Defaults\n"
              + "Allowed description Lists\n"
              + "Example Request:\n"
              + "\n"
              + "offices/template")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              schema =
                  @Schema(
                      implementation =
                          SelfOfficesApiResourceSwagger.GetOfficesTemplateResponse.class)))
  public String retrieveOfficeTemplate(@Context final UriInfo uriInfo) {
    context.authenticatedUser().validateHasReadPermission(RESOURCE_NAME_FOR_PERMISSIONS);
    OfficeData office = readPlatformService.retrieveNewOfficeTemplate();
    final Collection<OfficeData> allowedParents =
        activeParents(readPlatformService.retrieveAllOfficesForDropdown());
    office = OfficeData.appendedTemplate(office, allowedParents);
    final ApiRequestJsonSerializationSettings settings =
        apiRequestParameterHelper.process(uriInfo.getQueryParameters());
    return toApiJsonSerializer.serialize(settings, office, RESPONSE_DATA_PARAMETERS);
  }

  /** Retrieves a single office by its database identifier. */
  @GET
  @Path("{officeId}")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Retrieve an Office",
      description =
          "Example Requests:\n"
              + "\n"
              + "offices/1\n"
              + "\n"
              + "\n"
              + "offices/1?template=true\n"
              + "\n"
              + "\n"
              + "offices/1?fields=id,name,parentName\n"
              + "\n"
              + "offices/1?fields=id,address,geolocation")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              schema =
                  @Schema(implementation = SelfOfficesApiResourceSwagger.GetOfficesResponse.class)))
  public String retrieveOffice(
      @PathParam("officeId") @Parameter(description = "officeId") final Long officeId,
      @Context final UriInfo uriInfo) {
    context.authenticatedUser().validateHasReadPermission(RESOURCE_NAME_FOR_PERMISSIONS);
    final ApiRequestJsonSerializationSettings settings =
        apiRequestParameterHelper.process(uriInfo.getQueryParameters());
    OfficeData office = readPlatformService.retrieveOffice(officeId);
    if (settings.isTemplate()) {
      final Collection<OfficeData> allowedParents =
          activeParents(readPlatformService.retrieveAllowedParents(officeId));
      office = OfficeData.appendedTemplate(office, allowedParents);
    }
    final String serializedOffice =
        toApiJsonSerializer.serialize(settings, office, OFFICE_LOOKUP_RESPONSE_DATA_PARAMETERS);
    final Set<String> requestedFields = settings.getParametersForPartialResponse();
    final boolean includeFullName = includesFullName(settings);
    final boolean includeAddress = requestedFields.contains("address");
    final boolean includeGeolocation = requestedFields.contains("geolocation");

    if (OBJECT_MAPPER.readTree(serializedOffice) instanceof ObjectNode officeJson) {
      putProfile(
          officeJson,
          profile(officeId),
          settings.isPartialResponseRequired() ? requestedFields : null);
      if (includeFullName) {
        officeJson.put("fullName", retrieveFullName(officeId));
      }
      if (includeAddress) {
        final SelfOfficeAddressData address =
            selfServiceOfficeReadPlatformService.retrieveOfficeAddress(officeId);
        if (address != null) {
          officeJson.set(
              "address",
              OBJECT_MAPPER.valueToTree(officeSwaggerMapper.toGetOfficeAddressResponse(address)));
        }
      }
      if (includeGeolocation) {
        final OfficeGeolocationData geolocation =
            selfServiceOfficeReadPlatformService.retrieveOfficeGeolocation(officeId);
        if (geolocation != null) {
          officeJson.set(
              "geolocation",
              OBJECT_MAPPER.valueToTree(
                  officeSwaggerMapper.toGetOfficeGeolocationResponse(geolocation)));
        }
      }
      return OBJECT_MAPPER.writeValueAsString(officeJson);
    }
    return serializedOffice;
  }

  /** Retrieves a single office by its external identifier. */
  @GET
  @Path("/external-id/{externalId}")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Retrieve an Office using external id",
      description =
          "Example Requests:\n"
              + "\n"
              + "offices/external-id/asd123\n"
              + "\n"
              + "\n"
              + "offices/external-id/asd123?template=true\n"
              + "\n"
              + "\n"
              + "offices/external-id/asd123?fields=id,name,parentName")
  @PartialResponseParameters({
    "id",
    "name",
    "fullName",
    "nameDecorated",
    "externalId",
    "openingDate",
    "hierarchy",
    "parentName",
    "dateFormat",
    "locale",
    "address",
    "geolocation",
    "allowedParents",
    "officeType",
    "status",
    "statusReason",
    "plannedReenableOn"
  })
  public SelfOfficesApiResourceSwagger.GetOfficesResponse retrieveOfficeByExternalId(
      @PathParam("externalId") @Parameter(description = "externalId") final String externalId,
      @Context final UriInfo uriInfo) {
    context.authenticatedUser().validateHasReadPermission(RESOURCE_NAME_FOR_PERMISSIONS);
    final ApiRequestJsonSerializationSettings settings =
        apiRequestParameterHelper.process(uriInfo.getQueryParameters());
    OfficeData office =
        readPlatformService.retrieveOfficeWithExternalId(ExternalIdFactory.produce(externalId));
    if (settings.isTemplate()) {
      final Collection<OfficeData> allowedParents =
          activeParents(readPlatformService.retrieveAllowedParents(office.getId()));
      office = OfficeData.appendedTemplate(office, allowedParents);
    }
    final var response = officeSwaggerMapper.toGetOfficesResponse(office);
    final Set<String> requestedFields =
        settings.getParametersForPartialResponse().stream()
            .map(String::trim)
            .filter(field -> !field.isEmpty())
            .collect(Collectors.toSet());
    boolean all = requestedFields.isEmpty();
    if (all
        || requestedFields.stream()
            .anyMatch(
                Set.of("officeType", "status", "statusReason", "plannedReenableOn")::contains)) {
      var operational = profile(office.getId());
      if (all || requestedFields.contains("officeType"))
        response.officeType = operational.officeType();
      if (all || requestedFields.contains("status")) response.status = operational.status();
      if (all || requestedFields.contains("statusReason"))
        response.statusReason = operational.statusReason();
      if (all || requestedFields.contains("plannedReenableOn"))
        response.plannedReenableOn = operational.plannedReenableOn();
    }
    if (all || requestedFields.contains("fullName")) {
      response.fullName = retrieveFullName(office.getId());
    }
    if (requestedFields.contains("parentName")) {
      response.parentName = office.getParentName();
    }
    return response;
  }

  private String retrieveFullName(final Long officeId) {
    return selfServiceOfficeReadPlatformService
        .retrieveOfficeFullNames(List.of(officeId))
        .get(officeId);
  }

  /** Retrieves the customer-facing profile of a specific office. */
  @GET
  @Path("{officeId}/details")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Retrieve Office Details",
      description =
          "Returns the office details, address, geolocation, weekly schedule, and services. "
              + "Use fields to select profile sections; core details are always included.")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              schema =
                  @Schema(
                      implementation =
                          SelfOfficesApiResourceSwagger.GetOfficeDetailsResponse.class)))
  public String retrieveOfficeDetails(
      @PathParam("officeId") @Parameter(description = "officeId") final Long officeId,
      @QueryParam("fields")
          @Parameter(description = "Comma-separated address, geolocation, schedule, and services")
          final String fields) {
    validateReadOfficeRequest(officeId);
    final OfficeDetailsData data =
        selfServiceOfficeReadPlatformService.retrieveOfficeDetails(officeId);
    final ObjectNode profile = OBJECT_MAPPER.valueToTree(data);
    putProfile(profile, profile(officeId), null);
    if (fields == null || fields.isBlank()) return OBJECT_MAPPER.writeValueAsString(profile);

    final Set<String> requestedFields =
        new HashSet<>(Arrays.stream(fields.split(","))
            .map(String::strip)
            .map(field -> field.toLowerCase(Locale.ROOT))
            .toList());
    for (String section : List.of("address", "geolocation", "schedule", "services")) {
      if (!requestedFields.contains(section)) {
        profile.remove(section);
      }
    }
    return OBJECT_MAPPER.writeValueAsString(profile);
  }

  /** Retrieves a specific office's opening and closing times for the week. */
  @GET
  @Path("{officeId}/schedules")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Retrieve Office Schedule",
      description =
          "Returns local working hours ordered from Monday to Sunday, with an empty list when"
              + " unconfigured.")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content = @Content(schema = @Schema(implementation = SelfOfficeWorkingHoursData.class)))
  public String retrieveOfficeSchedule(
      @PathParam("officeId") @Parameter(description = "officeId") final Long officeId) {
    validateReadOfficeRequest(officeId);
    return OBJECT_MAPPER.writeValueAsString(
        selfServiceOfficeReadPlatformService.retrieveOfficeSchedule(officeId));
  }

  /** Retrieves the list of services offered by a specific office. */
  @GET
  @Path("{officeId}/services")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Retrieve Office Services",
      description =
          "Active assignments with customer instructions and ordered requirements. Standalone"
              + " services have an empty requirements array.\n\n"
              + "Example Request:\n\n"
              + "self/offices/1/services")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              array =
                  @ArraySchema(
                      schema =
                          @Schema(
                              implementation =
                                  SelfOfficesApiResourceSwagger.GetOfficeServicesResponse.class))))
  public String retrieveOfficeServices(
      @PathParam("officeId") @Parameter(description = "officeId") final Long officeId) {
    validateReadOfficeRequest(officeId);
    final Collection<OfficeServiceData> data =
        selfServiceOfficeReadPlatformService.retrieveOfficeServices(officeId);
    return toApiJsonSerializer.serializeResult(data);
  }

  /** Retrieves the latitude and longitude of a specific office. */
  @GET
  @Path("{officeId}/geolocation")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Retrieve Office Geolocation",
      description =
          "Returns the office coordinates and their source, or an empty object if unconfigured.\n\n"
              + "Example Request:\n\n"
              + "self/offices/1/geolocation")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              schema =
                  @Schema(
                      implementation =
                          SelfOfficesApiResourceSwagger.GetOfficeGeolocationResponse.class)))
  public String retrieveOfficeGeolocation(
      @PathParam("officeId") @Parameter(description = "officeId") final Long officeId) {
    validateReadOfficeRequest(officeId);
    final OfficeGeolocationData data =
        selfServiceOfficeReadPlatformService.retrieveOfficeGeolocation(officeId);
    return data == null ? "{}" : toApiJsonSerializer.serializeResult(data);
  }

  /** Retrieves the physical address of a specific office. */
  @GET
  @Path("{officeId}/address")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Retrieve Office Address",
      description =
          "Returns the full physical address of the office, or an empty object if unconfigured.\n\n"
              + "Example Request:\n\n"
              + "self/offices/1/address")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              schema =
                  @Schema(
                      implementation =
                          SelfOfficesApiResourceSwagger.GetOfficeAddressResponse.class)))
  public String retrieveOfficeAddress(
      @PathParam("officeId") @Parameter(description = "officeId") final Long officeId) {
    validateReadOfficeRequest(officeId);
    final SelfOfficeAddressData data =
        selfServiceOfficeReadPlatformService.retrieveOfficeAddress(officeId);
    return data == null ? "{}" : toApiJsonSerializer.serializeResult(data);
  }

  private Collection<OfficeData> activeParents(Collection<OfficeData> parents) {
    var profiles =
        selfServiceOfficeReadPlatformService.profiles(
            parents.stream().map(OfficeData::getId).toList());
    return parents.stream()
        .filter(
            o ->
                !"DISABLED"
                    .equals(profiles.getOrDefault(o.getId(), BranchData.Profile.DEFAULT).status()))
        .toList();
  }

  private BranchData.Profile profile(Long id) {
    return selfServiceOfficeReadPlatformService
        .profiles(List.of(id))
        .getOrDefault(id, BranchData.Profile.DEFAULT);
  }

  @GET
  @Path("{officeId}/mobile-stops")
  @Produces(MediaType.APPLICATION_JSON)
  @Operation(summary = "Active mobile stops in tenant-local occurrence order")
  @ApiResponse(
      responseCode = "200",
      content =
          @Content(array = @ArraySchema(schema = @Schema(implementation = BranchData.Stop.class))))
  public String mobileStops(@PathParam("officeId") Long id) {
    validateReadOfficeRequest(id);
    return OBJECT_MAPPER.writeValueAsString(selfServiceOfficeReadPlatformService.mobileStops(id));
  }

  private void validateReadOfficeRequest(Long officeId) {
    context.authenticatedUser().validateHasReadPermission(RESOURCE_NAME_FOR_PERMISSIONS);
    if (officeId == null || officeId <= 0) {
      throw new OfficeNotFoundException(officeId);
    }
  }
}
