/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

@ExtendWith(MockitoExtension.class)
class RemittanceExternalServiceTest {

  private static final String GATEWAY_HOST = "https://remittance.example.test";

  @Mock private JdbcTemplate jdbcTemplate;

  private ListAppender<ILoggingEvent> logAppender;
  private Logger logger;
  private Level originalLevel;

  @BeforeEach
  void setUp() {
    logger = (Logger) LoggerFactory.getLogger(RemittanceExternalService.class);
    originalLevel = logger.getLevel();
    logger.setLevel(Level.INFO);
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
  void createRemittance_doesNotLogThePersonDataInThePayload() {
    when(jdbcTemplate.queryForList(anyString(), eq("RemittanceService")))
        .thenReturn(
            List.of(
                Map.of("name", "isEnabled", "value", "true"),
                Map.of("name", "host", "value", GATEWAY_HOST)));
    RemittanceExternalService service = new RemittanceExternalService(jdbcTemplate);
    MockRestServiceServer gateway =
        MockRestServiceServer.bindTo(
                (RestTemplate) ReflectionTestUtils.getField(service, "restTemplate"))
            .build();
    gateway
        .expect(requestTo(GATEWAY_HOST + "/default/RIA/transactions"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(withSuccess("{\"pin\":\"PIN1\"}", MediaType.APPLICATION_JSON));

    service.createRemittance(
        "RIA",
        Map.of(
            "sender",
            Map.of("firstName", "Ana", "documentNumber", "AB123456", "dateOfBirth", "1990-01-01")));

    gateway.verify();
    List<String> messages =
        logAppender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    assertTrue(
        messages.stream().anyMatch(message -> message.contains("/default/RIA/transactions")));
    assertFalse(messages.stream().anyMatch(message -> message.contains("AB123456")));
    assertFalse(messages.stream().anyMatch(message -> message.contains("1990-01-01")));
  }
}
