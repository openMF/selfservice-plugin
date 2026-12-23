/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
  private static final String PIN = "SECRETPIN1";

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

  @ParameterizedTest
  @CsvSource({
    "find, /default/RIA/transactions/{pin}",
    "recipient, /default/RIA/transactions/{pin}/recipient",
    "assign, /default/RIA/transactions/{pin}/payout-assignment",
    "confirm, /default/RIA/transactions/{pin}/payout-confirmation/7",
    "unassign, /v1/remittances/default/transactions/{pin}/payout-assignment",
    "reject, /api/transactions/{pin}/payout-rejection"
  })
  void lookupAndPayoutCalls_doNotLogThePin(String operation, String loggedPath) {
    // DEBUG is on so that a logged response body is caught too
    logger.setLevel(Level.DEBUG);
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
    String url = GATEWAY_HOST + loggedPath.replace("{pin}", PIN);
    String transaction = "{\"pin\":\"" + PIN + "\",\"recipientName\":\"Ana Silva\"}";
    gateway.expect(requestTo(url)).andRespond(withSuccess(transaction, MediaType.APPLICATION_JSON));
    // An I/O failure puts the full URL in the exception message
    gateway.expect(requestTo(url)).andRespond(withException(new IOException("gateway down")));

    assertEquals(transaction, call(service, operation));
    assertThrows(RuntimeException.class, () -> call(service, operation));

    gateway.verify();
    List<String> messages =
        logAppender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    assertFalse(messages.stream().anyMatch(message -> message.contains(PIN)));
    assertFalse(messages.stream().anyMatch(message -> message.contains("Ana Silva")));
    assertTrue(messages.stream().anyMatch(message -> message.contains(GATEWAY_HOST + loggedPath)));
    // A logged stack trace would print that exception message
    assertTrue(logAppender.list.stream().allMatch(event -> event.getThrowableProxy() == null));
  }

  private static String call(RemittanceExternalService service, String operation) {
    Map<String, String> body = Map.of("agent", "SELF_SERVICE");
    return switch (operation) {
      case "find" -> service.findTransaction("RIA", PIN);
      case "recipient" -> service.validateRecipient("RIA", PIN, body);
      case "assign" -> service.assignPayout("RIA", PIN, body);
      case "confirm" -> service.confirmPayout("RIA", PIN, "7", body);
      case "unassign" -> service.unassignPayout("RIA", PIN, body);
      case "reject" -> service.rejectPayout("RIA", PIN, body);
      default -> throw new IllegalArgumentException(operation);
    };
  }
}
