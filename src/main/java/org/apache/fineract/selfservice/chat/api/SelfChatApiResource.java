/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.chat.api;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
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
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.selfservice.chat.domain.ChatConversation;
import org.apache.fineract.selfservice.chat.exception.ChatException;
import org.apache.fineract.selfservice.chat.service.ChatService;
import org.apache.fineract.selfservice.chat.service.ChatSettings;
import org.apache.fineract.selfservice.chat.service.ChatSettingsProvider;
import org.apache.fineract.selfservice.chat.service.ChatwootClient;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.stepup.service.StepUpContact;
import org.apache.fineract.selfservice.support.domain.SupportRequest;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserClientMapping;
import org.springframework.stereotype.Component;

/** Chat of a user with the institution, kept in Chatwoot. */
@Path("/v1/self/chat")
@Component
@Tag(
    name = "Self Chat",
    description =
        "Starts and finds the chats of the user. The messages go straight to the client API of"
            + " Chatwoot, at the conversationUrl of each chat.")
@RequiredArgsConstructor
public class SelfChatApiResource {

  private static final Gson GSON =
      new GsonBuilder().serializeNulls().disableHtmlEscaping().create();
  private static final Pattern REQUEST_ID = Pattern.compile("[0-9A-Za-z-]{8,36}");
  private static final Pattern CHANNEL = Pattern.compile("[A-Z]{2,20}");

  private final PlatformSelfServiceSecurityContext context;
  private final ChatService chatService;
  private final ChatSettingsProvider settingsProvider;

  /** What the client asks for when it starts a chat. */
  record StartRequest(String requestId, String channel, String language) {}

  @GET
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "State of the chat",
      description =
          "`enabled`, and in `conversation` the last chat of the user if it is recent, or null.")
  @ApiResponse(responseCode = "200", description = "OK")
  public String state() {
    final Long userId = context.authenticatedSelfServiceUser().getId();
    final ChatSettings settings = settingsProvider.current();
    final Map<String, Object> body = new LinkedHashMap<>();
    body.put("enabled", settings.enabled());
    body.put(
        "conversation",
        settings.enabled()
            ? chatService.latest(userId, settings).map(c -> toMap(c, settings)).orElse(null)
            : null);
    return GSON.toJson(body);
  }

  @POST
  @Path("/conversations")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Start a chat",
      description =
          "Body: {\"requestId\",\"channel\":\"MOBILE\",\"locale\":\"es\"}. `requestId` is chosen by"
              + " the client: sending it again returns the same chat.")
  @ApiResponse(
      responseCode = "201",
      description = "{folio, conversationUrl, headers, startedAt}; keep it out of the logs")
  @ApiResponse(responseCode = "400", description = "Invalid body, or the chat is off")
  @ApiResponse(responseCode = "429", description = "error.msg.selfservice.chat.rate.limited")
  @ApiResponse(responseCode = "503", description = "error.msg.selfservice.chat.unavailable")
  public Response start(@Parameter(hidden = true) final String body) {
    final AppSelfServiceUser user = context.authenticatedSelfServiceUser();
    final StartRequest request = parse(body);
    final Client client = clientOf(user);
    final StepUpContact contact = StepUpContact.from(user);
    final ChatConversation conversation =
        chatService.start(
            user.getId(),
            client == null ? null : client.getId(),
            new SupportRequest.Contact(
                contact.firstName(),
                contact.lastName(),
                contact.email(),
                contact.mobile(),
                client == null ? null : client.getAccountNumber()),
            request.requestId(),
            request.channel(),
            request.language());
    return Response.status(Response.Status.CREATED)
        .type(MediaType.APPLICATION_JSON)
        .entity(GSON.toJson(toMap(conversation, settingsProvider.current())))
        .build();
  }

  @GET
  @Path("/conversations/{folio}")
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(summary = "A chat of the user by its folio")
  @ApiResponse(responseCode = "200", description = "OK")
  @ApiResponse(responseCode = "404", description = "error.msg.selfservice.chat.not.found")
  public String find(@PathParam("folio") final String folio) {
    final Long userId = context.authenticatedSelfServiceUser().getId();
    final ChatSettings settings = settingsProvider.current();
    if (!settings.enabled()) {
      throw ChatException.disabled();
    }
    return GSON.toJson(toMap(chatService.find(userId, folio), settings));
  }

  private static Map<String, Object> toMap(
      final ChatConversation chat, final ChatSettings settings) {
    final Map<String, Object> body = new LinkedHashMap<>();
    body.put("folio", chat.folio());
    body.put(
        "conversationUrl",
        ChatwootClient.conversationUrl(
            settings.apiUrl(), chat.inbox(), chat.sourceId(), chat.conversationId()));
    body.put(
        "headers",
        settings.apiKey().isEmpty()
            ? Map.of()
            : Map.of(settings.apiKeyHeader(), settings.apiKey()));
    body.put("startedAt", chat.startedAt().toString());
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

  static StartRequest parse(final String body) {
    final JsonObject json = parseObject(body);
    final String requestId = string(json, "requestId");
    if (!REQUEST_ID.matcher(requestId).matches()) {
      throw invalid("requestId.invalid", "Send a unique requestId (a UUID).", "requestId");
    }
    final String channel = StringUtils.defaultIfBlank(string(json, "channel"), "MOBILE");
    if (!CHANNEL.matcher(channel).matches()) {
      throw invalid("channel.invalid", "Invalid channel.", "channel");
    }
    final boolean english = StringUtils.startsWithIgnoreCase(string(json, "locale"), "en");
    return new StartRequest(requestId, channel, english ? "en" : "es");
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
    throw invalid("body.invalid", "The body must be a JSON object.", "body");
  }

  private static String string(final JsonObject json, final String name) {
    final JsonElement el = json.get(name);
    return el == null || !el.isJsonPrimitive() ? "" : el.getAsString().trim();
  }

  private static PlatformApiDataValidationException invalid(
      final String code, final String message, final String parameter) {
    return new PlatformApiDataValidationException(
        List.of(
            ApiParameterError.parameterError(
                "validation.msg.selfservice.chat." + code, message, parameter)));
  }
}
