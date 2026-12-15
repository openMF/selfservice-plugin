/**
 * Licensed to the Apache Software Foundation (ASF) under one or more contributor license
 * agreements. See the NOTICE file distributed with this work for additional information regarding
 * copyright ownership. The ASF licenses this file to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance with the License. You may obtain a
 * copy of the License at
 *
 * <p>http://www.apache.org/licenses/LICENSE-2.0
 *
 * <p>Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either
 * express or implied. See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.fineract.selfservice.registration.existingclient;

import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;

/**
 * A short-lived existing-client onboarding attempt ({@code m_selfservice_existing_client_lookup}).
 *
 * <p>The opaque {@link #token} is the only handle the caller gets; the client id never leaves the
 * server. The counters bound how many birth dates and codes can be tried before the attempt is
 * closed and the caller has to start over.
 */
@Getter
@Setter
public class ExistingClientLookup {

  private Long id;
  private String token;
  private Long clientId;
  private Long registrationId;
  private String channel;
  private LocalDateTime createdAt;
  private LocalDateTime expiresAt;
  private int birthDateFailures;
  private int codeFailures;
  private int sendCount;
  private LocalDateTime lastSentAt;
  private boolean birthDateVerified;
  private boolean codeVerified;
  private boolean consumed;
  private String clientIp;

  public boolean isUsable(LocalDateTime now) {
    return !consumed && expiresAt != null && now.isBefore(expiresAt);
  }
}
