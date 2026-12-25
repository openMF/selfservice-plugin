/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.support.api;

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
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.stepup.domain.StepUpChannel;
import org.apache.fineract.selfservice.stepup.service.StepUpContact;
import org.apache.fineract.selfservice.support.domain.SupportRequest;
import org.apache.fineract.selfservice.support.domain.SupportTopic;
import org.apache.fineract.selfservice.support.service.SupportRequestService;
import org.apache.fineract.selfservice.support.service.SupportSettings;
import org.apache.fineract.selfservice.support.service.SupportSettingsProvider;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserClientMapping;
import org.springframework.stereotype.Component;

/** Messages of a user to the areas of the institution (claims, personal data, customer service). */
@Path("/v1/self/support")
@Component
@Tag(
    name = "Self Support",
    description =
        "Contact requests: sent by e-mail to the area that answers them, to the CRM webhook, and"
            + " kept in the activity history with a folio.")
@RequiredArgsConstructor
public class SelfSupportApiResource {

  static final int MIN_SUBJECT = 3;
  static final int MAX_SUBJECT = 80;
  static final int MIN_MESSAGE = 10;
  static final int MAX_MESSAGE = 2000;

  private static final Gson GSON = new Gson();
  private static final Set<String> PARAMS =
      Set.of("requestId", "topic", "subject", "message", "channel", "locale");
  private static final Pattern REQUEST_ID = Pattern.compile("[0-9A-Za-z-]{8,36}");
  private static final Pattern CHANNEL = Pattern.compile("[A-Z]{2,20}");

  private final PlatformSelfServiceSecurityContext context;
  private final SupportRequestService requestService;
  private final SupportSettingsProvider settingsProvider;

