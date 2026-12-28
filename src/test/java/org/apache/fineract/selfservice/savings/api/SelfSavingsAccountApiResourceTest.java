/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.savings.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.core.UriInfo;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.exception.UnrecognizedQueryParamException;
import org.apache.fineract.portfolio.client.exception.ClientNotFoundException;
import org.apache.fineract.portfolio.savings.api.SavingsAccountChargesApiResource;
import org.apache.fineract.portfolio.savings.api.SavingsAccountTransactionsApiResource;
import org.apache.fineract.portfolio.savings.api.SavingsAccountsApiResource;
import org.apache.fineract.portfolio.savings.data.SavingsAccountData;
import org.apache.fineract.portfolio.savings.data.SavingsAccountTransactionData;
import org.apache.fineract.portfolio.savings.data.SavingsAccountTransactionEnumData;
import org.apache.fineract.portfolio.savings.exception.SavingsAccountNotFoundException;
import org.apache.fineract.selfservice.notification.SelfServiceNotificationEvent;
import org.apache.fineract.selfservice.notification.util.NotificationDeliveryModeUtil;
import org.apache.fineract.selfservice.savings.data.SelfSavingsAccountConstants;
import org.apache.fineract.selfservice.savings.data.SelfSavingsDataValidator;
import org.apache.fineract.selfservice.security.guard.SelfServiceOwnershipGuard;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.env.Environment;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unchecked")
class SelfSavingsAccountApiResourceTest {

  @Mock private PlatformSelfServiceSecurityContext context;
  @Mock private SavingsAccountsApiResource savingsAccountsApiResource;
  @Mock private SavingsAccountChargesApiResource savingsAccountChargesApiResource;
  @Mock private SavingsAccountTransactionsApiResource savingsAccountTransactionsApiResource;
  @Mock private SelfServiceOwnershipGuard selfServiceOwnershipGuard;
  @Mock private SelfSavingsDataValidator dataValidator;
  @Mock private UriInfo uriInfo;

  // NEW MOCKS for notification dependencies
  @Mock private ApplicationEventPublisher applicationEventPublisher;
  @Mock private Environment env;
  @Mock private HttpServletRequest httpRequest;
  @Mock private NotificationDeliveryModeUtil notificationDeliveryModeUtil;

  private SelfSavingsAccountApiResource resource;

  private static final Long USER_ID = 10L;
  private static final Long ACCOUNT_ID = 5L;
  private static final Long CLIENT_ID = 7L;

  private static SavingsAccountData createDefaultSavingsAccountData() {
    return SavingsAccountData.importInstanceIndividual(
        CLIENT_ID,
        ACCOUNT_ID,
        null,
        LocalDate.of(2026, 1, 1),
        BigDecimal.ONE,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        false,
        null,
        null,
        java.util.List.<org.apache.fineract.portfolio.savings.data.SavingsAccountChargeData>of(),
        false,
        null,
        null,
        null);
  }

  @BeforeEach
  void setUp() {
    resource =
        new SelfSavingsAccountApiResource(
            context,
            savingsAccountsApiResource,
            savingsAccountChargesApiResource,
            savingsAccountTransactionsApiResource,
            dataValidator,
            selfServiceOwnershipGuard,
            applicationEventPublisher,
            env,
            notificationDeliveryModeUtil);
  }

  private void mockAuthenticatedUser() {
    AppSelfServiceUser user = mock(AppSelfServiceUser.class);
    when(user.getId()).thenReturn(USER_ID);
    when(context.authenticatedSelfServiceUser()).thenReturn(user);
  }

  private void mockSavingsMapped() {
    // do nothing, void method mock
  }

  private void mockSavingsNotMapped() {
    org.mockito.Mockito.doThrow(new SavingsAccountNotFoundException(ACCOUNT_ID))
        .when(selfServiceOwnershipGuard)
        .validateSavingsOwnership(ACCOUNT_ID);
  }

  private void mockClientMapped() {
    // do nothing, void method mock
  }

  private void mockClientNotMapped() {
    org.mockito.Mockito.doThrow(new ClientNotFoundException(CLIENT_ID))
        .when(selfServiceOwnershipGuard)
        .validateClientOwnership(CLIENT_ID);
  }

  // --- retrieveSavings ---

