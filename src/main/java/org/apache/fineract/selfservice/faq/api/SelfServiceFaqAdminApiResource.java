/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.faq.api;

import com.google.gson.Gson;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.selfservice.faq.service.SelfServiceFaqService;
import org.springframework.stereotype.Component;

/**
 * Back-office view of the help usage: which questions are opened most, what people search and which
 * searches find nothing (candidates for new questions). Requires {@code
 * READ_SELFSERVICE_FAQ_STATS}.
 */
@Path("/v1/selfservice/faq")
@Component
@Tag(name = "Self Service FAQ administration", description = "Help usage statistics per channel.")
@RequiredArgsConstructor
public class SelfServiceFaqAdminApiResource {

  static final String RESOURCE_NAME_FOR_PERMISSIONS = "SELFSERVICE_FAQ_STATS";
  static final int DEFAULT_DAYS = 30;
  static final int MAX_DAYS = 366;
  static final int DEFAULT_LIMIT = 10;
  static final int MAX_LIMIT = 100;

  private static final Gson GSON = new Gson();

  private final PlatformSecurityContext context;
  private final SelfServiceFaqService faqService;

  @GET
  @Path("stats")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Help usage statistics",
      description =
          "Most opened questions (with «Was this helpful?» answers), most searched phrases and"
              + " searches without results, for the last `days` days (default 30, max 366), top"
              + " `limit` of each list (default 10, max 100). Counts are anonymous.")
  @ApiResponse(responseCode = "200", description = "OK")
  @ApiResponse(responseCode = "400", description = "Invalid channel, days or limit")
  @ApiResponse(responseCode = "403", description = "Missing READ_SELFSERVICE_FAQ_STATS")
  public String stats(
      @Parameter(description = "Channel, e.g. MOBILE") @QueryParam("channel") final String channel,
      @Parameter(description = "Days back") @QueryParam("days") final String days,
      @Parameter(description = "Rows per list") @QueryParam("limit") final String limit,
      @Parameter(description = "Question language, e.g. en-US") @QueryParam("language") final String language) {
    context.authenticatedUser().validateHasReadPermission(RESOURCE_NAME_FOR_PERMISSIONS);
    final String parsedChannel = SelfFaqApiResource.parseChannel(channel);
    final int parsedDays = parseBounded("days", days, DEFAULT_DAYS, MAX_DAYS);
    final int parsedLimit = parseBounded("limit", limit, DEFAULT_LIMIT, MAX_LIMIT);
    return GSON.toJson(faqService.stats(parsedChannel, parsedDays, parsedLimit, language));
  }

  static int parseBounded(final String name, final String raw, final int fallback, final int max) {
    if (StringUtils.isBlank(raw)) {
      return fallback;
    }
    try {
      final int value = Integer.parseInt(raw.trim());
      if (value >= 1 && value <= max) {
        return value;
      }
    } catch (NumberFormatException ignored) {
      // reported below
    }
    throw new PlatformApiDataValidationException(
        List.of(
            ApiParameterError.parameterError(
                "validation.msg.faq." + name + ".invalid",
                "The parameter '" + name + "' must be a whole number from 1 to " + max + ".",
                name)));
  }
}
