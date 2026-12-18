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
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.List;
import java.util.Map;
import org.apache.fineract.selfservice.account.data.PinTransferRequest;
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
class PinExternalTransferServiceTest {

  private static final String GATEWAY_HOST = "https://pin.example.test";

  @Mock private JdbcTemplate jdbcTemplate;

  private ListAppender<ILoggingEvent> logAppender;
  private Logger logger;
  private Level originalLevel;

  @BeforeEach
  void setUp() {
    logger = (Logger) LoggerFactory.getLogger(PinExternalTransferService.class);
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
  void executePinTransfer_doesNotLogThePersonDataInThePayload() {
    when(jdbcTemplate.queryForList(anyString(), eq("PinService")))
        .thenReturn(
            List.of(
                Map.of("name", "isEnabled", "value", "true"),
                Map.of("name", "host", "value", GATEWAY_HOST)));
    PinExternalTransferService service = new PinExternalTransferService(jdbcTemplate);
    MockRestServiceServer gateway =
        MockRestServiceServer.bindTo(
                (RestTemplate) ReflectionTestUtils.getField(service, "restTemplate"))
            .build();
    gateway
        .expect(requestTo(GATEWAY_HOST + "/api/v1/transfers/transfer"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(withSuccess("{\"status\":\"OK\"}", MediaType.APPLICATION_JSON));
    PinTransferRequest request = new PinTransferRequest();
    request.setOriginCustomerId("108760321");
    request.setOriginCustomerName("Ana Silva");
    request.setOriginIban("CR05015202001026284066");
    request.setDestinationEmail("ana@example.com");

    service.executePinTransfer(request);

    gateway.verify();
    List<String> messages =
        logAppender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    assertTrue(
        messages.stream().anyMatch(message -> message.contains("/api/v1/transfers/transfer")));
    assertFalse(messages.stream().anyMatch(message -> message.contains("108760321")));
    assertFalse(messages.stream().anyMatch(message -> message.contains("CR05015202001026284066")));
    assertFalse(messages.stream().anyMatch(message -> message.contains("ana@example.com")));
  }

  @Test
  void getAccountInfo_doesNotLogTheHolderDataInTheResponse() {
    when(jdbcTemplate.queryForList(anyString(), eq("PinService")))
        .thenReturn(
            List.of(
                Map.of("name", "isEnabled", "value", "true"),
                Map.of("name", "host", "value", GATEWAY_HOST)));
    PinExternalTransferService service = new PinExternalTransferService(jdbcTemplate);
    MockRestServiceServer gateway =
        MockRestServiceServer.bindTo(
                (RestTemplate) ReflectionTestUtils.getField(service, "restTemplate"))
            .build();
    String body = "{\"holder\":\"Ana Mora\",\"holderId\":\"112345678\"}";
    gateway
        .expect(requestTo(GATEWAY_HOST + "/api/v1/accounts/CR05015202001026284066/info"))
        .andExpect(method(HttpMethod.GET))
        .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

    String result = service.getAccountInfo("CR05015202001026284066");

    gateway.verify();
    assertEquals(body, result);
    List<String> messages =
        logAppender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    assertFalse(messages.stream().anyMatch(message -> message.contains("Ana Mora")));
    assertFalse(messages.stream().anyMatch(message -> message.contains("112345678")));
    assertTrue(
        messages.stream().anyMatch(message -> message.contains("/api/v1/accounts/{iban}/info")));
    assertFalse(messages.stream().anyMatch(message -> message.contains("CR05015202001026284066")));
  }

  @Test
  void getAccountInfo_doesNotLogTheIbanWhenTheRequestFails() {
    when(jdbcTemplate.queryForList(anyString(), eq("PinService")))
        .thenReturn(
            List.of(
                Map.of("name", "isEnabled", "value", "true"),
                Map.of("name", "host", "value", GATEWAY_HOST)));
    PinExternalTransferService service = new PinExternalTransferService(jdbcTemplate);
    MockRestServiceServer gateway =
        MockRestServiceServer.bindTo(
                (RestTemplate) ReflectionTestUtils.getField(service, "restTemplate"))
            .build();
    gateway
        .expect(requestTo(GATEWAY_HOST + "/api/v1/accounts/CR05015202001026284066/info"))
        .andExpect(method(HttpMethod.GET))
        .andRespond(withServerError());

    assertThrows(RuntimeException.class, () -> service.getAccountInfo("CR05015202001026284066"));

    gateway.verify();
    List<String> messages =
        logAppender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    assertTrue(
        messages.stream().anyMatch(message -> message.contains("/api/v1/accounts/{iban}/info")));
    assertFalse(messages.stream().anyMatch(message -> message.contains("CR05015202001026284066")));
  }
}