  @Test
  void retrieveSavings_mappedAccount_returnsData() {
    mockSavingsMapped();
    SavingsAccountData data = createDefaultSavingsAccountData();
    when(savingsAccountsApiResource.retrieveOne(
            eq(ACCOUNT_ID), eq(false), eq("all"), isNull(), eq(uriInfo)))
        .thenReturn(data);

    SavingsAccountData result =
        resource.retrieveSavings(ACCOUNT_ID, "all", null, null, null, false, uriInfo);

    assertNotNull(result);
    verify(dataValidator).validateRetrieveSavings(uriInfo);
  }

  @Test
  void retrieveSavings_unmappedAccount_throws() {
    mockSavingsNotMapped();

    assertThrows(
        SavingsAccountNotFoundException.class,
        () -> resource.retrieveSavings(ACCOUNT_ID, "all", null, null, null, false, uriInfo));
  }

  @Test
  void retrieveSavings_includesDividendAndOverdraftInterestWithoutPaymentDetails()
      throws ReflectiveOperationException {
    mockSavingsMapped();
    SavingsAccountData data = createDefaultSavingsAccountData();
    SavingsAccountTransactionData dividend = mock(SavingsAccountTransactionData.class);
    SavingsAccountTransactionData overdraft = mock(SavingsAccountTransactionData.class);
    SavingsAccountTransactionData deposit = mock(SavingsAccountTransactionData.class);
    when(dividend.getTransactionType())
        .thenReturn(new SavingsAccountTransactionEnumData(8L, "dividendPayout", "Dividend payout"));
    when(overdraft.getTransactionType())
        .thenReturn(
            new SavingsAccountTransactionEnumData(17L, "overdraftInterest", "Overdraft interest"));
    when(deposit.getTransactionType())
        .thenReturn(new SavingsAccountTransactionEnumData(1L, "deposit", "Deposit"));
    var transactions = SavingsAccountData.class.getDeclaredField("transactions");
    transactions.setAccessible(true);
    transactions.set(data, List.of(dividend, overdraft, deposit));
    when(savingsAccountsApiResource.retrieveOne(
            eq(ACCOUNT_ID), eq(false), eq("all"), isNull(), eq(uriInfo)))
        .thenReturn(data);

    SavingsAccountData result =
        resource.retrieveSavings(ACCOUNT_ID, "all", null, null, null, false, uriInfo);

    assertEquals(List.of(dividend, overdraft), new ArrayList<>(result.getTransactions()));
  }

