/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.client.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.apache.fineract.onboarding.service.SelfServiceOnboardingStepService;
import org.apache.fineract.selfservice.external.client.ExternalIdentitySystemClient;
import org.apache.fineract.selfservice.registration.api.SelfServiceRetrieveIdentityRequest;
import org.apache.fineract.selfservice.registration.data.PersonIdentityData;
import org.apache.fineract.selfservice.registration.exception.SelfServiceExternalIdentityException;
import org.apache.fineract.selfservice.registration.exception.SelfServiceExternalIdentityNotFoundException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class SelfServiceClientIdentityDataReadPlatformServiceImplTest {

  private static final String EXTERNAL_ID = "ID12345";

  @Mock private ExternalIdentitySystemClient externalIdentitySystemClient;
  @Mock private SelfServiceOnboardingStepService onboardingStepService;
  @Mock private JdbcTemplate jdbcTemplate;

  private SelfServiceClientIdentityDataReadPlatformServiceImpl service;
  private ListAppender<ILoggingEvent> logAppender;
  private Logger logger;
  private Level originalLevel;

  @BeforeEach
  void setUp() {
    service =
        new SelfServiceClientIdentityDataReadPlatformServiceImpl(
            externalIdentitySystemClient, onboardingStepService, jdbcTemplate);

    logger =
        (Logger)
            LoggerFactory.getLogger(SelfServiceClientIdentityDataReadPlatformServiceImpl.class);
    originalLevel = logger.getLevel();
    logger.setLevel(Level.DEBUG);
    logAppender = new ListAppender<>();
    logAppender.start();
    logger.addAppender(logAppender);
  }

  @AfterEach
  void tearDown() {
    logger.detachAppender(logAppender);
    logger.setLevel(originalLevel);
    logAppender.stop();
  }

  @Test
  void retrieveClientIdentityData_doesNotLogThePersonData() throws Exception {
    String json = "{\"firstName\":\"Ana\",\"dateOfBirth\":\"1990-01-01\"}";
    when(externalIdentitySystemClient.sendGetRequest(EXTERNAL_ID))
        .thenReturn(ResponseEntity.ok(new ObjectMapper().readTree(json)));
    when(jdbcTemplate.queryForMap(anyString(), eq(EXTERNAL_ID)))
        .thenThrow(new EmptyResultDataAccessException(1));
    SelfServiceRetrieveIdentityRequest request = new SelfServiceRetrieveIdentityRequest();
    request.setExternalId(EXTERNAL_ID);

    PersonIdentityData data = service.retrieveClientIdentityData(request);

    assertEquals("Ana", data.getFirstName());
    assertTrue(
        logAppender.list.stream()
            .map(ILoggingEvent::getFormattedMessage)
            .noneMatch(
                m ->
                    m.contains("Ana") || m.contains("1990-01-01") || m.contains(EXTERNAL_ID)));
  }

  @Test
  void retrieveClientIdentityData_upstreamFailure_doesNotLogTheExternalId() throws Exception {
    when(externalIdentitySystemClient.sendGetRequest(EXTERNAL_ID))
        .thenThrow(new IllegalStateException("upstream down"));
    SelfServiceRetrieveIdentityRequest request = new SelfServiceRetrieveIdentityRequest();
    request.setExternalId(EXTERNAL_ID);

    assertThrows(
        SelfServiceExternalIdentityException.class,
        () -> service.retrieveClientIdentityData(request));

    assertTrue(
        logAppender.list.stream()
            .map(ILoggingEvent::getFormattedMessage)
            .noneMatch(m -> m.contains(EXTERNAL_ID)));
  }

  @Test
  void retrieveClientIdentityData_upstreamErrorPayload_doesNotLogTheDescription()
      throws Exception {
    String json =
        "{\"status\":\"ERROR\",\"descripcion\":\"La cedula " + EXTERNAL_ID + " no existe\"}";
    when(externalIdentitySystemClient.sendGetRequest(EXTERNAL_ID))
        .thenReturn(ResponseEntity.ok(new ObjectMapper().readTree(json)));
    SelfServiceRetrieveIdentityRequest request = new SelfServiceRetrieveIdentityRequest();
    request.setExternalId(EXTERNAL_ID);

    assertThrows(
        SelfServiceExternalIdentityNotFoundException.class,
        () -> service.retrieveClientIdentityData(request));

    assertTrue(
        logAppender.list.stream()
            .map(ILoggingEvent::getFormattedMessage)
            .noneMatch(m -> m.contains(EXTERNAL_ID) || m.contains("no existe")));
  }
}
