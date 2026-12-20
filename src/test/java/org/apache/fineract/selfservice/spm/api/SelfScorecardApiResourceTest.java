/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.spm.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.List;
import org.apache.fineract.infrastructure.core.exception.InvalidJsonException;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.selfservice.security.exception.SelfServiceAccessDeniedException;
import org.apache.fineract.selfservice.security.guard.SelfServiceOwnershipGuard;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.spm.api.ScorecardApiResource;
import org.apache.fineract.spm.api.SpmApiResource;
import org.apache.fineract.spm.data.QuestionData;
import org.apache.fineract.spm.data.ResponseData;
import org.apache.fineract.spm.data.ScorecardData;
import org.apache.fineract.spm.data.ScorecardValue;
import org.apache.fineract.spm.data.SurveyData;
import org.apache.fineract.spm.exception.SurveyNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SelfScorecardApiResourceTest {

  @Mock private PlatformSelfServiceSecurityContext context;
  @Mock private ScorecardApiResource scorecardApiResource;
  @Mock private SelfServiceOwnershipGuard selfServiceOwnershipGuard;
  @Mock private SpmApiResource spmApiResource;

  private SelfScorecardApiResource resource;

  private static final Long SURVEY_ID = 1L;
  private static final Long CLIENT_ID = 7L;

  @BeforeEach
  void setUp() {
    resource =
        new SelfScorecardApiResource(
            context, scorecardApiResource, selfServiceOwnershipGuard, spmApiResource);
  }

  private static SurveyData survey(final Long id) {
    return new SurveyData(id, null, null, "S" + id, "Survey " + id, null, null, null, null);
  }

  private static ScorecardData scorecardWithClient(final Long clientId) {
    return ScorecardData.instance(null, null, null, SURVEY_ID, null, clientId);
  }

  @Test
  void createScorecard_withClientId_validatesOwnershipBeforeSaving() {
    ScorecardData data = scorecardWithClient(CLIENT_ID);
    when(spmApiResource.fetchAllSurveys(true)).thenReturn(List.of(survey(SURVEY_ID)));

    resource.createScorecard(SURVEY_ID, data);

    // The ownership check must run before the scorecard is saved.
    InOrder inOrder = inOrder(selfServiceOwnershipGuard, scorecardApiResource);
    inOrder.verify(selfServiceOwnershipGuard).validateClientOwnership(CLIENT_ID);
    inOrder.verify(scorecardApiResource).createScorecard(SURVEY_ID, data);
  }

  @Test
  void createScorecard_missingClientId_throwsValidationErrorOnClientId() {
    ScorecardData data = scorecardWithClient(null);

    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> resource.createScorecard(SURVEY_ID, data));

    // The failure is reported on the clientId parameter and nothing is saved.
    verifyNoInteractions(selfServiceOwnershipGuard, scorecardApiResource);
    assertEquals(1, ex.getErrors().size());
    assertEquals("clientId", ex.getErrors().get(0).getParameterName());
  }

  @Test
  void createScorecard_emptyBody_throwsInvalidJsonException() {
    assertThrows(
        InvalidJsonException.class,
        () -> resource.createScorecard(SURVEY_ID, (ScorecardData) null));

    verifyNoInteractions(selfServiceOwnershipGuard, scorecardApiResource);
  }

  @Test
  void createScorecard_ownershipCheckFails_doesNotSave() {
    ScorecardData data = scorecardWithClient(CLIENT_ID);
    doThrow(new SelfServiceAccessDeniedException(1L, "CLIENT", CLIENT_ID))
        .when(selfServiceOwnershipGuard)
        .validateClientOwnership(CLIENT_ID);

    assertThrows(
        SelfServiceAccessDeniedException.class, () -> resource.createScorecard(SURVEY_ID, data));

    verify(scorecardApiResource, never()).createScorecard(anyLong(), any(ScorecardData.class));
  }

  @Test
  void createScorecard_inactiveSurvey_isNotFoundAndNotSaved() {
    final Long inactiveSurveyId = 2L;
    ScorecardData data = scorecardWithClient(CLIENT_ID);
    when(spmApiResource.fetchAllSurveys(true)).thenReturn(List.of(survey(SURVEY_ID)));

    assertThrows(
        SurveyNotFoundException.class, () -> resource.createScorecard(inactiveSurveyId, data));

    verify(selfServiceOwnershipGuard).validateClientOwnership(CLIENT_ID);
    verify(scorecardApiResource, never()).createScorecard(anyLong(), any(ScorecardData.class));
  }

  @Test
  void createScorecard_unknownScorecardValue_isBadRequestAndNotSaved() {
    final SurveyData survey = survey(SURVEY_ID);
    survey.setQuestionDatas(
        List.of(
            new QuestionData(
                10L, List.of(new ResponseData(100L, "Yes", 1, 1)), null, "Q", "Q", null, 1)));
    when(spmApiResource.fetchAllSurveys(true)).thenReturn(List.of(survey));

    final List<List<ScorecardValue>> invalid =
        List.of(
            List.of(ScorecardValue.instance(999999L, 100L, 1, null)), // unknown question
            List.of(ScorecardValue.instance(10L, 999L, 1, null)), // response of no such question
            List.of(ScorecardValue.instance(10L, 100L, null, null)), // missing value
            Arrays.asList((ScorecardValue) null)); // null entry
    for (List<ScorecardValue> values : invalid) {
      ScorecardData data = scorecardWithClient(CLIENT_ID);
      data.setScorecardValues(values);

      PlatformApiDataValidationException ex =
          assertThrows(
              PlatformApiDataValidationException.class,
              () -> resource.createScorecard(SURVEY_ID, data));
      assertEquals("scorecardValues", ex.getErrors().get(0).getParameterName());
    }
    verify(scorecardApiResource, never()).createScorecard(anyLong(), any(ScorecardData.class));

    ScorecardData valid = scorecardWithClient(CLIENT_ID);
    valid.setScorecardValues(List.of(ScorecardValue.instance(10L, 100L, 1, null)));
    resource.createScorecard(SURVEY_ID, valid);
    verify(scorecardApiResource).createScorecard(SURVEY_ID, valid);
  }
}
