/**
 * Licensed to the Apache Software Foundation (ASF) under one or more contributor license
 * agreements. See the NOTICE file distributed with this work for additional information regarding
 * copyright ownership. The ASF licenses this file to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance with the License. You may obtain one a
 * copy of the License at
 *
 * <p>http://www.apache.org/licenses/LICENSE-2.0
 *
 * <p>Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either
 * express or implied. See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.fineract.selfservice.client.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.apache.fineract.infrastructure.core.service.PaginationHelper;
import org.apache.fineract.infrastructure.core.service.database.DatabaseSpecificSQLGenerator;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

@ExtendWith(MockitoExtension.class)
class SelfServiceClientPaginationTest {

  @Mock private JdbcTemplate jdbcTemplate;
  @Mock private PlatformSelfServiceSecurityContext context;
  @Mock private AppSelfServiceUser user;
  @Mock private PaginationHelper paginationHelper;
  @Mock private DatabaseSpecificSQLGenerator sqlGenerator;
  @InjectMocks private SelfServiceClientReadPlatformServiceImpl service;

  @Test
  void appliesDefaultLimitAndRequestedOffsetToQuery() {
    when(context.officeHierarchy()).thenReturn(".");
    when(context.authenticatedSelfServiceUser()).thenReturn(user);
    when(user.getId()).thenReturn(1L);
    when(sqlGenerator.limit(200, 10)).thenReturn("LIMIT 200 OFFSET 10");

    service.retrieveAll(SelfServiceSearchParameters.builder().offset(10).build());

    verify(paginationHelper)
        .fetchPage(eq(jdbcTemplate), contains("LIMIT 200 OFFSET 10"), any(Object[].class), any());
  }
}
