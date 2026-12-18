/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.apache.fineract.infrastructure.core.exception.GeneralPlatformDomainRuleException;
import org.apache.fineract.selfservice.account.data.SinpeSubscriptionEditRequest;
import org.apache.fineract.selfservice.account.data.SinpeSubscriptionRequest;
import org.apache.fineract.selfservice.account.data.SinpeTransferRequest;
import org.apache.fineract.selfservice.account.exception.SinpeGatewayRejectedException;
import org.apache.fineract.selfservice.account.exception.SinpeGatewayUncertainOutcomeException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

@ExtendWith(MockitoExtension.class)
class SinpeExternalApiClientTest {

  private static final String SERVICE_NAME = "SinpeService";
  private static final String GATEWAY_HOST = "https://sinpe.example.test";
  private static final String PII_NAME = "Maria Perez";
  private static final String PII_IBAN = "CR05015202001026284066";
  private static final String PII_PHONE = "88887777";
  private static final String PII_TOKEN = "secret-token-999";

  @Mock private JdbcTemplate jdbcTemplate;

  private SinpeExternalApiClient client;
  private MockRestServiceServer gateway;
  private Logger logger;
  private Level originalLevel;
  private ListAppender<ILoggingEvent> logAppender;

  @BeforeEach
  void setUp() {
    client = new SinpeExternalApiClient(jdbcTemplate);
    gateway =
        MockRestServiceServer.bindTo(
                (RestTemplate) ReflectionTestUtils.getField(client, "restTemplate"))
            .build();
    logger = (Logger) LoggerFactory.getLogger(SinpeExternalApiClient.class);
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
  void transferToPhone_whenDisabled_throwsBeforeSendingAnyRequest() {
    SinpeTransferRequest request =
        SinpeTransferRequest.builder()
            .destinationPhone(PII_PHONE)
            .amount(new BigDecimal("10.00"))
            .currencyCode("CRC")
            .build();

    assertDisabled(() -> client.transferToPhone(request));
  }

  @Test
  void createSubscription_whenDisabled_throwsBeforeSendingAnyRequest() {
    SinpeSubscriptionRequest request =
        SinpeSubscriptionRequest.builder().phoneNumber(PII_PHONE).build();

    assertDisabled(() -> client.createSubscription(request));
  }

  @Test
  void editSubscription_whenDisabled_throwsBeforeSendingAnyRequest() {
    SinpeSubscriptionEditRequest request =
        SinpeSubscriptionEditRequest.builder().phoneNumber(PII_PHONE).build();

    assertDisabled(() -> client.editSubscription(request));
  }

  @Test
  void deleteSubscription_whenDisabled_throwsBeforeSendingAnyRequest() {
    assertDisabled(() -> client.deleteSubscription(PII_PHONE));
  }

  @Test
  void transferToPhone_whenEnabled_stillCallsTheGateway() {
    givenServiceEnabled(true);
    gateway
        .expect(requestTo(GATEWAY_HOST + "/transfer/account-to-phone"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(withSuccess("{\"successful\":true}", MediaType.APPLICATION_JSON));
    SinpeTransferRequest request =
        SinpeTransferRequest.builder()
            .destinationPhone(PII_PHONE)
            .amount(new BigDecimal("10.00"))
            .currencyCode("CRC")
            .build();

    String response = client.transferToPhone(request);

    assertEquals("{\"successful\":true}", response);
    gateway.verify();
  }

  @Test
  void restTemplate_isConfiguredWithBoundedConnectAndReadTimeouts() {
    SinpeExternalApiClient freshClient = new SinpeExternalApiClient(jdbcTemplate);
    RestTemplate restTemplate =
        (RestTemplate) ReflectionTestUtils.getField(freshClient, "restTemplate");

    SimpleClientHttpRequestFactory factory =
        assertInstanceOf(SimpleClientHttpRequestFactory.class, restTemplate.getRequestFactory());
    assertEquals(
        (int) SinpeExternalApiClient.CONNECT_TIMEOUT.toMillis(),
        ReflectionTestUtils.getField(factory, "connectTimeout"));
    assertEquals(
        (int) SinpeExternalApiClient.READ_TIMEOUT.toMillis(),
        ReflectionTestUtils.getField(factory, "readTimeout"));
  }

  @Test
  void getPhoneInfo_whenEnabled_returnsGatewayResponse() {
    givenServiceEnabled(true);
    gateway
        .expect(requestTo(GATEWAY_HOST + "/phone/" + PII_PHONE))
        .andExpect(method(HttpMethod.GET))
        .andRespond(withSuccess("{\"holder\":\"Maria Perez\"}", MediaType.APPLICATION_JSON));

    String response = client.getPhoneInfo(PII_PHONE);

    assertEquals("{\"holder\":\"Maria Perez\"}", response);
    gateway.verify();
  }

  @Test
  void getPhoneInfo_whenDisabled_returnsNullWithoutCallingGateway() {
    givenServiceEnabled(false);

    String response = client.getPhoneInfo(PII_PHONE);

    assertNull(response);
    gateway.verify();
  }

  @Test
  void getPhoneInfo_whenGatewayTimesOut_omitsPhoneAndRawUrlFromLogsAndException() {
    givenServiceEnabled(true);
    gateway
        .expect(requestTo(GATEWAY_HOST + "/phone/" + PII_PHONE))
        .andExpect(method(HttpMethod.GET))
        .andRespond(
            request -> {
              throw new ResourceAccessException(
                  "I/O error on GET request for \""
                      + GATEWAY_HOST
                      + "/phone/"
                      + PII_PHONE
                      + "\": Read timed out",
                  new SocketTimeoutException("Read timed out"));
            });

    RuntimeException error =
        assertThrows(RuntimeException.class, () -> client.getPhoneInfo(PII_PHONE));

    assertNoPiiInExceptionAndLogs(error);
    assertTrue(error.getMessage().contains("gateway_read_timeout"));
    gateway.verify();
  }

  @Test
  void transferToPhone_whenReadTimesOut_throwsUncertainOutcomeException() {
    givenServiceEnabled(true);
    gateway
        .expect(requestTo(GATEWAY_HOST + "/transfer/account-to-phone"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(
            request -> {
              throw new ResourceAccessException(
                  "Read timed out for " + PII_PHONE + " " + PII_IBAN,
                  new SocketTimeoutException("Read timed out"));
            });

    SinpeGatewayUncertainOutcomeException error =
        assertThrows(
            SinpeGatewayUncertainOutcomeException.class,
            () ->
                client.transferToPhone(
                    SinpeTransferRequest.builder()
                        .destinationPhone(PII_PHONE)
                        .originIban(PII_IBAN)
                        .amount(BigDecimal.TEN)
                        .build()));

    assertEquals("transferToPhone", error.getOperation());
    assertEquals("gateway_read_timeout", error.getReason());
    assertNoPiiInExceptionAndLogs(error);
    gateway.verify();
  }

  @Test
  void transferToPhone_whenGatewayReturns504_throwsUncertainOutcomeException() {
    givenServiceEnabled(true);
    gateway
        .expect(requestTo(GATEWAY_HOST + "/transfer/account-to-phone"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(
            withStatus(HttpStatus.GATEWAY_TIMEOUT)
                .contentType(MediaType.APPLICATION_JSON)
                .body(sensitiveGatewayErrorBody()));

    SinpeGatewayUncertainOutcomeException error =
        assertThrows(
            SinpeGatewayUncertainOutcomeException.class,
            () ->
                client.transferToPhone(
                    SinpeTransferRequest.builder()
                        .destinationPhone(PII_PHONE)
                        .amount(BigDecimal.TEN)
                        .build()));

    assertEquals("gateway_server_error", error.getReason());
    assertEquals(504, error.getHttpStatus());
    assertNoPiiInExceptionAndLogs(error);
    gateway.verify();
  }

  @Test
  void transferToPhone_whenConnectTimesOut_throwsDefinitiveRejectedException() {
    givenServiceEnabled(true);
    gateway
        .expect(requestTo(GATEWAY_HOST + "/transfer/account-to-phone"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(
            request -> {
              throw new ResourceAccessException(
                  "Connect timed out", new SocketTimeoutException("Connect timed out"));
            });

    SinpeGatewayRejectedException error =
        assertThrows(
            SinpeGatewayRejectedException.class,
            () ->
                client.transferToPhone(
                    SinpeTransferRequest.builder()
                        .destinationPhone(PII_PHONE)
                        .amount(BigDecimal.TEN)
                        .build()));

    assertEquals("gateway_connect_timeout", error.getReason());
    assertNoPiiInExceptionAndLogs(error);
    gateway.verify();
  }

  @Test
  void allGatewayErrorCatchBlocks_neverLeakPiiIntoLogsOrThrownExceptions() {
    givenServiceEnabled(true);
    byte[] sensitiveBody = sensitiveGatewayErrorBody().getBytes(StandardCharsets.UTF_8);

    // 1. createSubscription 400
    gateway
        .expect(requestTo(GATEWAY_HOST + "/subscription"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(
            withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body(sensitiveBody));
    SinpeGatewayRejectedException createErr =
        assertThrows(
            SinpeGatewayRejectedException.class,
            () ->
                client.createSubscription(
                    SinpeSubscriptionRequest.builder()
                        .phoneNumber(PII_PHONE)
                        .customerName(PII_NAME)
                        .iban(PII_IBAN)
                        .build()));
    assertEquals(400, createErr.getHttpStatus());
    assertNoPiiInExceptionAndLogs(createErr);
    gateway.verify();
    gateway.reset();

    // 2. editSubscription 422
    gateway
        .expect(requestTo(GATEWAY_HOST + "/subscription/edit"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(
            withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
                .contentType(MediaType.APPLICATION_JSON)
                .body(sensitiveBody));
    SinpeGatewayRejectedException editErr =
        assertThrows(
            SinpeGatewayRejectedException.class,
            () ->
                client.editSubscription(
                    SinpeSubscriptionEditRequest.builder().phoneNumber(PII_PHONE).build()));
    assertEquals(422, editErr.getHttpStatus());
    assertNoPiiInExceptionAndLogs(editErr);
    gateway.verify();
    gateway.reset();

    // 3. deleteSubscription 404
    gateway
        .expect(requestTo(GATEWAY_HOST + "/subscription/" + PII_PHONE))
        .andExpect(method(HttpMethod.DELETE))
        .andRespond(
            withStatus(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_JSON)
                .body(sensitiveBody));
    SinpeGatewayRejectedException deleteErr =
        assertThrows(
            SinpeGatewayRejectedException.class, () -> client.deleteSubscription(PII_PHONE));
    assertEquals(404, deleteErr.getHttpStatus());
    assertNoPiiInExceptionAndLogs(deleteErr);
    gateway.verify();
    gateway.reset();

    // 4. transferToPhone 400
    gateway
        .expect(requestTo(GATEWAY_HOST + "/transfer/account-to-phone"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(
            withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body(sensitiveBody));
    SinpeGatewayRejectedException transferErr =
        assertThrows(
            SinpeGatewayRejectedException.class,
            () ->
                client.transferToPhone(
                    SinpeTransferRequest.builder()
                        .destinationPhone(PII_PHONE)
                        .amount(BigDecimal.TEN)
                        .build()));
    assertEquals(400, transferErr.getHttpStatus());
    assertNoPiiInExceptionAndLogs(transferErr);
    gateway.verify();
    gateway.reset();

    // 5. getPhoneInfo 404
    gateway
        .expect(requestTo(GATEWAY_HOST + "/phone/" + PII_PHONE))
        .andExpect(method(HttpMethod.GET))
        .andRespond(
            withStatus(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_JSON)
                .body(sensitiveBody));
    SinpeGatewayRejectedException phoneErr =
        assertThrows(SinpeGatewayRejectedException.class, () -> client.getPhoneInfo(PII_PHONE));
    assertEquals(404, phoneErr.getHttpStatus());
    assertNoPiiInExceptionAndLogs(phoneErr);
    gateway.verify();
    gateway.reset();

    // 6. getTransactionDetail 500
    gateway
        .expect(requestTo(GATEWAY_HOST + "/transfer/data/REF-123"))
        .andExpect(method(HttpMethod.GET))
        .andRespond(
            withStatus(HttpStatus.INTERNAL_SERVER_ERROR)
                .contentType(MediaType.APPLICATION_JSON)
                .body(sensitiveBody));
    RuntimeException detailErr =
        assertThrows(RuntimeException.class, () -> client.getTransactionDetail("REF-123"));
    assertNoPiiInExceptionAndLogs(detailErr);

    gateway.verify();
  }

  @Test
  void subscriptionOperations_whenReadTimesOut_throwUncertainOutcomeException() {
    givenServiceEnabled(true);
    gateway
        .expect(requestTo(GATEWAY_HOST + "/subscription"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(
            request -> {
              throw new ResourceAccessException(
                  "Read timed out", new SocketTimeoutException("Read timed out"));
            });
    assertThrows(
        SinpeGatewayUncertainOutcomeException.class,
        () ->
            client.createSubscription(
                SinpeSubscriptionRequest.builder().phoneNumber(PII_PHONE).build()));
    gateway.verify();
    gateway.reset();

    gateway
        .expect(requestTo(GATEWAY_HOST + "/subscription/edit"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(
            request -> {
              throw new ResourceAccessException(
                  "Read timed out", new SocketTimeoutException("Read timed out"));
            });
    assertThrows(
        SinpeGatewayUncertainOutcomeException.class,
        () ->
            client.editSubscription(
                SinpeSubscriptionEditRequest.builder().phoneNumber(PII_PHONE).build()));
    gateway.verify();
    gateway.reset();

    gateway
        .expect(requestTo(GATEWAY_HOST + "/subscription/" + PII_PHONE))
        .andExpect(method(HttpMethod.DELETE))
        .andRespond(
            request -> {
              throw new ResourceAccessException(
                  "Read timed out", new SocketTimeoutException("Read timed out"));
            });
    assertThrows(
        SinpeGatewayUncertainOutcomeException.class, () -> client.deleteSubscription(PII_PHONE));

    gateway.verify();
  }

  @Test
  void getTransactionDetail_onSuccess_doesNotLogSensitiveResponseBody() {
    givenServiceEnabled(true);
    gateway
        .expect(requestTo(GATEWAY_HOST + "/transfer/data/REF-999"))
        .andExpect(method(HttpMethod.GET))
        .andRespond(withSuccess(sensitiveGatewayErrorBody(), MediaType.APPLICATION_JSON));

    String body = client.getTransactionDetail("REF-999");

    assertTrue(body.contains(PII_NAME));
    assertNoPiiInLogs();
    gateway.verify();
  }

  private void assertNoPiiInExceptionAndLogs(Throwable error) {
    assertNull(error.getCause(), "propagated exception must not retain raw RestTemplate cause");
    String msg = error.getMessage();
    assertFalse(msg.contains(PII_NAME));
    assertFalse(msg.contains(PII_IBAN));
    assertFalse(msg.contains(PII_PHONE));
    assertFalse(msg.contains(PII_TOKEN));
    assertNoPiiInLogs();
  }

  private void assertNoPiiInLogs() {
    for (ILoggingEvent event : logAppender.list) {
      String formatted = event.getFormattedMessage();
      assertFalse(formatted.contains(PII_NAME), "PII name leaked in log: " + formatted);
      assertFalse(formatted.contains(PII_IBAN), "PII IBAN leaked in log: " + formatted);
      assertFalse(formatted.contains(PII_PHONE), "PII phone leaked in log: " + formatted);
      assertFalse(formatted.contains(PII_TOKEN), "PII token leaked in log: " + formatted);
      assertNull(event.getThrowableProxy(), "raw throwable proxy must not be logged");
    }
  }

  private static String sensitiveGatewayErrorBody() {
    return "{\"error\":\"Rejected for "
        + PII_NAME
        + " IBAN "
        + PII_IBAN
        + " phone "
        + PII_PHONE
        + " token "
        + PII_TOKEN
        + "\"}";
  }

  private void assertDisabled(Executable operation) {
    givenServiceEnabled(false);
    GeneralPlatformDomainRuleException error =
        assertThrows(GeneralPlatformDomainRuleException.class, operation);

    assertEquals("error.msg.sinpe.service.disabled", error.getGlobalisationMessageCode());
    assertEquals("SinpeService is disabled in configuration", error.getDefaultUserMessage());
    gateway.verify();
  }

  private void givenServiceEnabled(boolean enabled) {
    when(jdbcTemplate.queryForList(anyString(), eq(SERVICE_NAME)))
        .thenReturn(
            List.of(
                Map.of("name", "isEnabled", "value", Boolean.toString(enabled)),
                Map.of("name", "host", "value", GATEWAY_HOST)));
  }
}
