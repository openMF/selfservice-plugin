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
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Map;
import org.apache.fineract.infrastructure.core.exception.GeneralPlatformDomainRuleException;
import org.apache.fineract.selfservice.account.data.SinpeSubscriptionEditRequest;
import org.apache.fineract.selfservice.account.data.SinpeSubscriptionRequest;
import org.apache.fineract.selfservice.account.data.SinpeTransferRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpMethod;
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

  @Mock private JdbcTemplate jdbcTemplate;

  private SinpeExternalApiClient client;
  private MockRestServiceServer gateway;

  @BeforeEach
  void setUp() {
    client = new SinpeExternalApiClient(jdbcTemplate);
    gateway =
        MockRestServiceServer.bindTo(
                (RestTemplate) ReflectionTestUtils.getField(client, "restTemplate"))
            .build();
  }

  @Test
  void transferToPhone_whenDisabled_throwsBeforeSendingAnyRequest() {
    SinpeTransferRequest request =
        SinpeTransferRequest.builder()
            .destinationPhone("88887777")
            .amount(new BigDecimal("10.00"))
            .currencyCode("CRC")
            .build();

    assertDisabled(() -> client.transferToPhone(request));
  }

  @Test
  void createSubscription_whenDisabled_throwsBeforeSendingAnyRequest() {
    SinpeSubscriptionRequest request =
        SinpeSubscriptionRequest.builder().phoneNumber("88887777").build();

    assertDisabled(() -> client.createSubscription(request));
  }

  @Test
  void editSubscription_whenDisabled_throwsBeforeSendingAnyRequest() {
    SinpeSubscriptionEditRequest request =
        SinpeSubscriptionEditRequest.builder().phoneNumber("88887777").build();

    assertDisabled(() -> client.editSubscription(request));
  }

  @Test
  void deleteSubscription_whenDisabled_throwsBeforeSendingAnyRequest() {
    assertDisabled(() -> client.deleteSubscription("88887777"));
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
            .destinationPhone("88887777")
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
        .expect(requestTo(GATEWAY_HOST + "/phone/88887777"))
        .andExpect(method(HttpMethod.GET))
        .andRespond(withSuccess("{\"holder\":\"Maria Perez\"}", MediaType.APPLICATION_JSON));

    String response = client.getPhoneInfo("88887777");

    assertEquals("{\"holder\":\"Maria Perez\"}", response);
    gateway.verify();
  }

  @Test
  void getPhoneInfo_whenDisabled_returnsNullWithoutCallingGateway() {
    givenServiceEnabled(false);

    String response = client.getPhoneInfo("88887777");

    assertNull(response);
    gateway.verify();
  }

  @Test
  void getPhoneInfo_whenGatewayTimesOut_redactsPhoneFromThrownExceptionMessage() {
    givenServiceEnabled(true);
    gateway
        .expect(requestTo(GATEWAY_HOST + "/phone/88887777"))
        .andExpect(method(HttpMethod.GET))
        .andRespond(
            request -> {
              throw new ResourceAccessException(
                  "I/O error on GET request for \""
                      + GATEWAY_HOST
                      + "/phone/88887777\": Read timed out",
                  new SocketTimeoutException("Read timed out"));
            });

    RuntimeException error =
        assertThrows(RuntimeException.class, () -> client.getPhoneInfo("88887777"));

    assertFalse(error.getMessage().contains("88887777"));
    assertTrue(error.getMessage().contains("[REDACTED]"));
    gateway.verify();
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
