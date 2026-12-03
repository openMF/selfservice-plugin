/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this work, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.portfolio.savings.domain.SavingsAccount;
import org.apache.fineract.portfolio.savings.domain.SavingsAccountRepositoryWrapper;
import org.apache.fineract.portfolio.savings.exception.SavingsAccountNotFoundException;
import org.apache.fineract.selfservice.account.domain.SelfServiceSameBankTransferAuditRepository;
import org.apache.fineract.selfservice.account.exception.SelfAccountTransferTransactionNotFoundException;
import org.apache.fineract.selfservice.security.guard.SelfServiceOwnershipGuard;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserClientMapping;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.jdbc.core.JdbcTemplate;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SelfAccountTransferReadServiceImplTest {

  private static final Long ACCOUNT_ID = 30L;
  private static final Long FIRST_CLIENT_ID = 1L;
  private static final Long SECOND_CLIENT_ID = 2L;
  private static final String TXN_ID = "op-1";

  @Mock private JdbcTemplate jdbcTemplate;
  @Mock private PlatformSelfServiceSecurityContext context;
  @Mock private SavingsAccountRepositoryWrapper savingsAccountRepositoryWrapper;
  @Mock private SelfServiceSameBankTransferAuditRepository sameBankTransferAuditRepository;
  @Mock private PinExternalTransferService pinExternalTransferService;
  @Mock private SinpeExternalApiClient sinpeExternalApiClient;
  @Mock private SelfServiceOwnershipGuard ownershipGuard;

  @InjectMocks private SelfAccountTransferReadServiceImpl service;

  /** The user is linked to two clients and the account belongs to the second one. */
  @BeforeEach
  void setUp() {
    Client firstClient = client(FIRST_CLIENT_ID);
    Client secondClient = client(SECOND_CLIENT_ID);
    AppSelfServiceUser user = mock(AppSelfServiceUser.class);
    Set<AppSelfServiceUserClientMapping> mappings =
        new LinkedHashSet<>(List.of(mapping(firstClient), mapping(secondClient)));
    when(user.getAppUserClientMappings()).thenReturn(mappings);
    when(context.authenticatedSelfServiceUser()).thenReturn(user);

    SavingsAccount savingsAccount = mock(SavingsAccount.class);
    when(savingsAccount.getClient()).thenReturn(secondClient);
    when(savingsAccountRepositoryWrapper.findOneWithNotFoundDetection(ACCOUNT_ID))
        .thenReturn(savingsAccount);
  }

  @Test
  void retrieveTransactionDetails_acceptsAnAccountOfTheSecondLinkedClient() {
    when(sameBankTransferAuditRepository.findAuditDetail(SECOND_CLIENT_ID, ACCOUNT_ID, TXN_ID))
        .thenReturn(Optional.empty());

    // Not refused as "not owned"; the receipt is looked up for the account's own client
    assertThrows(
        SelfAccountTransferTransactionNotFoundException.class,
        () -> service.retrieveTransactionDetails(ACCOUNT_ID, TXN_ID, "SAME_BANK"));

    verify(ownershipGuard).validateSavingsOwnership(ACCOUNT_ID);
    verify(sameBankTransferAuditRepository).findAuditDetail(SECOND_CLIENT_ID, ACCOUNT_ID, TXN_ID);
  }

  @Test
  void retrieveTransactionDetails_rejectsAnAccountThatIsNotLinked() {
    doThrow(new SavingsAccountNotFoundException(ACCOUNT_ID))
        .when(ownershipGuard)
        .validateSavingsOwnership(ACCOUNT_ID);

    PlatformApiDataValidationException exception =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> service.retrieveTransactionDetails(ACCOUNT_ID, TXN_ID, "SAME_BANK"));

    assertEquals(
        "error.msg.self.account.transfer.account.not.owned",
        exception.getErrors().get(0).getUserMessageGlobalisationCode());
    verifyNoInteractions(sameBankTransferAuditRepository);
  }

  private Client client(Long clientId) {
    Client client = mock(Client.class);
    when(client.getId()).thenReturn(clientId);
    return client;
  }

  private AppSelfServiceUserClientMapping mapping(Client client) {
    AppSelfServiceUserClientMapping mapping = mock(AppSelfServiceUserClientMapping.class);
    when(mapping.getClient()).thenReturn(client);
    return mapping;
  }
}
