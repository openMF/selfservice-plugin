/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Map;
import org.apache.fineract.infrastructure.configuration.data.ExternalServiceConfigurationData;
import org.apache.fineract.infrastructure.configuration.service.ExternalServiceConfigurationService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

class SelfServiceRateLimitPropertiesTest {

  private final ExternalServiceConfigurationService configurationService =
      mock(ExternalServiceConfigurationService.class);
  private final SelfServiceRateLimitProperties properties =
      new SelfServiceRateLimitProperties(
          configurationService, new SelfServiceRateLimitPropertyReader(configurationService));

  private void storedProperties(Map<String, String> values) {
    when(configurationService.getConfiguration("SELF_SERVICE_RATE_LIMIT"))
        .thenReturn(
            ExternalServiceConfigurationData.builder()
                .serviceName("SELF_SERVICE_RATE_LIMIT")
                .properties(values)
                .build());
  }

  @Test
  void rateLimitReadsUseAnIndependentReadOnlyTransaction() {
    var manager = mock(PlatformTransactionManager.class);
    var status = mock(TransactionStatus.class);
    when(manager.getTransaction(any())).thenReturn(status);
    storedProperties(Map.of("perResource", "12"));
    var factory = new ProxyFactory(new SelfServiceRateLimitPropertyReader(configurationService));
    factory.setProxyTargetClass(true);
    factory.addAdvice(
        new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));
    var reader = (SelfServiceRateLimitPropertyReader) factory.getProxy();
    var service = new SelfServiceRateLimitProperties(configurationService, reader);

    assertEquals(12, service.perResource());
    var definition = ArgumentCaptor.forClass(TransactionDefinition.class);
    verify(manager).getTransaction(definition.capture());
    assertEquals(
        TransactionDefinition.PROPAGATION_REQUIRES_NEW,
        definition.getValue().getPropagationBehavior());
    assertTrue(definition.getValue().isReadOnly());
    verify(manager).commit(status);
  }

  @Test
  void failedReadRollsBackBeforeFallingBack() {
    var manager = mock(PlatformTransactionManager.class);
    var status = mock(TransactionStatus.class);
    when(manager.getTransaction(any())).thenReturn(status);
    when(configurationService.getConfiguration("SELF_SERVICE_RATE_LIMIT"))
        .thenThrow(new IllegalStateException("database unavailable"));
    var factory = new ProxyFactory(new SelfServiceRateLimitPropertyReader(configurationService));
    factory.setProxyTargetClass(true);
    factory.addAdvice(
        new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));
    var reader = (SelfServiceRateLimitPropertyReader) factory.getProxy();
    var service = new SelfServiceRateLimitProperties(configurationService, reader);

    assertEquals(10, service.perResource());
    verify(manager).rollback(status);
  }

  @Test
  void retentionDays_isFiveYearsWhenNotConfigured() {
    storedProperties(Map.of());

    assertEquals(1825, properties.retentionDays());
  }

  @Test
  void retentionDays_usesTheTenantsOwnValue() {
    storedProperties(Map.of("retentionDays", "3650"));

    assertEquals(3650, properties.retentionDays());
  }

  @Test
  void retentionDays_doesNotHideAFailedRead() {
    // Falling back to 5 years here could delete records the tenant wants to keep
    when(configurationService.getConfiguration("SELF_SERVICE_RATE_LIMIT"))
        .thenThrow(new IllegalStateException("tenant database down"));

    assertThrows(IllegalStateException.class, properties::retentionDays);
  }

  @Test
  void retentionDays_doesNotAcceptABadValue() {
    storedProperties(Map.of("retentionDays", "0"));
    assertThrows(IllegalStateException.class, properties::retentionDays);

    storedProperties(Map.of("retentionDays", "abc"));
    assertThrows(NumberFormatException.class, properties::retentionDays);
  }
}