  @Test
  @ResourceLock(Resources.LOCALE)
  void retrieveSavings_usesIsoDatesForNonLatinFormatLocale() {
    Locale original = Locale.getDefault(Locale.Category.FORMAT);
    try {
      Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag("ar-EG"));
      mockSavingsMapped();
      when(savingsAccountsApiResource.retrieveOne(
              eq(ACCOUNT_ID), eq(false), eq("all"), eq("2026-02-01,2026-02-28"), eq(uriInfo)))
          .thenReturn(createDefaultSavingsAccountData());

      resource.retrieveSavings(ACCOUNT_ID, "all", 2, 2026, null, false, uriInfo);

      verify(savingsAccountsApiResource)
          .retrieveOne(ACCOUNT_ID, false, "all", "2026-02-01,2026-02-28", uriInfo);
    } finally {
      Locale.setDefault(Locale.Category.FORMAT, original);
    }
  }

  @ParameterizedTest
  @CsvSource({"13, 2026", "0, 2026", "6, 1000000000"})
  void retrieveSavings_monthOrYearOutOfRange_isAValidationError(int month, int year) {
    mockSavingsMapped();

    assertThrows(
        PlatformApiDataValidationException.class,
        () -> resource.retrieveSavings(ACCOUNT_ID, "all", month, year, null, false, uriInfo));
    verifyNoInteractions(savingsAccountsApiResource);
  }

  @Test
  void retrieveSavings_nullTransactionTypeIdWithFeeCode_isKept() throws Exception {
    SavingsAccountTransactionData tx =
        transactionWithType(null, "savingsAccountTransactionType.fee");
    SavingsAccountData data = savingsAccountDataWithTransactions(List.of(tx));
    when(savingsAccountsApiResource.retrieveOne(
            eq(ACCOUNT_ID), eq(false), eq("all"), isNull(), eq(uriInfo)))
        .thenReturn(data);

    SavingsAccountData result =
        resource.retrieveSavings(ACCOUNT_ID, "all", null, null, null, false, uriInfo);

    assertEquals(List.of(tx), result.getTransactions());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "savingsAccountTransactionType.amountHold",
        "savingsAccountTransactionType.amountRelease"
      })
  void retrieveSavings_nullTransactionTypeIdWithHoldOrReleaseCode_isKept(String code)
      throws Exception {
    SavingsAccountTransactionData tx = transactionWithType(null, code);
    SavingsAccountData data = savingsAccountDataWithTransactions(List.of(tx));
    when(savingsAccountsApiResource.retrieveOne(
            eq(ACCOUNT_ID), eq(false), eq("all"), isNull(), eq(uriInfo)))
        .thenReturn(data);

    SavingsAccountData result =
        resource.retrieveSavings(ACCOUNT_ID, "all", null, null, null, false, uriInfo);

    assertEquals(List.of(tx), result.getTransactions());
  }

  @Test
  void retrieveSavings_nullTransactionTypeIdWithNullCode_isFilteredOut() throws Exception {
    SavingsAccountTransactionData tx = transactionWithType(null, null);
    SavingsAccountData data = savingsAccountDataWithTransactions(List.of(tx));
    when(savingsAccountsApiResource.retrieveOne(
            eq(ACCOUNT_ID), eq(false), eq("all"), isNull(), eq(uriInfo)))
        .thenReturn(data);

    SavingsAccountData result =
        resource.retrieveSavings(ACCOUNT_ID, "all", null, null, null, false, uriInfo);

    assertEquals(List.of(), result.getTransactions());
  }

  @ParameterizedTest
  @ValueSource(longs = {16L, 20L, 21L})
  void retrieveSavings_nonNullFeeOrHoldTransactionTypeId_isKept(long typeId) throws Exception {
    SavingsAccountTransactionData tx = transactionWithType(typeId, "other");
    SavingsAccountData data = savingsAccountDataWithTransactions(List.of(tx));
    when(savingsAccountsApiResource.retrieveOne(
            eq(ACCOUNT_ID), eq(false), eq("all"), isNull(), eq(uriInfo)))
        .thenReturn(data);

    SavingsAccountData result =
        resource.retrieveSavings(ACCOUNT_ID, "all", null, null, null, false, uriInfo);

    assertEquals(List.of(tx), result.getTransactions());
  }

  private static SavingsAccountTransactionData transactionWithType(Long id, String code) {
    SavingsAccountTransactionData tx = mock(SavingsAccountTransactionData.class);
    when(tx.getTransactionType()).thenReturn(new SavingsAccountTransactionEnumData(id, code, null));
    return tx;
  }

  private static SavingsAccountData savingsAccountDataWithTransactions(
      List<SavingsAccountTransactionData> transactions) throws Exception {
    SavingsAccountData data = createDefaultSavingsAccountData();
    Field transactionsField = SavingsAccountData.class.getDeclaredField("transactions");
    transactionsField.setAccessible(true);
    transactionsField.set(data, transactions);
    return data;
  }

  // --- retrieveSavingsTransaction ---

  @Test
  void retrieveSavingsTransaction_mappedAccount_returnsData() {
    mockSavingsMapped();
    when(savingsAccountTransactionsApiResource.retrieveOne(ACCOUNT_ID, 99L, uriInfo))
        .thenReturn("{}");

    String result = resource.retrieveSavingsTransaction(ACCOUNT_ID, 99L, uriInfo);

    assertNotNull(result);
    verify(dataValidator).validateRetrieveSavingsTransaction(uriInfo);
    verify(savingsAccountTransactionsApiResource).retrieveOne(ACCOUNT_ID, 99L, uriInfo);
  }

  @Test
  void retrieveSavingsTransaction_unmappedAccount_throws() {
    mockSavingsNotMapped();

    assertThrows(
        SavingsAccountNotFoundException.class,
        () -> resource.retrieveSavingsTransaction(ACCOUNT_ID, 99L, uriInfo));
  }

  // --- retrieveAllSavingsAccountCharges ---

  @Test
  void retrieveAllSavingsAccountCharges_mappedAccount_returnsData() {
    mockSavingsMapped();
    when(savingsAccountChargesApiResource.retrieveAllSavingsAccountCharges(
            ACCOUNT_ID, "all", uriInfo))
        .thenReturn("[]");

    String result = resource.retrieveAllSavingsAccountCharges(ACCOUNT_ID, "all", uriInfo);

    assertNotNull(result);
    verify(savingsAccountChargesApiResource)
        .retrieveAllSavingsAccountCharges(ACCOUNT_ID, "all", uriInfo);
  }

  @Test
  void retrieveAllSavingsAccountCharges_unmappedAccount_throws() {
    mockSavingsNotMapped();

    assertThrows(
        SavingsAccountNotFoundException.class,
        () -> resource.retrieveAllSavingsAccountCharges(ACCOUNT_ID, "all", uriInfo));
  }

  // --- retrieveSavingsAccountCharge ---

  @Test
  void retrieveSavingsAccountCharge_mappedAccount_returnsData() {
    mockSavingsMapped();
    when(savingsAccountChargesApiResource.retrieveSavingsAccountCharge(ACCOUNT_ID, 50L, uriInfo))
        .thenReturn("{}");

    String result = resource.retrieveSavingsAccountCharge(ACCOUNT_ID, 50L, uriInfo);

    assertNotNull(result);
    verify(savingsAccountChargesApiResource).retrieveSavingsAccountCharge(ACCOUNT_ID, 50L, uriInfo);
  }

  @Test
  void retrieveSavingsAccountCharge_unmappedAccount_throws() {
    mockSavingsNotMapped();

    assertThrows(
        SavingsAccountNotFoundException.class,
        () -> resource.retrieveSavingsAccountCharge(ACCOUNT_ID, 50L, uriInfo));
  }

  // --- template ---

  @Test
  void template_mappedClient_returnsData() {
    mockClientMapped();
    when(savingsAccountsApiResource.template(CLIENT_ID, null, 15L, false, uriInfo))
        .thenReturn("{}");

    String result = resource.template(CLIENT_ID, 15L, uriInfo);

    assertNotNull(result);
    verify(savingsAccountsApiResource).template(CLIENT_ID, null, 15L, false, uriInfo);
  }

  @Test
  void template_unmappedClient_throws() {
    mockClientNotMapped();

    assertThrows(ClientNotFoundException.class, () -> resource.template(CLIENT_ID, 15L, uriInfo));
  }

  // --- submitSavingsAccountApplication ---

  @Test
  void submitSavingsAccountApplication_mappedClient_returnsData() {
    mockClientMapped();
    HashMap<String, Object> map = new HashMap<>();
    map.put(SelfSavingsAccountConstants.clientIdParameterName, CLIENT_ID);
    when(dataValidator.validateSavingsApplication(any())).thenReturn(map);

    when(savingsAccountsApiResource.submitApplication("{}")).thenReturn("{}");

    String result = resource.submitSavingsAccountApplication("create", uriInfo, "{}", httpRequest);

    assertNotNull(result);
    verify(savingsAccountsApiResource).submitApplication("{}");
  }

  @Test
  void submitSavingsAccountApplication_unmappedClient_throws() {
    mockClientNotMapped();
    HashMap<String, Object> map = new HashMap<>();
    map.put(SelfSavingsAccountConstants.clientIdParameterName, CLIENT_ID);
    when(dataValidator.validateSavingsApplication(any())).thenReturn(map);

    assertThrows(
        ClientNotFoundException.class,
        () -> resource.submitSavingsAccountApplication("create", uriInfo, "{}", httpRequest));
    verify(savingsAccountsApiResource, never()).submitApplication(any());
  }

  // --- MX-525: a new account cannot belong to a group ---

  @Test
  void submitSavingsAccountApplication_groupId_throwsAndCreatesNothing() {
    mockClientMapped();
    final String json = "{\"clientId\":" + CLIENT_ID + ",\"groupId\":3}";
    HashMap<String, Object> map = new HashMap<>();
    map.put(SelfSavingsAccountConstants.clientIdParameterName, CLIENT_ID);
    when(dataValidator.validateSavingsApplication(json)).thenReturn(map);

    PlatformApiDataValidationException error =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> resource.submitSavingsAccountApplication(null, uriInfo, json, httpRequest));
    assertEquals("groupId", error.getErrors().get(0).getParameterName());
    verify(savingsAccountsApiResource, never()).submitApplication(any());
  }

  // --- modifySavingsAccountApplication ---

  @Test
  void modifySavingsAccountApplication_mappedAccount_returnsData() {
    mockSavingsMapped();

    when(savingsAccountsApiResource.update(ACCOUNT_ID, "{}", null)).thenReturn("{}");

    String result = resource.modifySavingsAccountApplication(ACCOUNT_ID, null, "{}", httpRequest);

    assertNotNull(result);
    verify(dataValidator).validateModifySavingsApplication("{}");
    verify(selfServiceOwnershipGuard, never()).validateClientOwnership(any());
    verify(savingsAccountsApiResource).update(ACCOUNT_ID, "{}", null);
  }

  @Test
  void
      modifySavingsAccountApplication_partialUpdateWithoutClientId_succeedsWithoutClientOwnershipCheck() {
    mockSavingsMapped();
    final String json = "{\"externalId\":\"x\",\"nominalAnnualInterestRate\":5.0}";
    when(dataValidator.validateModifySavingsApplication(json)).thenReturn(new HashMap<>());
    when(savingsAccountsApiResource.update(ACCOUNT_ID, json, null))
        .thenReturn("{\"resourceId\":5}");

    String result = resource.modifySavingsAccountApplication(ACCOUNT_ID, null, json, httpRequest);

    assertEquals("{\"resourceId\":5}", result);
    verify(dataValidator).validateModifySavingsApplication(json);
    verify(selfServiceOwnershipGuard).validateSavingsOwnership(ACCOUNT_ID);
    verify(selfServiceOwnershipGuard, never()).validateClientOwnership(any());
    verify(savingsAccountsApiResource).update(ACCOUNT_ID, json, null);
  }

  @Test
  void modifySavingsAccountApplication_unmappedAccount_throws() {
    mockSavingsNotMapped();

    assertThrows(
        SavingsAccountNotFoundException.class,
        () -> resource.modifySavingsAccountApplication(ACCOUNT_ID, null, "{}", httpRequest));
    verify(savingsAccountsApiResource, never()).update(anyLong(), any(), any());
  }

  @Test
  void modifySavingsAccountApplication_unsupportedCommand_throwsAndChangesNothing() {
    UnrecognizedQueryParamException error =
        assertThrows(
            UnrecognizedQueryParamException.class,
            () ->
                resource.modifySavingsAccountApplication(
                    ACCOUNT_ID, "updateWithHoldTax", "{}", httpRequest));

    assertEquals("command", error.getQueryParamKey());
    assertEquals("updateWithHoldTax", error.getQueryParamValue());
    verifyNoInteractions(savingsAccountsApiResource, applicationEventPublisher);
  }

  // --- MX-520: the account cannot be moved to another customer ---

  @Test
  void modifySavingsAccountApplication_otherUsersClient_throwsAndChangesNothing() {
    mockSavingsMapped();
    final String json = "{\"clientId\":" + CLIENT_ID + "}";
    final HashMap<String, Object> attr = new HashMap<>();
    attr.put("clientId", CLIENT_ID);
    when(dataValidator.validateModifySavingsApplication(json)).thenReturn(attr);
    mockClientNotMapped();

    assertThrows(
        ClientNotFoundException.class,
        () -> resource.modifySavingsAccountApplication(ACCOUNT_ID, null, json, httpRequest));
    verify(savingsAccountsApiResource, never()).update(anyLong(), any(), any());
  }

  @Test
  void modifySavingsAccountApplication_ownClient_updates() {
    mockSavingsMapped();
    final String json = "{\"clientId\":" + CLIENT_ID + ",\"externalId\":\"x\"}";
    final HashMap<String, Object> attr = new HashMap<>();
    attr.put("clientId", CLIENT_ID);
    when(dataValidator.validateModifySavingsApplication(json)).thenReturn(attr);
    when(savingsAccountsApiResource.update(ACCOUNT_ID, json, null)).thenReturn("{}");

    assertNotNull(resource.modifySavingsAccountApplication(ACCOUNT_ID, null, json, httpRequest));
    verify(selfServiceOwnershipGuard).validateClientOwnership(CLIENT_ID);
  }

  @Test
  void modifySavingsAccountApplication_groupId_throwsAndChangesNothing() {
    mockSavingsMapped();
    final String json = "{\"clientId\":" + CLIENT_ID + ",\"groupId\":3}";
    final HashMap<String, Object> attr = new HashMap<>();
    attr.put("clientId", CLIENT_ID);
    when(dataValidator.validateModifySavingsApplication(json)).thenReturn(attr);

    PlatformApiDataValidationException error =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> resource.modifySavingsAccountApplication(ACCOUNT_ID, null, json, httpRequest));
    assertEquals("groupId", error.getErrors().get(0).getParameterName());
    verify(savingsAccountsApiResource, never()).update(anyLong(), any(), any());
  }

  // --- MX-610: a withdraw withdraws the application before the customer is told ---

  private static final String WITHDRAW_JSON =
      "{\"withdrawnOnDate\":\"18 November 2026\",\"dateFormat\":\"dd MMMM yyyy\","
          + "\"locale\":\"en\"}";

  private SelfServiceNotificationEvent.Type publishedEventType() {
    ArgumentCaptor<SelfServiceNotificationEvent> event =
        ArgumentCaptor.forClass(SelfServiceNotificationEvent.class);
    verify(applicationEventPublisher).publishEvent(event.capture());
    return event.getValue().getType();
  }

  @Test
  void withdraw_ownApplication_withdrawsInFineractAndNotifiesWithdrawn() {
    mockAuthenticatedUser();
    when(savingsAccountsApiResource.handleCommands(
            ACCOUNT_ID, "withdrawnByApplicant", WITHDRAW_JSON))
        .thenReturn("{\"resourceId\":5}");

    assertEquals(
        "{\"resourceId\":5}",
        resource.stateTransitions(ACCOUNT_ID, "withdrawnByApplicant", WITHDRAW_JSON, httpRequest));

    verify(selfServiceOwnershipGuard).validateSavingsOwnership(ACCOUNT_ID);
    verify(savingsAccountsApiResource, never()).update(anyLong(), any(), any());
    assertEquals(SelfServiceNotificationEvent.Type.SAVINGS_WITHDRAWN, publishedEventType());
  }

  @Test
  void withdraw_otherUsersApplication_throwsAndWithdrawsNothing() {
    mockSavingsNotMapped();

    assertThrows(
        SavingsAccountNotFoundException.class,
        () ->
            resource.stateTransitions(
                ACCOUNT_ID, "withdrawnByApplicant", WITHDRAW_JSON, httpRequest));
    verify(savingsAccountsApiResource, never()).handleCommands(anyLong(), any(), any());
    verify(applicationEventPublisher, never()).publishEvent(any());
  }

  @Test
  void withdraw_otherCommand_isRejected() {
    assertThrows(
        UnrecognizedQueryParamException.class,
        () -> resource.stateTransitions(ACCOUNT_ID, "approve", WITHDRAW_JSON, httpRequest));
    verify(savingsAccountsApiResource, never()).handleCommands(anyLong(), any(), any());
  }

  @Test
  void withdraw_fineractRefuses_customerIsNotToldItWasWithdrawn() {
    when(savingsAccountsApiResource.handleCommands(
            ACCOUNT_ID, "withdrawnByApplicant", WITHDRAW_JSON))
        .thenThrow(new IllegalStateException("not pending approval"));

    assertThrows(
        IllegalStateException.class,
        () ->
            resource.stateTransitions(
                ACCOUNT_ID, "withdrawnByApplicant", WITHDRAW_JSON, httpRequest));
    verify(applicationEventPublisher, never()).publishEvent(any());
  }

  @Test
  void modifyWithWithdrawCommand_withdrawsInsteadOfModifying() {
    mockAuthenticatedUser();
    when(savingsAccountsApiResource.handleCommands(
            ACCOUNT_ID, "withdrawnByApplicant", WITHDRAW_JSON))
        .thenReturn("{\"resourceId\":5}");

    resource.modifySavingsAccountApplication(
        ACCOUNT_ID, "withdrawnByApplicant", WITHDRAW_JSON, httpRequest);

    verify(savingsAccountsApiResource, never()).update(anyLong(), any(), any());
    verify(savingsAccountsApiResource)
        .handleCommands(ACCOUNT_ID, "withdrawnByApplicant", WITHDRAW_JSON);
    assertEquals(SelfServiceNotificationEvent.Type.SAVINGS_WITHDRAWN, publishedEventType());
  }

  @Test
  void modify_notifiesUpdatedNotWithdrawn() {
    mockAuthenticatedUser();
    when(savingsAccountsApiResource.update(ACCOUNT_ID, "{}", null)).thenReturn("{}");

    resource.modifySavingsAccountApplication(ACCOUNT_ID, null, "{}", httpRequest);

    assertEquals(SelfServiceNotificationEvent.Type.SAVINGS_UPDATED, publishedEventType());
  }
}
