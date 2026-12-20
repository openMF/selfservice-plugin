/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this work, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.apache.fineract.infrastructure.configuration.data.ExternalServiceConfigurationData;
import org.apache.fineract.infrastructure.configuration.service.ExternalServiceConfigurationService;
import org.apache.fineract.infrastructure.core.domain.ExternalId;
import org.apache.fineract.infrastructure.core.exception.GeneralPlatformDomainRuleException;
import org.apache.fineract.infrastructure.core.service.ExternalIdFactory;
import org.apache.fineract.organisation.monetary.domain.MonetaryCurrency;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.portfolio.savings.domain.SavingsAccount;
import org.apache.fineract.portfolio.savings.domain.SavingsAccountRepositoryWrapper;
import org.apache.fineract.portfolio.savings.exception.SavingsAccountNotFoundException;
import org.apache.fineract.selfservice.account.data.PaymentLinkRequest;
import org.apache.fineract.selfservice.account.domain.SelfServicePaymentLink;
import org.apache.fineract.selfservice.account.domain.SelfServicePaymentLinkRepository;
import org.apache.fineract.selfservice.savings.service.AppuserSavingsMapperReadService;
import org.apache.fineract.selfservice.security.domain.SelfServiceAccessAuditService;
import org.apache.fineract.selfservice.security.guard.SelfServiceOwnershipGuardImpl;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserClientMapping;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

@ExtendWith(MockitoExtension.class)
class PaymentLinkExternalServiceTest {

  private static final String GATEWAY = "https://checkout.example.test/paymentlinks";
  private static final Long SAVINGS_ID = 20L;
  private static final Long USER_ID = 50L;

  @Mock private SelfServicePaymentLinkRepository paymentLinkRepository;
  @Mock private PlatformSelfServiceSecurityContext securityContext;
  @Mock private ExternalServiceConfigurationService configurationService;
  @Mock private SavingsAccountRepositoryWrapper savingsRepository;
  @Mock private ExternalIdFactory externalIdFactory;
  @Mock private AppuserSavingsMapperReadService savingsMapper;
  @Mock private SelfServiceAccessAuditService accessAuditService;
  @Mock private AppSelfServiceUser user;
  @Mock private SavingsAccount savingsAccount;

  private PaymentLinkExternalService service;
  private MockRestServiceServer gateway;