  @GET
  @Path("/topics")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Areas that receive requests",
      description =
          "The areas with a mailbox, and where the person will be answered (masked). `enabled` is"
              + " false, with no topics, when the tenant has not switched this on.")
  @ApiResponse(responseCode = "200", description = "OK")
  public String topics(
      @Parameter(description = "Language, e.g. es or en") @QueryParam("locale")
          final String locale) {
    final AppSelfServiceUser user = context.authenticatedSelfServiceUser();
    final SupportSettings settings = settingsProvider.current();
    final String language = language(locale);
    final List<Map<String, Object>> topics =
        Arrays.stream(SupportTopic.values())
            .filter(topic -> settings.emailOf(topic).isPresent())
            .map(
                topic -> {
                  final Map<String, Object> row = new LinkedHashMap<>();
                  row.put("key", topic.name());
                  row.put("name", topic.label(language));
                  row.put("email", settings.emailOf(topic).orElseThrow());
                  return row;
                })
            .toList();
    final Map<String, Object> body = new LinkedHashMap<>();
    body.put("enabled", !topics.isEmpty());
    body.put("topics", topics);
    body.put("replyTo", StepUpContact.from(user).maskedDestination(StepUpChannel.EMAIL));
    return GSON.toJson(body);
  }

  @POST
  @Path("/requests")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Send a request to an area",
      description =
          "Body: {\"requestId\",\"topic\":\"UNE|ARCO|CUSTOMER_SERVICE\",\"subject\",\"message\","
              + "\"channel\":\"MOBILE\",\"locale\":\"es\"}. `requestId` is chosen by the client:"
              + " sending it again returns the same folio. The contact data comes from the"
              + " institution's records, never from the body.")
  @ApiResponse(responseCode = "201", description = "Stored: {folio, topic, status, createdAt}")
  @ApiResponse(
      responseCode = "400",
      description = "Invalid body, or error.msg.selfservice.support.unavailable")
  @ApiResponse(
      responseCode = "429",
      description = "error.msg.selfservice.support.rate.limited (see Retry-After)")
  public Response create(@Parameter(hidden = true) final String body) {
    final AppSelfServiceUser user = context.authenticatedSelfServiceUser();
    final SupportRequestService.Draft draft = parse(body);
    final Client client = clientOf(user);
    final StepUpContact contact = StepUpContact.from(user);
    final SupportRequest request =
        requestService.submit(
            user.getId(),
            client == null ? null : client.getId(),
            new SupportRequest.Contact(
                contact.firstName(),
                contact.lastName(),
                contact.email(),
                contact.mobile(),
                client == null ? null : client.getAccountNumber()),
            draft);
    return Response.status(Response.Status.CREATED)
        .type(MediaType.APPLICATION_JSON)
        .entity(GSON.toJson(summary(request, false)))
        .build();
  }

  @GET
  @Path("/requests/{folio}")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "A request by its folio",
      description =
          "Only the user's own. `status` is RECEIVED until the e-mail reaches the area, then SENT.")
  @ApiResponse(responseCode = "200", description = "OK")
  @ApiResponse(responseCode = "404", description = "error.msg.selfservice.support.not.found")
  public String find(@PathParam("folio") final String folio) {
    final Long userId = context.authenticatedSelfServiceUser().getId();
    final SupportRequest request = requestService.find(userId, folio);
    final Map<String, Object> body = summary(request, requestService.isDelivered(request));
    body.put("subject", request.subject());
    body.put("message", request.message());
    return GSON.toJson(body);
  }

  private static Map<String, Object> summary(final SupportRequest request, final boolean sent) {
    final Map<String, Object> body = new LinkedHashMap<>();
    body.put("folio", request.folio());
    body.put("topic", request.topic().name());
    body.put("status", sent ? "SENT" : "RECEIVED");
    body.put("createdAt", request.createdAt().toString());
    return body;
  }

  private static Client clientOf(final AppSelfServiceUser user) {
    return user.getAppUserClientMappings() == null
        ? null
        : user.getAppUserClientMappings().stream()
            .map(AppSelfServiceUserClientMapping::getClient)
            .filter(Objects::nonNull)
            .findFirst()
            .orElse(null);
  }

  static SupportRequestService.Draft parse(final String body) {
    final JsonObject json = parseObject(body);
    final List<ApiParameterError> errors = new ArrayList<>();
    for (final String name : json.keySet()) {
      if (!PARAMS.contains(name)) {
        errors.add(error("unsupported", "Unsupported parameter '" + name + "'.", name));
      } else {
        final JsonElement value = json.get(name);
        if (!value.isJsonNull()
            && (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString())) {
          errors.add(error("type.invalid", "The parameter must be a string.", name));
        }
      }
    }
    final String requestId = string(json, "requestId");
    if (!REQUEST_ID.matcher(requestId).matches()) {
      errors.add(error("requestId.invalid", "Send a unique requestId (a UUID).", "requestId"));
    }
    final SupportTopic topic = SupportTopic.parse(string(json, "topic")).orElse(null);
    if (topic == null || topic == SupportTopic.CHAT) {
      errors.add(error("topic.invalid", "Unknown area.", "topic"));
    }
    final String subject = string(json, "subject").replaceAll("\\p{Cntrl}+", " ").trim();
    if (subject.length() < MIN_SUBJECT || subject.length() > MAX_SUBJECT) {
      errors.add(
          error(
              "subject.length",
              "The subject must have " + MIN_SUBJECT + " to " + MAX_SUBJECT + " characters.",
              "subject"));
    }
    final String message = cleanMessage(string(json, "message"));
    if (message.length() < MIN_MESSAGE || message.length() > MAX_MESSAGE) {
      errors.add(
          error(
              "message.length",
              "The message must have " + MIN_MESSAGE + " to " + MAX_MESSAGE + " characters.",
              "message"));
    }
    final String channel =
        StringUtils.defaultIfBlank(string(json, "channel"), "MOBILE").toUpperCase(Locale.ROOT);
    if (!CHANNEL.matcher(channel).matches()) {
      errors.add(error("channel.invalid", "Invalid channel.", "channel"));
    }
    if (!errors.isEmpty()) {
      throw new PlatformApiDataValidationException(errors);
    }
    return new SupportRequestService.Draft(
        requestId, topic, channel, language(string(json, "locale")), subject, message);
  }

  /** Keeps the line breaks of the person and drops every other control character. */
  private static String cleanMessage(final String raw) {
    return raw.replace("\r\n", "\n").replaceAll("[\\p{Cntrl}&&[^\n]]", " ").trim();
  }

  private static String language(final String locale) {
    return StringUtils.startsWithIgnoreCase(StringUtils.trim(locale), "en") ? "en" : "es";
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
    return el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()
        ? ""
        : el.getAsString().trim();
  }

  private static ApiParameterError error(
      final String code, final String message, final String parameter) {
    return ApiParameterError.parameterError(
        "validation.msg.selfservice.support." + code, message, parameter);
  }
}
