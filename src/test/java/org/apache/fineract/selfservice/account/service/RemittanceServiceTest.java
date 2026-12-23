/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TimeZone;
import org.apache.fineract.infrastructure.core.exception.GeneralPlatformDomainRuleException;
import org.apache.fineract.infrastructure.core.exception.InvalidJsonException;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.portfolio.client.exception.ClientNotFoundException;
import org.apache.fineract.selfservice.account.data.RemittanceConfirmRequest;
import org.apache.fineract.selfservice.account.data.RemittancePayoutRequest;
import org.apache.fineract.selfservice.account.data.RemittancePrepareRequest;
import org.apache.fineract.selfservice.account.data.RemittanceRecipientRequest;
import org.apache.fineract.selfservice.account.data.RemittanceResponse;
import org.apache.fineract.selfservice.account.domain.SelfServiceRemittance;
import org.apache.fineract.selfservice.account.domain.SelfServiceRemittanceRepository;
import org.apache.fineract.selfservice.security.exception.SelfServiceAccessDeniedException;
import org.apache.fineract.selfservice.security.guard.SelfServiceOwnershipGuard;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserClientMapping;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestTemplate;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RemittanceServiceTest {

  private static final Long OWN_CLIENT_ID = 7L;
  private static final String GATEWAY_HOST = "https://remittance.example.test";
  private static final String CONFIRM_PAYOUT_URL =
      GATEWAY_HOST + "/default/RIA/transactions/PIN1/payout-confirmation/" + OWN_CLIENT_ID;

  @Mock private RemittanceExternalService externalService;
  @Mock private SelfServiceRemittanceRepository remittanceRepository;
  @Mock private PlatformSelfServiceSecurityContext context;
  @Mock private SelfServiceOwnershipGuard ownershipGuard;
  @Mock private JdbcTemplate jdbcTemplate;

  @InjectMocks private RemittanceService remittanceService;

  @BeforeEach
  void setUp() {
    Client client = mock(Client.class);
    when(client.getId()).thenReturn(OWN_CLIENT_ID);
    AppSelfServiceUserClientMapping mapping = mock(AppSelfServiceUserClientMapping.class);
    when(mapping.getClient()).thenReturn(client);
    AppSelfServiceUser user = mock(AppSelfServiceUser.class);
    when(user.getAppUserClientMappings()).thenReturn(Set.of(mapping));
    when(context.authenticatedSelfServiceUser()).thenReturn(user);

    when(externalService.confirmPayout(anyString(), anyString(), anyString(), any()))
        .thenReturn("{}");
    when(remittanceRepository.findByPinAndVendor(anyString(), anyString()))
        .thenReturn(Optional.empty());
  }

  @Test
  void rejectPayout_sendsClientTimestampInUtc_whenServerIsNotOnUtc() {
    when(externalService.rejectPayout(anyString(), anyString(), any())).thenReturn("{}");
    TimeZone serverZone = TimeZone.getDefault();
    TimeZone.setDefault(TimeZone.getTimeZone("America/Costa_Rica"));
    Instant timestamp;
    try {
      remittanceService.rejectPayout("RIA", "PIN1", new RemittancePayoutRequest());

      ArgumentCaptor<Object> body = ArgumentCaptor.forClass(Object.class);
      verify(externalService).rejectPayout(eq("RIA"), eq("PIN1"), body.capture());
      // a value with no zone (server wall clock) can't be parsed as an Instant
      timestamp = Instant.parse((String) ((Map<?, ?>) body.getValue()).get("clientTimestampUtc"));
    } finally {
      TimeZone.setDefault(serverZone);
    }

    // Costa Rica is UTC-6, so the old wall-clock value was 6 hours off
    assertTrue(Duration.between(timestamp, Instant.now()).abs().toMinutes() < 1);
  }

  @Test
  void confirmPayout_withoutClientId_usesOwnClient() {
    RemittanceResponse response =
        remittanceService.confirmPayout("RIA", "PIN1", new RemittancePayoutRequest());

    assertEquals("PAID", response.getStatus());
    verify(externalService).confirmPayout(eq("RIA"), eq("PIN1"), eq("7"), any());
    verifyNoInteractions(ownershipGuard);
  }

  @ParameterizedTest
  @ValueSource(strings = {"find", "validateRecipient", "assign", "confirm", "unassign", "reject"})
  void payoutOperations_rejectDisabledGatewayBeforeHttpOrAudit(String operation) {
    RemittanceExternalService adapter = gatewayAdapter(false);
    MockRestServiceServer gateway = mockGateway(adapter);
    RemittanceService service = newService(adapter);
    RemittancePayoutRequest request = new RemittancePayoutRequest();

    GeneralPlatformDomainRuleException error =
        assertThrows(
            GeneralPlatformDomainRuleException.class,
            () -> {
              switch (operation) {
                case "find" -> service.findRemittance("RIA", "PIN1");
                case "validateRecipient" ->
                    service.validateRecipient("RIA", "PIN1", new RemittanceRecipientRequest());
                case "assign" -> service.assignPayout("RIA", "PIN1", request);
                case "confirm" -> service.confirmPayout("RIA", "PIN1", request);
                case "unassign" -> service.unassignPayout("RIA", "PIN1", request);
                case "reject" -> service.rejectPayout("RIA", "PIN1", request);
                default -> throw new IllegalArgumentException(operation);
              }
            });

    assertEquals("error.msg.remittance.service.disabled", error.getGlobalisationMessageCode());
    gateway.verify();
    verifyNoInteractions(remittanceRepository);
  }

  @ParameterizedTest
  @ValueSource(strings = {"prepare", "confirm", "assign", "confirmPayout", "reject"})
  void writeOperations_rejectAMissingBodyAsInvalidJson(String operation) {
    // the API resource passes null when the body is empty or the literal null
    assertThrows(
        InvalidJsonException.class,
        () -> {
          switch (operation) {
            case "prepare" -> remittanceService.prepareRemittance(null);
            case "confirm" -> remittanceService.confirmRemittance(null);
            case "assign" -> remittanceService.assignPayout("RIA", "PIN1", null);
            case "confirmPayout" -> remittanceService.confirmPayout("RIA", "PIN1", null);
            case "reject" -> remittanceService.rejectPayout("RIA", "PIN1", null);
            default -> throw new IllegalArgumentException(operation);
          }
        });

    verifyNoInteractions(externalService, remittanceRepository, ownershipGuard);
  }

  @Test
  void unassignPayout_withoutABody_usesTheDefaultReason() {
    // a DELETE is normally sent without a body, and the reason is optional
    RemittanceResponse response = remittanceService.unassignPayout("RIA", "PIN1", null);

    assertEquals("PENDING", response.getStatus());
    verify(externalService).unassignPayout("RIA", "PIN1", Map.of("reason", "UNASSIGNED_PAYOUT"));
  }

  @Test
  void confirmRemittance_rejectsDisabledGatewayBeforeHttpOrAudit() {
    RemittanceExternalService adapter = gatewayAdapter(false);
    MockRestServiceServer gateway = mockGateway(adapter);
    RemittanceService service = newService(adapter);
    when(remittanceRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

    GeneralPlatformDomainRuleException error =
        assertThrows(
            GeneralPlatformDomainRuleException.class,
            () -> service.confirmRemittance(new RemittanceConfirmRequest()));

    assertEquals("error.msg.remittance.service.disabled", error.getGlobalisationMessageCode());
    gateway.verify();
    verifyNoInteractions(remittanceRepository);
  }

  @Test
  void confirmPayout_updatesAuditWhenEnabledGatewaySucceeds() {
    RemittanceExternalService adapter = gatewayAdapter(true);
    MockRestServiceServer gateway = mockGateway(adapter);
    RemittanceService service = newService(adapter);
    String providerResponse = "{\"status\":\"PAID\"}";
    gateway
        .expect(requestTo(CONFIRM_PAYOUT_URL))
        .andExpect(method(HttpMethod.POST))
        .andRespond(withSuccess(providerResponse, MediaType.APPLICATION_JSON));

    SelfServiceRemittance row = new SelfServiceRemittance();
    row.setStatus("READY_FOR_PAYOUT");
    when(remittanceRepository.findByPinAndVendor("PIN1", "RIA")).thenReturn(Optional.of(row));

    RemittanceResponse response =
        service.confirmPayout("RIA", "PIN1", new RemittancePayoutRequest());

    assertEquals("PAID", response.getStatus());
    assertEquals("PAID", row.getStatus());
    assertEquals(providerResponse, row.getExternalResponse());
    verify(remittanceRepository).save(row);
    gateway.verify();
  }

  @Test
  void confirmPayout_skipsAuditWhenEnabledGatewayFails() {
    RemittanceExternalService adapter = gatewayAdapter(true);
    MockRestServiceServer gateway = mockGateway(adapter);
    RemittanceService service = newService(adapter);
    gateway
        .expect(requestTo(CONFIRM_PAYOUT_URL))
        .andExpect(method(HttpMethod.POST))
        .andRespond(withServerError());

    RuntimeException error =
        assertThrows(
            RuntimeException.class,
            () -> service.confirmPayout("RIA", "PIN1", new RemittancePayoutRequest()));

    assertInstanceOf(HttpServerErrorException.class, error.getCause());
    gateway.verify();
    verifyNoInteractions(remittanceRepository);
  }

  private RemittanceExternalService gatewayAdapter(boolean enabled) {
    when(jdbcTemplate.queryForList(anyString(), eq("RemittanceService")))
        .thenReturn(
            List.of(
                Map.of("name", "isEnabled", "value", Boolean.toString(enabled)),
                Map.of("name", "host", "value", GATEWAY_HOST)));
    return new RemittanceExternalService(jdbcTemplate);
  }

  private static MockRestServiceServer mockGateway(RemittanceExternalService adapter) {
    return MockRestServiceServer.bindTo(
            (RestTemplate) ReflectionTestUtils.getField(adapter, "restTemplate"))
        .build();
  }

  private RemittanceService newService(RemittanceExternalService gateway) {
    return new RemittanceService(gateway, remittanceRepository, context, ownershipGuard);
  }

  @Test
  void confirmPayout_withOwnClientId_isAccepted() {
    RemittancePayoutRequest request = new RemittancePayoutRequest();
    request.setClientIdMifos("7");

    remittanceService.confirmPayout("RIA", "PIN1", request);

    verify(ownershipGuard).validateClientOwnership(OWN_CLIENT_ID);
    verify(externalService).confirmPayout(eq("RIA"), eq("PIN1"), eq("7"), any());
  }

  @Test
  void confirmPayout_withAnotherClientsId_isRejected() {
    doThrow(new ClientNotFoundException(99L)).when(ownershipGuard).validateClientOwnership(99L);
    RemittancePayoutRequest request = new RemittancePayoutRequest();
    request.setClientIdMifos("99");

    assertThrows(
        ClientNotFoundException.class,
        () -> remittanceService.confirmPayout("RIA", "PIN1", request));

    verify(externalService, never()).confirmPayout(anyString(), anyString(), anyString(), any());
  }

  @Test
  void confirmPayout_withNonNumericClientId_isRejected() {
    doThrow(mock(SelfServiceAccessDeniedException.class))
        .when(ownershipGuard)
        .validateClientOwnership(isNull());
    RemittancePayoutRequest request = new RemittancePayoutRequest();
    request.setClientIdMifos("7/../../admin");

    assertThrows(
        SelfServiceAccessDeniedException.class,
        () -> remittanceService.confirmPayout("RIA", "PIN1", request));

    verify(externalService, never()).confirmPayout(anyString(), anyString(), anyString(), any());
  }

  @Test
  void confirmPayout_userWithoutLinkedClient_isRejected() {
    loginUserWithClientMappings(Set.of());

    GeneralPlatformDomainRuleException ex =
        assertThrows(
            GeneralPlatformDomainRuleException.class,
            () -> remittanceService.confirmPayout("RIA", "PIN1", new RemittancePayoutRequest()));

    assertEquals("error.msg.remittance.no.client.mapping", ex.getGlobalisationMessageCode());
    verify(externalService, never()).confirmPayout(anyString(), anyString(), anyString(), any());
  }

  @Test
  void findRemittance_userWithoutLinkedClient_isRejected() {
    loginUserWithClientMappings(Set.of());
    when(externalService.findTransaction("RIA", "PIN1")).thenReturn("{\"status\":\"AVAILABLE\"}");

    assertThrows(
        GeneralPlatformDomainRuleException.class,
        () -> remittanceService.findRemittance("RIA", "PIN1"));

    verify(remittanceRepository, never()).saveAndFlush(any());
  }

  @Test
  void findRemittance_samePinFromAnotherVendor_stillSavesRowForThisVendor() {
    // another vendor already has a row for this PIN; PINs are only unique per vendor
    when(remittanceRepository.findByPinAndVendor("PIN1", "OTHER"))
        .thenReturn(Optional.of(new SelfServiceRemittance()));
    when(externalService.findTransaction("RIA", "PIN1")).thenReturn("{\"status\":\"AVAILABLE\"}");
    remittanceService.findRemittance("RIA", "PIN1");

    verify(remittanceRepository).findByPinAndVendor("PIN1", "RIA");
    ArgumentCaptor<SelfServiceRemittance> saved =
        ArgumentCaptor.forClass(SelfServiceRemittance.class);
    verify(remittanceRepository).saveAndFlush(saved.capture());
    assertEquals("RIA", saved.getValue().getVendor());
    assertEquals("PIN1", saved.getValue().getPin());
    assertEquals(OWN_CLIENT_ID, saved.getValue().getClientId());
  }

  @Test
  void findRemittance_existingRowForThisVendor_isNotSavedAgain() {
    when(remittanceRepository.findByPinAndVendor("PIN1", "RIA"))
        .thenReturn(Optional.of(new SelfServiceRemittance()));
    when(externalService.findTransaction("RIA", "PIN1")).thenReturn("{\"status\":\"AVAILABLE\"}");

    remittanceService.findRemittance("RIA", "PIN1");

    verify(remittanceRepository, never()).saveAndFlush(any());
  }

  @Test
  void prepareRemittance_userWithoutLinkedClient_isRejected() {
    loginUserWithClientMappings(Set.of());

    assertThrows(
        GeneralPlatformDomainRuleException.class,
        () -> remittanceService.prepareRemittance(new RemittancePrepareRequest()));

    verify(remittanceRepository, never()).save(any());
  }

  @Test
  void confirmRemittance_userWithoutLinkedClient_isRejected() {
    loginUserWithClientMappings(null);

    assertThrows(
        GeneralPlatformDomainRuleException.class,
        () -> remittanceService.confirmRemittance(new RemittanceConfirmRequest()));

    verify(externalService, never()).createRemittance(any(), any());
    verify(remittanceRepository, never()).save(any());
  }

  @Test
  void confirmRemittance_vendorSendsNullFields_stillSavesAuditRow() {
    SelfServiceRemittance saved =
        confirmWithVendorResponse(
            "{\"pin\":null,\"referenceNumber\":null,\"OrderNo\":null,\"status\":null}");

    assertNull(saved.getPin());
    assertNull(saved.getReferenceNumber());
    assertEquals("POSTED", saved.getStatus());
  }

  @Test
  void confirmRemittance_nullReferenceNumber_fallsBackToOrderNo() {
    SelfServiceRemittance saved =
        confirmWithVendorResponse(
            "{\"pin\":\"PIN1\",\"referenceNumber\":null,\"OrderNo\":\"ORD1\","
                + "\"status\":null,\"OrderStatus\":\"PAID\"}");

    assertEquals("PIN1", saved.getPin());
    assertEquals("ORD1", saved.getReferenceNumber());
    assertEquals("PAID", saved.getStatus());
  }

  @Test
  void confirmRemittance_objectInsteadOfText_isIgnored() {
    SelfServiceRemittance saved =
        confirmWithVendorResponse("{\"pin\":{\"value\":\"PIN1\"},\"status\":[\"SENT\"]}");

    assertNull(saved.getPin());
    assertEquals("POSTED", saved.getStatus());
  }

  @Test
  void confirmRemittance_plainValues_areStillRead() {
    SelfServiceRemittance saved =
        confirmWithVendorResponse(
            "{\"pin\":\"PIN1\",\"referenceNumber\":\"REF1\",\"status\":\"SENT\"}");

    assertEquals("PIN1", saved.getPin());
    assertEquals("REF1", saved.getReferenceNumber());
    assertEquals("SENT", saved.getStatus());
  }

  /** Confirms a remittance with the given vendor response and returns the saved audit row. */
  private SelfServiceRemittance confirmWithVendorResponse(String vendorResponse) {
    when(externalService.createRemittance(any(), any())).thenReturn(vendorResponse);
    when(remittanceRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

    RemittanceResponse response =
        remittanceService.confirmRemittance(new RemittanceConfirmRequest());

    assertEquals("Remittance created successfully", response.getMessage());
    ArgumentCaptor<SelfServiceRemittance> saved =
        ArgumentCaptor.forClass(SelfServiceRemittance.class);
    if (response.getPin() == null) {
      verify(remittanceRepository).save(saved.capture());
    } else {
      verify(remittanceRepository).saveAndFlush(saved.capture());
    }
    return saved.getValue();
  }

  private void loginUserWithClientMappings(Set<AppSelfServiceUserClientMapping> mappings) {
    AppSelfServiceUser user = mock(AppSelfServiceUser.class);
    when(user.getAppUserClientMappings()).thenReturn(mappings);
    when(context.authenticatedSelfServiceUser()).thenReturn(user);
  }
}
