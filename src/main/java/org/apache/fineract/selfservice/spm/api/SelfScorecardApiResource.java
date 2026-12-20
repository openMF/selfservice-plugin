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
package org.apache.fineract.selfservice.spm.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.data.DataValidatorBuilder;
import org.apache.fineract.infrastructure.core.exception.InvalidJsonException;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.selfservice.security.guard.SelfServiceOwnershipGuard;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.spm.api.ScorecardApiResource;
import org.apache.fineract.spm.api.SpmApiResource;
import org.apache.fineract.spm.data.QuestionData;
import org.apache.fineract.spm.data.ScorecardData;
import org.apache.fineract.spm.data.ScorecardValue;
import org.apache.fineract.spm.data.SurveyData;
import org.apache.fineract.spm.exception.SurveyNotFoundException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Path("/v1/self/surveys/scorecards")
@Component
@Tag(name = "Self Score Card", description = "")
@RequiredArgsConstructor
public class SelfScorecardApiResource {

  private final PlatformSelfServiceSecurityContext context;
  private final ScorecardApiResource scorecardApiResource;
  private final SelfServiceOwnershipGuard selfServiceOwnershipGuard;
  private final SpmApiResource spmApiResource;

  private static final String RESOURCE_NAME = "scorecard";

  @GET
  @Path("clients/{clientId}")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Transactional
  @Operation(
      summary = "List Scorecards for Client",
      description = "Retrieves all scorecards associated with the given client.")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "OK"),
    @ApiResponse(responseCode = "403", description = "Forbidden"),
    @ApiResponse(responseCode = "404", description = "Not Found")
  })
  public List<ScorecardData> findByClient(@PathParam("clientId") final Long clientId) {

    validateAppSelfServiceUserClientsMapping(clientId);
    return this.scorecardApiResource.findByClient(clientId);
  }

  @POST
  @Path("{surveyId}")
  @Consumes({MediaType.APPLICATION_JSON})
  @Produces({MediaType.APPLICATION_JSON})
  @Transactional
  @Operation(
      summary = "Create a Scorecard",
      description =
          "Submits a scorecard entry for the specified survey.\n\n" + "Mandatory Fields: clientId")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "OK"),
    @ApiResponse(responseCode = "400", description = "Bad Request"),
    @ApiResponse(responseCode = "403", description = "Forbidden"),
    @ApiResponse(responseCode = "404", description = "Not Found")
  })
  public void createScorecard(
      @PathParam("surveyId") final Long surveyId, final ScorecardData scorecardData) {
    // An empty body is deserialized by JAX-RS into null; fail fast with a 400
    // instead of crashing later with a NullPointerException.
    if (scorecardData == null) {
      throw new InvalidJsonException();
    }

    // clientId is mandatory: without it there is no client the scorecard belongs
    // to, so the entry can never be stored. Report a 400 validation error rather
    // than silently accepting the request with a 204 and saving nothing.
    final List<ApiParameterError> dataValidationErrors = new ArrayList<>();
    final DataValidatorBuilder baseDataValidator =
        new DataValidatorBuilder(dataValidationErrors)
            .resource(RESOURCE_NAME)
            .parameter("clientId")
            .value(scorecardData.getClientId())
            .notNull();

    if (!dataValidationErrors.isEmpty()) {
      throw new PlatformApiDataValidationException(dataValidationErrors);
    }

    validateAppSelfServiceUserClientsMapping(scorecardData.getClientId());
    final SurveyData survey = validateSurveyIsActive(surveyId);
    validateScorecardValues(survey, scorecardData.getScorecardValues());
    this.scorecardApiResource.createScorecard(surveyId, scorecardData);
  }

  // GET /v1/self/surveys lists only active surveys, but Fineract stores a scorecard for any
  // survey id, including a deactivated or replaced one, so check it against the same list.
  private SurveyData validateSurveyIsActive(final Long surveyId) {
    return this.spmApiResource.fetchAllSurveys(true).stream()
        .filter(survey -> survey.getId().equals(surveyId))
        .findFirst()
        .orElseThrow(() -> new SurveyNotFoundException(surveyId));
  }

  // Fineract leaves the question or response empty when the ids do not match the survey, and the
  // insert then fails on NOT NULL columns with a 500, so reject such values with a 400 first.
  private void validateScorecardValues(
      final SurveyData survey, final List<ScorecardValue> scorecardValues) {
    if (scorecardValues == null) {
      return;
    }
    final List<QuestionData> questions =
        survey.getQuestionDatas() == null ? List.of() : survey.getQuestionDatas();
    for (final ScorecardValue scorecardValue : scorecardValues) {
      final boolean valid =
          scorecardValue != null
              && scorecardValue.getValue() != null
              && questions.stream()
                  .filter(question -> question.getId().equals(scorecardValue.getQuestionId()))
                  .anyMatch(
                      question ->
                          question.getResponseDatas() != null
                              && question.getResponseDatas().stream()
                                  .anyMatch(
                                      response ->
                                          response
                                              .getId()
                                              .equals(scorecardValue.getResponseId())));
      if (!valid) {
        final List<ApiParameterError> dataValidationErrors = new ArrayList<>();
        new DataValidatorBuilder(dataValidationErrors)
            .resource(RESOURCE_NAME)
            .parameter("scorecardValues")
            .failWithCode(
                "invalid",
                "Each scorecard value needs a value and a questionId and responseId of this"
                    + " survey.");
        throw new PlatformApiDataValidationException(dataValidationErrors);
      }
    }
  }

  private void validateAppSelfServiceUserClientsMapping(final Long clientId) {
    this.selfServiceOwnershipGuard.validateClientOwnership(clientId);
  }
}
