/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.faq.api;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.selfservice.faq.data.FaqEventType;
import org.apache.fineract.selfservice.faq.service.FaqCatalog;
import org.apache.fineract.selfservice.faq.service.SelfServiceFaqService;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.springframework.stereotype.Component;

/**
 * Help section of the self-service apps: the frequently asked questions of a channel, kept by each
 * tenant in {@code m_template}, and the anonymous usage events that tell which questions and
 * searches matter most.
 */
@Path("/v1/self/faq")
@Component
@Tag(
    name = "Self FAQ",
    description =
        "Frequently asked questions of the help section, per channel (MOBILE, WEB), and anonymous"
            + " usage events to find the most searched topics.")
@RequiredArgsConstructor
public class SelfFaqApiResource {

  private static final Gson GSON = new Gson();

  /** Accepted fields of POST /events. */
  static final Set<String> EVENT_PARAMS =
      Set.of("channel", "type", "key", "query", "resultCount", "locale");

  /** Longest search text accepted before normalization. */
  static final int MAX_RAW_QUERY = 200;

  private final PlatformSelfServiceSecurityContext context;
  private final SelfServiceFaqService faqService;

  @GET
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Frequently asked questions",
      description =
          "Questions of the channel (default MOBILE) ordered by number. `locale` (or the"
              + " Accept-Language header) picks the language variant of each text; Spanish is the"
              + " fallback. Answers are plain text with \\n line breaks: render them as text.")
  @ApiResponse(responseCode = "200", description = "OK (an empty list when the tenant has none)")
  @ApiResponse(responseCode = "400", description = "Invalid channel")
  public String list(
      @Parameter(description = "Channel, e.g. MOBILE") @QueryParam("channel") final String channel,
      @Parameter(description = "Language, e.g. es or en") @QueryParam("locale") final String locale,
      @HeaderParam(HttpHeaders.ACCEPT_LANGUAGE) final String acceptLanguage) {
    context.authenticatedSelfServiceUser();
    final String parsedChannel = parseChannel(channel);
    return GSON.toJson(
        faqService.catalog(
            parsedChannel, StringUtils.firstNonBlank(locale, firstLanguage(acceptLanguage))));
  }

  @POST
  @Path("events")
  @Consumes({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Record a help usage event",
      description =
          "Body:"
              + " {\"channel\":\"MOBILE\",\"type\":\"VIEW|SEARCH|HELPFUL|NOT_HELPFUL\",\"key\":\"MOBILE_1\",\"query\":\"…\",\"resultCount\":0,\"locale\":\"es\"}."
              + " `key` is required except for SEARCH; `query` is required for SEARCH. Nothing that"
              + " identifies the person is stored: the query is normalized and digit runs and"
              + " e-mails are masked. Always 204 for a valid body, even when the event is not"
              + " counted.")
  @ApiResponse(responseCode = "204", description = "Accepted")
  @ApiResponse(responseCode = "400", description = "Invalid body")
  public Response recordEvent(final String body) {
    final Long userId = context.authenticatedSelfServiceUser().getId();
    final JsonObject json = parseObject(body);
    final List<ApiParameterError> errors = new ArrayList<>();
    for (final String name : json.keySet()) {
      if (!EVENT_PARAMS.contains(name)) {
        errors.add(error("unsupported", "Unsupported parameter '" + name + "'.", name));
      }
    }
    final String channel = parseChannelInto(string(json, "channel"), errors);
    final FaqEventType type = parseType(string(json, "type"), errors);
    final String key = string(json, "key");
    final String query = string(json, "query");
    final Integer resultCount = parseResultCount(json, errors);
    if (type != null && type.needsQuestion() && StringUtils.isBlank(key)) {
      errors.add(error("key.required", "The parameter 'key' is required.", "key"));
    }
    if (type == FaqEventType.SEARCH && StringUtils.isBlank(query)) {
      errors.add(error("query.required", "The parameter 'query' is required.", "query"));
    }
    if (query != null && query.length() > MAX_RAW_QUERY) {
      errors.add(error("query.too.long", "The query is too long.", "query"));
    }
    if (key != null && key.length() > 40) {
      errors.add(error("key.invalid", "Invalid question key.", "key"));
    }
    if (!errors.isEmpty()) {
      throw new PlatformApiDataValidationException(errors);
    }
    faqService.record(
        ThreadLocalContextUtil.getTenant().getTenantIdentifier(),
        userId,
        channel,
        type,
        key,
        query,
        resultCount,
        string(json, "locale"));
    return Response.noContent().build();
  }

  static String parseChannel(final String raw) {
    final List<ApiParameterError> errors = new ArrayList<>();
    final String channel = parseChannelInto(raw, errors);
    if (!errors.isEmpty()) {
      throw new PlatformApiDataValidationException(errors);
    }
    return channel;
  }

  static String parseChannelInto(final String raw, final List<ApiParameterError> errors) {
    if (StringUtils.isBlank(raw)) {
      return FaqCatalog.MOBILE;
    }
    final String channel = raw.trim().toUpperCase(Locale.ROOT);
    if (!FaqCatalog.CHANNEL.matcher(channel).matches()) {
      errors.add(error("channel.invalid", "Invalid channel.", "channel"));
      return null;
    }
    return channel;
  }

  /** Highest-priority language tag in Accept-Language, ignoring wildcards and zero weights. */
  static String firstLanguage(final String header) {
    if (StringUtils.isBlank(header)) {
      return null;
    }
    try {
      return Locale.LanguageRange.parse(header).stream()
          .filter(range -> range.getWeight() > 0 && !range.getRange().contains("*"))
          .map(range -> Locale.forLanguageTag(range.getRange()))
          .filter(locale -> locale.getLanguage().length() == 2)
          .map(Locale::toLanguageTag)
          .findFirst()
          .orElse(null);
    } catch (IllegalArgumentException malformed) {
      // An invalid header should not prevent the FAQ from using its default language.
      return null;
    }
  }

  private static FaqEventType parseType(final String raw, final List<ApiParameterError> errors) {
    if (StringUtils.isBlank(raw)) {
      errors.add(error("type.required", "The parameter 'type' is required.", "type"));
      return null;
    }
    try {
      return FaqEventType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException e) {
      errors.add(error("type.unsupported", "Unsupported event type.", "type"));
      return null;
    }
  }

  private static Integer parseResultCount(
      final JsonObject json, final List<ApiParameterError> errors) {
    final JsonElement el = json.get("resultCount");
    if (el == null || el.isJsonNull()) {
      return null;
    }
    try {
      final int value = el.getAsInt();
      if (value >= 0 && value <= 10_000) {
        return value;
      }
    } catch (RuntimeException ignored) {
      // reported below
    }
    errors.add(
        error("resultCount.invalid", "resultCount must be a whole number from 0.", "resultCount"));
    return null;
  }

  private static JsonObject parseObject(final String body) {
    try {
      final JsonElement el = StringUtils.isBlank(body) ? null : JsonParser.parseString(body);
      if (el != null && el.isJsonObject()) {
        return el.getAsJsonObject();
      }
    } catch (JsonParseException ignored) {
      // reported below
    }
    throw new PlatformApiDataValidationException(
        List.of(error("body.invalid", "The body must be a JSON object.", "body")));
  }

  private static String string(final JsonObject json, final String name) {
    final JsonElement el = json.get(name);
    if (el == null || el.isJsonNull() || !el.isJsonPrimitive()) {
      return null;
    }
    return el.getAsString();
  }

  private static ApiParameterError error(
      final String code, final String message, final String parameter) {
    return ApiParameterError.parameterError("validation.msg.faq." + code, message, parameter);
  }
}
