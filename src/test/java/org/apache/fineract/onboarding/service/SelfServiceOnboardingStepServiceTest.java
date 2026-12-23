/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.onboarding.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.onboarding.domain.OnboardingProgressData;
import org.apache.fineract.onboarding.domain.OnboardingStepStatus;
import org.apache.fineract.onboarding.domain.SelfServiceOnboardingStep;
import org.apache.fineract.onboarding.domain.SelfServiceOnboardingStepDef;
import org.apache.fineract.onboarding.domain.SelfServiceOnboardingStepDefRepository;
import org.apache.fineract.onboarding.domain.SelfServiceOnboardingStepRepository;
import org.apache.fineract.onboarding.domain.UpdateOnboardingStepRequest;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserClientMapping;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserClientMappingRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@Isolated("Changes the JVM default locale")
class SelfServiceOnboardingStepServiceTest {

  private static final long APP_USER_ID = 1L;
  private static final String STEP_CODE = "IDENTITY_VERIFICATION";

  private final SelfServiceOnboardingStepDefRepository stepDefRepository =
      mock(SelfServiceOnboardingStepDefRepository.class);
  private final SelfServiceOnboardingStepRepository stepRepository =
      mock(SelfServiceOnboardingStepRepository.class);
  private final TransactionDateUtil transactionDateUtil = mock(TransactionDateUtil.class);
  private final AppSelfServiceUserClientMappingRepository userClientMappingRepository =
      mock(AppSelfServiceUserClientMappingRepository.class);
  private final SelfServiceOnboardingStepService service =
      new SelfServiceOnboardingStepService(
          stepDefRepository, stepRepository, transactionDateUtil, userClientMappingRepository);

  private final SelfServiceOnboardingStepDef stepDef =
      SelfServiceOnboardingStepDef.builder().stepCode(STEP_CODE).stepOrder(6).active(true).build();
  private final SelfServiceOnboardingStep step =
      SelfServiceOnboardingStep.builder()
          .appUserId(APP_USER_ID)
          .stepDef(stepDef)
          .status(OnboardingStepStatus.PENDING)
          .build();

  private Locale originalLocale;
  private Locale originalDisplayLocale;
  private Locale originalFormatLocale;

  @BeforeEach
  void setUp() {
    originalLocale = Locale.getDefault();
    originalDisplayLocale = Locale.getDefault(Locale.Category.DISPLAY);
    originalFormatLocale = Locale.getDefault(Locale.Category.FORMAT);
    Locale.setDefault(Locale.forLanguageTag("tr-TR"));
    when(stepRepository.existsByAppUserId(APP_USER_ID)).thenReturn(true);
    when(stepRepository.findByAppUserIdOrdered(APP_USER_ID)).thenReturn(List.of(step));
    when(transactionDateUtil.getCurrentTenantLocalDateTime())
        .thenReturn(LocalDateTime.of(2026, 1, 1, 12, 0));
  }

  @AfterEach
  void restoreLocale() {
    Locale.setDefault(originalLocale);
    Locale.setDefault(Locale.Category.DISPLAY, originalDisplayLocale);
    Locale.setDefault(Locale.Category.FORMAT, originalFormatLocale);
  }

  @ParameterizedTest
  @CsvSource({"identity_verification, IN_PROGRESS", "IDENTITY_VERIFICATION, in_progress"})
  void updateStepAcceptsLowercaseValuesUnderTurkishLocale(String stepCode, String status) {
    when(stepDefRepository.findByStepCodeAndActiveTrue(STEP_CODE)).thenReturn(Optional.of(stepDef));
    when(stepRepository.findByAppUserIdAndStepCode(APP_USER_ID, STEP_CODE))
        .thenReturn(Optional.of(step));
    UpdateOnboardingStepRequest request = new UpdateOnboardingStepRequest();
    request.setStepCode(stepCode);
    request.setStatus(status);

    service.updateStep(APP_USER_ID, request);

    assertEquals(OnboardingStepStatus.IN_PROGRESS, step.getStatus());
    verify(stepRepository).saveAndFlush(step);
  }

  @Test
  void completeStepsUpToAcceptsLowercaseTargetUnderTurkishLocale() {
    when(stepDefRepository.findByStepCode(STEP_CODE)).thenReturn(Optional.of(stepDef));

    service.completeStepsUpTo(APP_USER_ID, "identity_verification");

    assertEquals(OnboardingStepStatus.COMPLETED, step.getStatus());
    verify(stepRepository).saveAll(List.of(step));
  }

  @Test
  void completeStepsUpToByClientIdRejectsUnknownStepCode() {
    AppSelfServiceUser appUser = mock(AppSelfServiceUser.class);
    when(appUser.getId()).thenReturn(APP_USER_ID);
    AppSelfServiceUserClientMapping mapping = mock(AppSelfServiceUserClientMapping.class);
    when(mapping.getAppUser()).thenReturn(appUser);
    when(userClientMappingRepository.fetchByClientId(1L)).thenReturn(mapping);
    when(stepDefRepository.findByStepCode("NOPE")).thenReturn(Optional.empty());

    assertThrows(
        PlatformApiDataValidationException.class,
        () -> service.completeStepsUpToByClientId(1L, "NOPE"));

    verify(stepRepository, never()).saveAll(any());
  }

