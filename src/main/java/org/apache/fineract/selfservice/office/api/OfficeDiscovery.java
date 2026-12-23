/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.api;

import jakarta.ws.rs.core.UriInfo;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.infrastructure.core.api.ApiRequestParameterHelper;
import org.apache.fineract.infrastructure.core.serialization.ApiRequestJsonSerializationSettings;
import org.apache.fineract.infrastructure.core.serialization.DefaultToApiJsonSerializer;
import org.apache.fineract.infrastructure.core.service.SearchParameters;
import org.apache.fineract.infrastructure.security.service.SqlValidator;
import org.apache.fineract.organisation.office.data.OfficeData;
import org.apache.fineract.organisation.office.service.OfficeReadPlatformService;
import org.apache.fineract.selfservice.office.data.BranchData;
import org.apache.fineract.selfservice.office.data.NearestOfficeSearch;
import org.apache.fineract.selfservice.office.data.OfficeGeolocationData;
import org.apache.fineract.selfservice.office.data.SelfOfficeAddressData;
import org.apache.fineract.selfservice.office.service.SelfServiceOfficeReadPlatformService;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Shared office response assembly for authorized office and catalog searches. */
@Component
@RequiredArgsConstructor
final class OfficeDiscovery {
  /** The set of parameters that are supported in response for {@link OfficeData}. */
  static final Set<String> RESPONSE_DATA_PARAMETERS =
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
              "geolocation"));

  static final Set<String> OFFICE_LOOKUP_RESPONSE_DATA_PARAMETERS =
      Stream.concat(
              RESPONSE_DATA_PARAMETERS.stream(),
              Stream.of("fullName", "officeType", "status", "statusReason", "plannedReenableOn"))
          .collect(Collectors.toUnmodifiableSet());

  /** The largest {@code limit} accepted by {@code /nearest}; defaults to 5. */
  static final String NEAREST_MAX_LIMIT_PROPERTY = "fineract.selfservice.offices.nearest.max-limit";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  private final SelfOfficeSwaggerMapper officeSwaggerMapper;

  private final OfficeReadPlatformService readPlatformService;
  private final DefaultToApiJsonSerializer<OfficeData> toApiJsonSerializer;
  private final ApiRequestParameterHelper apiRequestParameterHelper;
  private final SqlValidator sqlValidator;
  private final SelfServiceOfficeReadPlatformService selfServiceOfficeReadPlatformService;
  private final Environment environment;

  String listOffices(
      UriInfo uriInfo, boolean includeAllOffices, String orderBy, String sortOrder, String code) {
    if (code != null && (code.isBlank() || code.length() > 100))
      throw new jakarta.ws.rs.BadRequestException("Invalid serviceCode");
    sqlValidator.validate(orderBy);
    sqlValidator.validate(sortOrder);

    final SearchParameters searchParameters =
        SearchParameters.builder().orphansOnly(false).orderBy(orderBy).sortOrder(sortOrder).build();

    var permitted = readPlatformService.retrieveAllOffices(includeAllOffices, searchParameters);
    // Both filters must use the same scope, including when core permits sibling offices.
    List<Long> ids = permitted.stream().map(OfficeData::getId).toList();
    var profiles = selfServiceOfficeReadPlatformService.profiles(ids);
    Set<Long> matching =
        code == null ? null : selfServiceOfficeReadPlatformService.offering(ids, code);
    final Collection<OfficeData> offices =
        permitted.stream()
            .filter(
                o ->
                    !"DISABLED"
                        .equals(
                            profiles.getOrDefault(o.getId(), BranchData.Profile.DEFAULT).status()))
            .filter(o -> matching == null || matching.contains(o.getId()))
            .toList();

    final ApiRequestJsonSerializationSettings settings =
        apiRequestParameterHelper.process(uriInfo.getQueryParameters());

    final String serializedOffices =
        toApiJsonSerializer.serialize(settings, offices, OFFICE_LOOKUP_RESPONSE_DATA_PARAMETERS);

    final Set<String> requestedFields =
        settings.isPartialResponseRequired() ? settings.getParametersForPartialResponse() : null;

    final boolean includeAddress = requestedFields == null || requestedFields.contains("address");

    final boolean includeGeolocation =
        requestedFields == null || requestedFields.contains("geolocation");

    final boolean includeFullName = includesFullName(settings);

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

        putProfile(
            officeJson,
            profiles.getOrDefault(office.getId(), BranchData.Profile.DEFAULT),
            requestedFields);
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

  int nearestMaxLimit() {
    final Integer configured =
        environment.getProperty(
            NEAREST_MAX_LIMIT_PROPERTY, Integer.class, NearestOfficeSearch.DEFAULT_LIMIT);
    return configured == null ? NearestOfficeSearch.DEFAULT_LIMIT : configured;
  }

  static boolean includesFullName(ApiRequestJsonSerializationSettings settings) {
    return !settings.isPartialResponseRequired()
        || settings.getParametersForPartialResponse().contains("fullName");
  }

  static void putProfile(ObjectNode node, BranchData.Profile profile, Set<String> fields) {
    if (fields == null || fields.contains("officeType"))
      node.put("officeType", profile.officeType());
    if (fields == null || fields.contains("status")) node.put("status", profile.status());
    if (profile.statusReason() != null && (fields == null || fields.contains("statusReason")))
      node.put("statusReason", profile.statusReason());
    if (profile.plannedReenableOn() != null
        && (fields == null || fields.contains("plannedReenableOn")))
      node.put("plannedReenableOn", profile.plannedReenableOn());
  }
}
