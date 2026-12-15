/**
 * Licensed to the Apache Software Foundation (ASF) under one or more contributor license
 * agreements. See the NOTICE file distributed with this work for additional information regarding
 * copyright ownership. The ASF licenses this file to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance with the License. You may obtain a
 * copy of the License at
 *
 * <p>http://www.apache.org/licenses/LICENSE-2.0
 *
 * <p>Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either
 * express or implied. See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.fineract.selfservice.registration.api;

import com.google.gson.Gson;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.selfservice.registration.existingclient.ExistingClientOnboardingService;
import org.springframework.stereotype.Component;

/**
 * Public endpoints of the existing-client onboarding ("Ya soy cliente"). See {@link
 * ExistingClientOnboardingService} for the sequence and the limits.
 */
@Path("/v1/self/registration/existing-client")
@Component
@Tag(
    name = "Self Service Registration",
    description = "Mobile banking access for clients that already have a profile")
@RequiredArgsConstructor
public class SelfServiceExistingClientApiResource {

  private static final Gson GSON = new Gson();

  private final ExistingClientOnboardingService service;

  @POST
  @Path("lookup")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Find an existing client",
      description =
          "Body {externalId (CURP or RFC), accountNumber}. Answers lookupId, legalForm, maskedName,"
              + " maskedEmail, maskedMobile and channels. Any mismatch answers 404.")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "OK"),
    @ApiResponse(responseCode = "400", description = "Invalid input"),
    @ApiResponse(responseCode = "404", description = "No client matches"),
    @ApiResponse(responseCode = "409", description = "Already linked or no contact data"),
    @ApiResponse(responseCode = "429", description = "Too many attempts")
  })
  public String lookup(final String body, @Context final HttpServletRequest request) {
    return GSON.toJson(service.lookup(body, request));
  }

  @POST
  @Path("verify")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Check the birth or constitution date and send a code",
      description =
          "Body {lookupId, birthDate (yyyy-MM-dd), channel (email|mobile)}. The code goes to the"
              + " contact data on file.")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Code sent"),
    @ApiResponse(responseCode = "403", description = "Data does not match (attemptsRemaining)"),
    @ApiResponse(responseCode = "410", description = "Verification expired; start again"),
    @ApiResponse(responseCode = "429", description = "Wait before another code")
  })
  public String verify(final String body) {
    return GSON.toJson(service.verify(body));
  }

  @POST
  @Path("resend")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(summary = "Send a new code", description = "Body {lookupId, channel (optional)}.")
  public String resend(final String body) {
    return GSON.toJson(service.resend(body));
  }

  @POST
  @Path("confirm")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Check the code",
      description =
          "Body {lookupId, code}. Opens the completion window used by the biometric validation.")
  public String confirm(final String body) {
    return GSON.toJson(service.confirm(body));
  }

  @POST
  @Path("complete")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Operation(
      summary = "Create the self-service user",
      description =
          "Body {lookupId, code, password, username (optional, 10 digits; defaults to the mobile"
              + " number on file)}. Answers {userId, username}.")
  public String complete(final String body, @Context final HttpServletRequest request) {
    return GSON.toJson(service.complete(body, request));
  }
}
