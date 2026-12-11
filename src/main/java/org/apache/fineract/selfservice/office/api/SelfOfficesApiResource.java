/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.api;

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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.infrastructure.core.annotation.PartialResponseParameters;
import org.apache.fineract.infrastructure.core.api.ApiRequestParameterHelper;
import org.apache.fineract.infrastructure.core.serialization.ApiRequestJsonSerializationSettings;
import org.apache.fineract.infrastructure.core.serialization.DefaultToApiJsonSerializer;
import org.apache.fineract.infrastructure.core.service.ExternalIdFactory;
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
import org.apache.fineract.selfservice.office.data.SelfOfficeData;
import org.apache.fineract.selfservice.office.data.SelfOfficeWorkingHoursData;
import org.apache.fineract.selfservice.office.service.SelfServiceOfficeReadPlatformService;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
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

  /** The set of parameters that are supported in response for {@link OfficeData}. */
  private static final Set<String> RESPONSE_DATA_PARAMETERS =
      new HashSet<>(
          List.of(
              "id",
              "name",
              "nameDecorated",
              "externalId",
              "openingDate",
              "hierarchy",
              "parentId",
              "parentName",
              "allowedParents",
              "address",
              "geolocation",
              "schedule",
              "services"));
              "geolocation"));

  private static final String RESOURCE_NAME_FOR_PERMISSIONS = "OFFICE";

  /** The largest {@code limit} accepted by {@code /nearest}; defaults to 5. */
  static final String NEAREST_MAX_LIMIT_PROPERTY = "fineract.selfservice.offices.nearest.max-limit";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  private final SelfOfficeSwaggerMapper officeSwaggerMapper;
  private final PlatformSecurityContext context;
  private final OfficeReadPlatformService readPlatformService;
  private final DefaultToApiJsonSerializer<Object> toApiJsonSerializer;
  private final ApiRequestParameterHelper apiRequestParameterHelper;
  private final SqlValidator sqlValidator;
  private final SelfServiceOfficeReadPlatformService selfServiceOfficeReadPlatformService;
  private final Environment environment;

  /**
   * Lists all offices visible to the authenticated self-service user, including address and
   * geolocation information when available.
   */
  @GET
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "List Offices",
      description =
          "Example Requests:\n"
              + "\n"
              + "self/offices\n"
              + "\n"
              + "\n"
              + "self/offices?fields=id,name,openingDate,address,geolocation,schedule,services")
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
          final boolean onlyManualEntries,
      @QueryParam("orderBy") @Parameter(description = "orderBy") final String orderBy,
      @QueryParam("sortOrder") @Parameter(description = "sortOrder") final String sortOrder) {

    context.authenticatedUser().validateHasReadPermission(RESOURCE_NAME_FOR_PERMISSIONS);
    sqlValidator.validate(orderBy);
    sqlValidator.validate(sortOrder);

    final SearchParameters searchParameters =
        SearchParameters.builder().orphansOnly(false).orderBy(orderBy).sortOrder(sortOrder).build();

    final Collection<OfficeData> offices =
        readPlatformService.retrieveAllOffices(onlyManualEntries, searchParameters);

    final ApiRequestJsonSerializationSettings settings =
        apiRequestParameterHelper.process(uriInfo.getQueryParameters());

    final boolean partial = settings.isPartialResponseRequired();
    final Set<String> responseParams =
        settings.getParametersForPartialResponse() != null
            ? settings.getParametersForPartialResponse()
            : Set.of();
    final boolean includeAddress = !partial || responseParams.contains("address");
    final boolean includeGeolocation = partial && responseParams.contains("geolocation");
    final boolean includeSchedule = partial && responseParams.contains("schedule");
    final boolean includeServices = partial && responseParams.contains("services");

    final List<Long> officeIds =
        offices.stream().map(OfficeData::getId).filter(Objects::nonNull).toList();
    final Map<Long, SelfOfficeAddressData> addresses =
        includeAddress
            ? selfServiceOfficeReadPlatformService.retrieveOfficeAddresses(officeIds)
            : Map.of();
    final Map<Long, OfficeGeolocationData> geolocations =
        includeGeolocation
            ? selfServiceOfficeReadPlatformService.retrieveOfficeGeolocations(officeIds)
            : Map.of();
    final Map<Long, SelfOfficeWorkingHoursData> schedules =
        includeSchedule
            ? selfServiceOfficeReadPlatformService.retrieveOfficeSchedules(officeIds)
            : Map.of();
    final Map<Long, Collection<OfficeServiceData>> services =
        includeServices
            ? selfServiceOfficeReadPlatformService.retrieveOfficeServices(officeIds)
            : Map.of();

    final Collection<Object> enriched =
        offices.stream()
            .map(
                office ->
                    (Object)
                        SelfOfficeData.fromOfficeData(
                            office,
                            addresses.get(office.getId()),
                            geolocations.get(office.getId()),
                            schedules.get(office.getId()),
                            services.get(office.getId())))
            .toList();
    return toApiJsonSerializer.serialize(settings, enriched, RESPONSE_DATA_PARAMETERS);
    final String serializedOffices =
        toApiJsonSerializer.serialize(settings, offices, RESPONSE_DATA_PARAMETERS);

    final String fields = uriInfo.getQueryParameters().getFirst("fields");

    final Set<String> requestedFields =
        fields == null || fields.isBlank() ? null : new HashSet<>(Arrays.asList(fields.split(",")));

    final boolean includeAddress = requestedFields == null || requestedFields.contains("address");

    final boolean includeGeolocation =
        requestedFields == null || requestedFields.contains("geolocation");

    final boolean includeFullName = requestedFields == null || requestedFields.contains("fullName");

    if (!includeAddress && !includeGeolocation && !includeFullName) {
      return serializedOffices;
    }

    try {
      final JsonNode root = OBJECT_MAPPER.readTree(serializedOffices);

      if (!(root instanceof ArrayNode officeArray)) {
        return serializedOffices;
      }

      final List<Long> officeIds = new ArrayList<>();
      for (OfficeData office : offices) {
        officeIds.add(office.getId());
      }

      final Map<Long, SelfOfficeAddressData> addresses =
          includeAddress
              ? selfServiceOfficeReadPlatformService.retrieveOfficeAddresses(officeIds)
              : Map.of();

      final Map<Long, OfficeGeolocationData> geolocations =
          includeGeolocation
              ? selfServiceOfficeReadPlatformService.retrieveOfficeGeolocations(officeIds)
              : Map.of();

      final Map<Long, String> fullNames =
          includeFullName
              ? selfServiceOfficeReadPlatformService.retrieveOfficeFullNames(officeIds)
              : Map.of();

      int index = 0;

      for (OfficeData office : offices) {
        if (index >= officeArray.size()) {
          break;
        }

        final JsonNode officeNode = officeArray.get(index++);

        if (!(officeNode instanceof ObjectNode officeJson)) {
          continue;
        }

        if (includeFullName) {
          officeJson.put("fullName", fullNames.get(office.getId()));
        }

        if (includeAddress) {
          final SelfOfficeAddressData address = addresses.get(office.getId());

          if (address != null) {
            officeJson.set(
                "address",
                OBJECT_MAPPER.valueToTree(officeSwaggerMapper.toGetOfficeAddressResponse(address)));
          }
        }

        if (includeGeolocation) {
          final OfficeGeolocationData geolocation = geolocations.get(office.getId());

          if (geolocation != null) {
            officeJson.set(
                "geolocation",
                OBJECT_MAPPER.valueToTree(
                    officeSwaggerMapper.toGetOfficeGeolocationResponse(geolocation)));
          }
        }
      }

      return OBJECT_MAPPER.writeValueAsString(root);
    } catch (Exception exception) {
      throw new IllegalStateException(
          "Failed to enrich office list with address and geolocation data", exception);
    }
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
              + " straight-line distance in meters. Offices without coordinates are skipped."
              + " Coordinates come from the office pin, or else from its active address.\n\n"
              + "Filters combine: services must all be offered; openNow uses the office's weekly"
              + " schedule in the tenant's time zone and drops offices without one. openNow is"
              + " null in the response when an office has no schedule. fields selects the"
              + " optional sections (address, geolocation, schedule, services); all are"
              + " included by default.\n\n"
              + "Example Requests:\n\n"
              + "self/offices/nearest?latitude=19.4326&longitude=-99.1332\n\n"
              + "self/offices/nearest?latitude=19.4326&longitude=-99.1332&limit=3&radiusKm=10"
              + "&services=cash,withdrawal&openNow=true\n\n"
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
                  "Service external IDs or names, comma-separated or repeated, case-insensitive."
                      + " An office must offer all of them. At most 10.")
          final List<String> services,
      @QueryParam("openNow") @Parameter(description = "true to return only offices open now")
          final String openNow,
      @QueryParam("name") @Parameter(description = "Part of the office name, case-insensitive")
          final String name,
      @QueryParam("externalId") @Parameter(description = "The office external ID, exact match")
          final String externalId,
      @QueryParam("city")
          @Parameter(description = "The address city (municipality), case-insensitive")
          final String city,
      @QueryParam("state")
          @Parameter(description = "The address state or province, case-insensitive")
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
            nearestMaxLimit());
    final List<NearestOfficeData> offices =
        selfServiceOfficeReadPlatformService.retrieveNearestOffices(search);
    return OBJECT_MAPPER.writeValueAsString(offices);
  }

  private int nearestMaxLimit() {
    final Integer configured =
        environment.getProperty(
            NEAREST_MAX_LIMIT_PROPERTY, Integer.class, NearestOfficeSearch.DEFAULT_LIMIT);
    return configured == null ? NearestOfficeSearch.DEFAULT_LIMIT : configured;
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
        readPlatformService.retrieveAllOfficesForDropdown();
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
              + "offices/1?fields=id,name,parentName")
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
          readPlatformService.retrieveAllowedParents(officeId);
      office = OfficeData.appendedTemplate(office, allowedParents);
    }
    final String serializedOffice =
        toApiJsonSerializer.serialize(settings, office, RESPONSE_DATA_PARAMETERS);
    final String fields = uriInfo.getQueryParameters().getFirst("fields");
    if (fields != null
        && !fields.isBlank()
        && Arrays.stream(fields.split(",")).map(String::strip).noneMatch("fullName"::equals)) {
      return serializedOffice;
    }
    if (OBJECT_MAPPER.readTree(serializedOffice) instanceof ObjectNode officeJson) {
      officeJson.put("fullName", retrieveFullName(officeId));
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
    "allowedParents"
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
          readPlatformService.retrieveAllowedParents(office.getId());
      office = OfficeData.appendedTemplate(office, allowedParents);
    }
    final var response = officeSwaggerMapper.toGetOfficesResponse(office);
    final Set<String> requestedFields =
        settings.getParametersForPartialResponse().stream()
            .map(String::trim)
            .filter(field -> !field.isEmpty())
            .collect(Collectors.toSet());
    if (requestedFields.isEmpty() || requestedFields.contains("fullName")) {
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
      summary = "Retrieve Consolidated Office Profile",
      description =
          "Returns the office core details along with address, geolocation, weekly schedule, and"
              + " services. Optionally filter sections using the fields query parameter"
              + " (address,geolocation,schedule,services).\n\nExample Requests:\n\nself/offices/1/details\n\nself/offices/1/details?fields=address,schedule")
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
  /**
   * Retrieves the consolidated profile of a specific office, optionally filtered to requested
   * sections.
   *
   * @param officeId the office identifier
   * @param fields optional comma-separated list of sections ({@code address}, {@code geolocation},
   *     {@code schedule}, {@code services})
   * @return JSON representation of the consolidated office profile
   * @throws OfficeNotFoundException if the office does not exist or is outside the user's hierarchy
   */
  public String retrieveOfficeDetails(
      @PathParam("officeId") @Parameter(description = "officeId") final Long officeId,
      @QueryParam("fields")
          @Parameter(
              description =
                  "Optional comma-separated sections: address,geolocation,schedule,services")
          final String fields) {
    context.authenticatedUser().validateHasReadPermission(RESOURCE_NAME_FOR_PERMISSIONS);
    if (officeId == null || officeId <= 0) {
      throw new OfficeNotFoundException(officeId);
    }
    final Set<String> requestedSections = parseRequestedSections(fields);
    final OfficeDetailsData data =
        selfServiceOfficeReadPlatformService.retrieveOfficeDetails(officeId, requestedSections);
    return toApiJsonSerializer.serialize(data);
  public String retrieveOfficeDetails(
      @PathParam("officeId") @Parameter(description = "officeId") final Long officeId,
      @QueryParam("fields")
          @Parameter(description = "Comma-separated address, geolocation, schedule, and services")
          final String fields) {
    validateReadOfficeRequest(officeId);
    final OfficeDetailsData data =
        selfServiceOfficeReadPlatformService.retrieveOfficeDetails(officeId);
    if (fields == null || fields.isBlank()) {
      return OBJECT_MAPPER.writeValueAsString(data);
    }

    final Set<String> requestedFields =
        new HashSet<>(Arrays.stream(fields.split(",")).map(String::strip).toList());
    final ObjectNode profile = OBJECT_MAPPER.valueToTree(data);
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
          "Returns a list of services offered by the office.\n\n"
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
          "Returns the latitude, longitude, and source of the office coordinates. Falls back to"
              + " active address coordinates if no explicit geolocation is configured. Returns an"
              + " empty JSON object {} when unconfigured.\n\nExample Request:\n\nself/offices/1/geolocation")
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
  /**
   * Retrieves the latitude, longitude, and source of a specific office.
   *
   * @param officeId the office identifier
   * @return JSON representation of the geolocation, or {@code {}} if no geolocation is recorded
   * @throws OfficeNotFoundException if the office does not exist or is outside the user's hierarchy
   */
  public String retrieveOfficeGeolocation(
      @PathParam("officeId") @Parameter(description = "officeId") final Long officeId) {
    validateReadOfficeRequest(officeId);
    final OfficeGeolocationData data =
        selfServiceOfficeReadPlatformService.retrieveOfficeGeolocation(officeId);
    return toApiJsonSerializer.serialize(data != null ? data : OfficeGeolocationData.empty());
    return data == null ? "{}" : toApiJsonSerializer.serializeResult(data);
  }

  /** Retrieves the physical address of a specific office. */
  @GET
  @Path("{officeId}/address")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Retrieve Office Address",
      description =
          "Returns the physical address of the office including street, address lines, town/village,"
              + " municipality, county/district, state, country, postal code, address type, and"
              + " coordinates. Returns an empty JSON object {} when unconfigured.\n\nExample Request:\n\nself/offices/1/address")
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
  /**
   * Retrieves the physical address of a specific office.
   *
   * @param officeId the office identifier
   * @return JSON representation of the address, or {@code {}} if unavailable
   * @throws OfficeNotFoundException if the office does not exist or is outside the user's hierarchy
   */
  public String retrieveOfficeAddress(
      @PathParam("officeId") @Parameter(description = "officeId") final Long officeId) {
    validateReadOfficeRequest(officeId);
    final SelfOfficeAddressData data =
        selfServiceOfficeReadPlatformService.retrieveOfficeAddress(officeId);
    return data == null ? "{}" : toApiJsonSerializer.serializeResult(data);
  }

  private void validateReadOfficeRequest(Long officeId) {
    context.authenticatedUser().validateHasReadPermission(RESOURCE_NAME_FOR_PERMISSIONS);
    if (officeId == null || officeId <= 0) {
      throw new OfficeNotFoundException(officeId);
    }
    final SelfOfficeAddressData data =
        selfServiceOfficeReadPlatformService.retrieveOfficeAddress(officeId);
    return toApiJsonSerializer.serialize(data != null ? data : SelfOfficeAddressData.empty());
  }

  @GET
  @Path("{officeId}/schedules")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Retrieve Office Weekly Schedule",
      description =
          "Returns the 7-day weekly working hours schedule of the office ordered Monday to Sunday."
              + " Times are formatted as ISO HH:mm in the tenant's local time. Returns days: []"
              + " when no schedule is configured.\n\nExample Request:\n\nself/offices/1/schedules")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              schema =
                  @Schema(
                      implementation =
                          SelfOfficesApiResourceSwagger.GetOfficeWorkingHoursResponse.class)))
  /**
   * Retrieves the weekly working hours schedule of a specific office.
   *
   * @param officeId the office identifier
   * @return JSON representation of the office weekly schedule
   * @throws OfficeNotFoundException if the office does not exist or is outside the user's hierarchy
   */
  public String retrieveOfficeSchedules(
      @PathParam("officeId") @Parameter(description = "officeId") final Long officeId) {
    context.authenticatedUser().validateHasReadPermission(RESOURCE_NAME_FOR_PERMISSIONS);
    if (officeId == null || officeId <= 0) {
      throw new OfficeNotFoundException(officeId);
    }
    final SelfOfficeWorkingHoursData data =
        selfServiceOfficeReadPlatformService.retrieveOfficeSchedule(officeId);
    return toApiJsonSerializer.serializeResult(data);
  }

  private static Set<String> parseRequestedSections(final String fields) {
    if (fields == null || fields.isBlank()) {
      return null;
    }
    final Set<String> sections =
        Arrays.stream(fields.split(","))
            .map(s -> s.trim().toLowerCase(Locale.ROOT))
            .filter(s -> !s.isEmpty())
            .collect(Collectors.toSet());
    return sections.isEmpty() ? null : sections;
  }
}