  @Test
  void completingUpToDoesNotChangeInactiveSteps() {
    SelfServiceOnboardingStepDef target =
        SelfServiceOnboardingStepDef.builder()
            .stepCode(STEP_CODE)
            .stepOrder(2)
            .active(true)
            .build();
    SelfServiceOnboardingStep inactive =
        SelfServiceOnboardingStep.builder()
            .stepDef(SelfServiceOnboardingStepDef.builder().stepOrder(1).active(false).build())
            .status(OnboardingStepStatus.PENDING)
            .build();
    SelfServiceOnboardingStep active =
        SelfServiceOnboardingStep.builder()
            .stepDef(target)
            .status(OnboardingStepStatus.PENDING)
            .build();
    when(stepDefRepository.findByStepCode(STEP_CODE)).thenReturn(Optional.of(target));
    when(stepRepository.findByAppUserIdOrdered(APP_USER_ID)).thenReturn(List.of(inactive, active));

    service.completeStepsUpTo(APP_USER_ID, STEP_CODE);

    assertEquals(OnboardingStepStatus.PENDING, inactive.getStatus());
    assertEquals(OnboardingStepStatus.COMPLETED, active.getStatus());
  }

  @Test
  void progressLeavesOutAStepWhoseDefinitionIsInactive() {
    SelfServiceOnboardingStep done =
        SelfServiceOnboardingStep.builder()
            .appUserId(APP_USER_ID)
            .stepDef(
                SelfServiceOnboardingStepDef.builder()
                    .stepCode("PERSONAL_DATA")
                    .stepOrder(1)
                    .required(true)
                    .active(true)
                    .build())
            .status(OnboardingStepStatus.COMPLETED)
            .build();
    SelfServiceOnboardingStep switchedOff =
        SelfServiceOnboardingStep.builder()
            .appUserId(APP_USER_ID)
            .stepDef(
                SelfServiceOnboardingStepDef.builder()
                    .stepCode("APOLO_VALIDATION")
                    .stepOrder(2)
                    .required(true)
                    .active(false)
                    .build())
            .status(OnboardingStepStatus.PENDING)
            .build();
    when(stepRepository.findByAppUserIdOrdered(APP_USER_ID)).thenReturn(List.of(done, switchedOff));

    OnboardingProgressData progress = service.getProgress(APP_USER_ID);

    assertTrue(progress.isOnboardingComplete());
    assertEquals(1, progress.getTotalSteps());
    assertEquals(100, progress.getProgressPercent());
    assertNull(progress.getCurrentStep());
    assertEquals(1, progress.getSteps().size());
  }

  @Test
  void progressStaysCompleteWhenEveryDefinitionIsInactive() {
    SelfServiceOnboardingStep done =
        SelfServiceOnboardingStep.builder()
            .appUserId(APP_USER_ID)
            .stepDef(
                SelfServiceOnboardingStepDef.builder()
                    .stepCode("PERSONAL_DATA")
                    .stepOrder(1)
                    .required(true)
                    .active(false)
                    .build())
            .status(OnboardingStepStatus.COMPLETED)
            .build();
    when(stepRepository.findByAppUserIdOrdered(APP_USER_ID)).thenReturn(List.of(done));

    OnboardingProgressData progress = service.getProgress(APP_USER_ID);

    assertTrue(progress.isOnboardingComplete());
    assertEquals(0, progress.getTotalSteps());
    assertEquals(100, progress.getProgressPercent());
  }

  @Test
  void progressWithNoStepsIsNotComplete() {
    when(stepRepository.findByAppUserIdOrdered(APP_USER_ID)).thenReturn(List.of());

    OnboardingProgressData progress = service.getProgress(APP_USER_ID);

    assertFalse(progress.isOnboardingComplete());
    assertEquals(0, progress.getProgressPercent());
  }

  @Test
  void updateStepAddsRowsForNewActiveStepsBeforeCountingProgress() {
    SelfServiceOnboardingStepDef existingDef =
        SelfServiceOnboardingStepDef.builder()
            .id(1L)
            .stepCode(STEP_CODE)
            .stepOrder(6)
            .required(true)
            .active(true)
            .build();
    SelfServiceOnboardingStepDef newDef =
        SelfServiceOnboardingStepDef.builder()
            .id(2L)
            .stepCode("APOLO_VALIDATION")
            .stepOrder(7)
            .required(true)
            .active(true)
            .build();
    SelfServiceOnboardingStep existing =
        SelfServiceOnboardingStep.builder()
            .appUserId(APP_USER_ID)
            .stepDef(existingDef)
            .status(OnboardingStepStatus.PENDING)
            .build();
    when(stepRepository.findByAppUserIdOrdered(APP_USER_ID)).thenReturn(List.of(existing));
    when(stepDefRepository.findByActiveTrueOrderByStepOrderAsc())
        .thenReturn(List.of(existingDef, newDef));
    when(stepDefRepository.findByStepCodeAndActiveTrue(STEP_CODE))
        .thenReturn(Optional.of(existingDef));
    when(stepRepository.findByAppUserIdAndStepCode(APP_USER_ID, STEP_CODE))
        .thenReturn(Optional.of(existing));
    UpdateOnboardingStepRequest request = new UpdateOnboardingStepRequest();
    request.setStepCode(STEP_CODE);

    service.updateStep(APP_USER_ID, request);

    verify(stepRepository)
        .saveAll(
            argThat(
                (List<SelfServiceOnboardingStep> rows) ->
                    rows.size() == 1
                        && rows.get(0).getStepDef() == newDef
                        && rows.get(0).getStatus() == OnboardingStepStatus.PENDING));
  }
}
