/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.security.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.infrastructure.security.service.PlatformPasswordEncoder;
import org.apache.fineract.organisation.office.domain.Office;
import org.apache.fineract.selfservice.registration.data.SelfServiceForgotPasswordDataValidator;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserRepository;
import org.apache.fineract.useradministration.domain.PasswordValidationPolicyRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Proves the ordering contract that closes the refresh-token race: the password hash and the
 * revocation of every token commit in the same transaction.
 *
 * <p>Without this, {@code changePassword} committed first and the revocation was a second
 * transaction, so a refresh that acquired the user lock in between could mint a token pair that
 * survived if the revocation failed. These tests fail if the revocation moves out of the password
 * change's transaction.
 */
class SelfUserPasswordChangeTransactionTest {

  private static final String NEW_PASSWORD = "N3w-Passw0rd!";
  private static final String BODY =
      "{\"password\":\"" + NEW_PASSWORD + "\",\"repeatPassword\":\"" + NEW_PASSWORD + "\"}";
  private static final long USER_ID = 42L;

  private final AppSelfServiceUserRepository repository = mock(AppSelfServiceUserRepository.class);
  private final PlatformPasswordEncoder encoder = mock(PlatformPasswordEncoder.class);
  private final PasswordValidationPolicyRepository policyRepository =
      mock(PasswordValidationPolicyRepository.class);
  private final SelfServiceAuthenticationTokenService tokenService =
      mock(SelfServiceAuthenticationTokenService.class);
  private final AppSelfServiceUser authenticated = mock(AppSelfServiceUser.class);
  private final AppSelfServiceUser persisted = mock(AppSelfServiceUser.class);

  private SelfUserPasswordChangeService service;
  private SelfUserPasswordChangeService transactionalService;
  private RecordingTransactionManager transactions;

  @BeforeEach
  void setUp() {
    final FromJsonHelper json = new FromJsonHelper();
    service =
        new SelfUserPasswordChangeService(
            json,
            repository,
            encoder,
            policyRepository,
            new SelfServiceForgotPasswordDataValidator(json),
            tokenService);
    transactions = new RecordingTransactionManager();
    transactionalService = transactionalProxy(service, transactions);

    final Office office = mock(Office.class);
    when(office.getId()).thenReturn(1L);
    when(authenticated.getId()).thenReturn(USER_ID);
    when(persisted.getId()).thenReturn(USER_ID);
    when(persisted.getOffice()).thenReturn(office);
    when(repository.findByIdForUpdate(USER_ID)).thenReturn(Optional.of(persisted));
    when(encoder.encode(persisted)).thenReturn("ENCODED");
  }

  @Test
  void revocationRunsInsideThePasswordChangeTransactionBeforeCommit() {
    doAnswer(
            invocation -> {
              assertTrue(
                  TransactionSynchronizationManager.isActualTransactionActive(),
                  "token revocation must run inside the password-change transaction");
              assertFalse(
                  transactions.events.contains("commit"),
                  "the revocation must happen before the transaction commits");
              transactions.events.add("invalidate");
              return null;
            })
        .when(tokenService)
        .invalidateAllForUser(USER_ID);

    transactionalService.changePassword(authenticated, BODY, true);

    assertEquals(List.of("begin", "invalidate", "commit"), transactions.events);
  }

  @Test
  void ifRevocationFailsThePasswordUpdateIsRolledBack() {
    doThrow(new IllegalStateException("revocation failed"))
        .when(tokenService)
        .invalidateAllForUser(USER_ID);

    assertThrows(
        IllegalStateException.class,
        () -> transactionalService.changePassword(authenticated, BODY, true));

    assertEquals(List.of("begin", "rollback"), transactions.events);
  }

  @Test
  void aFailingPasswordUpdateRollsBackWithoutRevoking() {
    when(repository.saveAndFlush(persisted)).thenThrow(new IllegalStateException("db down"));

    assertThrows(
        IllegalStateException.class,
        () -> transactionalService.changePassword(authenticated, BODY, true));

    assertEquals(List.of("begin", "rollback"), transactions.events);
    verify(tokenService, never()).invalidateAllForUser(any());
  }

  @Test
  void whenInvalidationIsOffThePasswordChangeCommitsWithoutRevoking() {
    transactionalService.changePassword(authenticated, BODY, false);

    assertEquals(List.of("begin", "commit"), transactions.events);
    verify(tokenService, never()).invalidateAllForUser(any());
  }

  private static SelfUserPasswordChangeService transactionalProxy(
      final SelfUserPasswordChangeService target,
      final PlatformTransactionManager transactionManager) {
    final TransactionInterceptor interceptor = new TransactionInterceptor();
    interceptor.setTransactionManager(transactionManager);
    interceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
    final ProxyFactory factory = new ProxyFactory(target);
    factory.setProxyTargetClass(true);
    factory.addAdvice(interceptor);
    return (SelfUserPasswordChangeService) factory.getProxy();
  }

  /** Records the begin/commit/rollback boundaries without needing a database. */
  private static final class RecordingTransactionManager
      extends AbstractPlatformTransactionManager {

    private final List<String> events = new ArrayList<>();

    @Override
    protected Object doGetTransaction() {
      return new Object();
    }

    @Override
    protected void doBegin(final Object transaction, final TransactionDefinition definition) {
      events.add("begin");
    }

    @Override
    protected void doCommit(final DefaultTransactionStatus status) {
      events.add("commit");
    }

    @Override
    protected void doRollback(final DefaultTransactionStatus status) {
      events.add("rollback");
    }
  }
}
