/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.UriInfo;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.selfservice.office.data.BranchData;
import org.apache.fineract.selfservice.office.data.NearestOfficeSearch;
import org.apache.fineract.selfservice.office.service.SelfServiceOfficeReadPlatformService;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Path("/v1/self/services")
@Component
@Tag(name = "Branch services")
@RequiredArgsConstructor
@Produces(MediaType.APPLICATION_JSON)
public class SelfServicesApiResource {
  private static final ObjectMapper JSON = new ObjectMapper();
  private final PlatformSecurityContext context;
  private final SelfServiceOfficeReadPlatformService directory;
  private final OfficeDiscovery offices;

  private List<BranchData.Service> read(String code) {
    context.authenticatedUser().validateHasReadPermission("OFFICE");
    var services = directory.catalog(code);
    if (code != null && services.isEmpty()) throw new jakarta.ws.rs.NotFoundException();
    return services;
  }

  @GET
  @Operation(summary = "Discover active catalog services")
  @ApiResponse(
      responseCode = "200",
      content =
          @Content(
              array = @ArraySchema(schema = @Schema(implementation = BranchData.Service.class))))
  public String catalog() {
    return JSON.writeValueAsString(read(null));
  }

  @GET
  @Path("{code}")
  @Operation(summary = "Get customer instructions and ordered service requirements")
  @ApiResponse(
      responseCode = "200",
      content = @Content(schema = @Schema(implementation = BranchData.Service.class)))
  public String service(@PathParam("code") String code) {
    return JSON.writeValueAsString(read(code).getFirst());
  }

  @GET
  @Path("{code}/offices")
  @Operation(
      summary = "Find active branches offering a service",
      description =
          "Supply both coordinates to rank by distance. Ranked results default to five or the"
              + " configured maximum if lower. The maximum is set by"
              + " fineract.selfservice.offices.nearest.max-limit (default five). radiusKm and limit"
              + " apply to ranked searches.")
  @ApiResponse(
      responseCode = "200",
      content =
          @Content(
              array =
                  @ArraySchema(
                      schema =
                          @Schema(
                              oneOf = {
                                SelfOfficesApiResourceSwagger.GetOfficesResponse.class,
                                SelfOfficesApiResourceSwagger.GetNearestOfficesResponse.class
                              }))))
  public String branches(
      @Context UriInfo uri,
      @PathParam("code") String code,
      @QueryParam("latitude") String latitude,
      @QueryParam("longitude") String longitude,
      @QueryParam("radiusKm") String radius,
      @QueryParam("limit") String limit,
      @QueryParam("fields") String fields) {
    context.authenticatedUser().validateHasReadPermission("OFFICE");
    if (!directory.serviceExists(code)) throw new jakarta.ws.rs.NotFoundException();
    if (latitude == null && longitude == null && radius == null && limit == null)
      return offices.listOffices(uri, false, null, null, code);
    var search =
        NearestOfficeSearch.parse(
            latitude,
            longitude,
            limit,
            radius,
            List.of(),
            null,
            null,
            null,
            null,
            null,
            fields,
            offices.nearestMaxLimit());
    return JSON.writeValueAsString(directory.retrieveNearestOffices(search, code));
  }
}