  @BeforeEach
  void setUp() {
    var ownershipGuard =
        new SelfServiceOwnershipGuardImpl(
            securityContext, null, savingsMapper, null, null, accessAuditService, null);
    service =
        new PaymentLinkExternalService(
            paymentLinkRepository,
            securityContext,
            configurationService,
            savingsRepository,
            externalIdFactory,
            ownershipGuard);
    gateway =
        MockRestServiceServer.bindTo(
                (RestTemplate) ReflectionTestUtils.getField(service, "restTemplate"))
            .build();
    when(securityContext.authenticatedSelfServiceUser()).thenReturn(user);
    when(user.getId()).thenReturn(USER_ID);
    lenient()
        .when(savingsRepository.findOneWithNotFoundDetection(SAVINGS_ID))
        .thenReturn(savingsAccount);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void createsPaymentLinkRegardlessOfClientMappingOrder(boolean ownerFirst) {
    Client owner = client(2L);
    Client other = client(1L);
    if (ownerFirst) {
      linkClients(owner, other);
    } else {
      linkClients(other, owner);
    }

    assertCreatesLinkFor(owner, request());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void createsPaymentLinkForTheOnlyLinkedClient(boolean useExternalId) {
    Client owner = client(2L);
    linkClients(owner);
    PaymentLinkRequest request = request();
    if (useExternalId) {
      var externalId = new ExternalId("savings-20");
      request.setClientAccount(externalId.getValue());
      when(externalIdFactory.create(externalId.getValue())).thenReturn(externalId);
      when(savingsRepository.findIdByExternalId(externalId)).thenReturn(SAVINGS_ID);
    }

    assertCreatesLinkFor(owner, request);
  }

  @Test
  void rejectsAnUnknownSavingsExternalIdAsNotFound() {
    linkClients(client(2L));
    PaymentLinkRequest request = request();
    var externalId = new ExternalId("NO-SUCH-ACCT");
    request.setClientAccount(externalId.getValue());
    when(externalIdFactory.create(externalId.getValue())).thenReturn(externalId);
    when(savingsRepository.findIdByExternalId(externalId)).thenReturn(null);

    assertThrows(SavingsAccountNotFoundException.class, () -> service.createPaymentLink(request));

    verifyNoInteractions(configurationService, paymentLinkRepository);
    gateway.verify();
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "   "})
  void rejectsABlankClientAccountAsAnInvalidRequest(String clientAccount) {
    linkClients(client(2L));
    PaymentLinkRequest request = request();
    request.setClientAccount(clientAccount);

    var exception =
        assertThrows(
            GeneralPlatformDomainRuleException.class, () -> service.createPaymentLink(request));

    assertEquals("error.msg.payment.link.invalid.request", exception.getGlobalisationMessageCode());
    verifyNoInteractions(savingsRepository, configurationService, paymentLinkRepository);
    gateway.verify();
  }

  @Test
  void createPaymentLink_doesNotLogThePayerData() {
    Logger logger = (Logger) LoggerFactory.getLogger(PaymentLinkExternalService.class);
    ListAppender<ILoggingEvent> logAppender = new ListAppender<>();
    logAppender.start();
    logger.addAppender(logAppender);
    try {
      Client owner = client(2L);
      linkClients(owner);
      PaymentLinkRequest request = request();
      request.setPayerName("Ana Silva");
      request.setPayerEmail("ana@example.com");
      request.setPayerPhone("88887777");

      assertCreatesLinkFor(owner, request);

      List<String> messages =
          logAppender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
      assertTrue(messages.stream().anyMatch(message -> message.contains(GATEWAY)));
      assertFalse(messages.stream().anyMatch(message -> message.contains("ana@example.com")));
      assertFalse(messages.stream().anyMatch(message -> message.contains("88887777")));
      assertFalse(messages.stream().anyMatch(message -> message.contains("Ana Silva")));
    } finally {
      logger.detachAppender(logAppender);
    }
  }

  @Test
  void rejectsAnUnlinkedAccountBeforeCallingTheGateway() {
    linkClients(client(1L), client(2L));
    when(savingsAccount.getId()).thenReturn(SAVINGS_ID);
    when(savingsMapper.isSavingsMappedToUser(SAVINGS_ID, USER_ID)).thenReturn(false);

    var exception =
        assertThrows(
            GeneralPlatformDomainRuleException.class, () -> service.createPaymentLink(request()));

    assertEquals(
        "error.msg.payment.client.notlinked.to.account", exception.getGlobalisationMessageCode());
    verifyNoInteractions(configurationService, paymentLinkRepository);
    gateway.verify();
  }

  @Test
  void rejectsAnAccountThatIsNotActiveBeforeCallingTheGateway() {
    linkClients(client(2L));
    when(savingsAccount.getId()).thenReturn(SAVINGS_ID);
    when(savingsMapper.isSavingsMappedToUser(SAVINGS_ID, USER_ID)).thenReturn(true);
    when(savingsAccount.isActive()).thenReturn(false);

    var exception =
        assertThrows(
            GeneralPlatformDomainRuleException.class, () -> service.createPaymentLink(request()));

    assertEquals(
        "error.msg.payment.link.account.not.active", exception.getGlobalisationMessageCode());
    verifyNoInteractions(configurationService, paymentLinkRepository);
    gateway.verify();
  }

  private void assertCreatesLinkFor(Client owner, PaymentLinkRequest request) {
    when(savingsAccount.getClient()).thenReturn(owner);
    when(savingsAccount.getId()).thenReturn(SAVINGS_ID);
    when(savingsMapper.isSavingsMappedToUser(SAVINGS_ID, USER_ID)).thenReturn(true);
    when(savingsAccount.isActive()).thenReturn(true);
    when(savingsAccount.getCurrency()).thenReturn(new MonetaryCurrency("USD", 2, null));

    when(configurationService.getConfiguration("PaymentLinkService"))
        .thenReturn(
            ExternalServiceConfigurationData.builder()
                .serviceName("PaymentLinkService")
                .properties(Map.of("isEnabled", "true", "host", GATEWAY))
                .build());
    gateway
        .expect(requestTo(GATEWAY))
        .andExpect(method(HttpMethod.POST))
        .andExpect(jsonPath("$.customerId").value(owner.getId().toString()))
        .andExpect(jsonPath("$.customerAccount").value(SAVINGS_ID.intValue()))
        .andRespond(
            withSuccess(
                """
                {"checkoutId":"checkout-1","paymentUrl":"https://checkout.example.test/1","paymentStatus":"PENDING"}
                """,
                MediaType.APPLICATION_JSON));

    var response = service.createPaymentLink(request);

    assertTrue(response.isSuccess());
    assertEquals("checkout-1", response.getCheckoutId());
    gateway.verify();
    ArgumentCaptor<SelfServicePaymentLink> audit =
        ArgumentCaptor.forClass(SelfServicePaymentLink.class);
    verify(paymentLinkRepository).save(audit.capture());
    assertEquals(owner.getId(), audit.getValue().getClientId());
    assertEquals(SAVINGS_ID, audit.getValue().getSavingsAccountId());
    assertEquals(USER_ID, audit.getValue().getAppSelfServiceUserId());
  }

  private Client client(Long id) {
    Client client = mock(Client.class);
    when(client.getId()).thenReturn(id);
    return client;
  }

  private void linkClients(Client... clients) {
    var mappings = new LinkedHashSet<AppSelfServiceUserClientMapping>();
    for (Client client : List.of(clients)) {
      mappings.add(new AppSelfServiceUserClientMapping(user, client));
    }
    when(user.getAppUserClientMappings()).thenReturn(mappings);
  }

  private PaymentLinkRequest request() {
    var request = new PaymentLinkRequest();
    request.setClientAccount(SAVINGS_ID.toString());
    request.setAmount(new BigDecimal("100"));
    request.setCurrency("USD");
    return request;
  }
}
