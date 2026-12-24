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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Error of the existing-client onboarding API. The messages are deliberately generic: a wrong
 * CURP/RFC, a wrong client number and an inactive client all answer the same 404, so the API cannot
 * be used to find out which of them exists.
 */
public class ExistingClientOnboardingException extends RuntimeException {

  public static final String INVALID_INPUT = "error.msg.self.service.existing.client.invalid.input";
  public static final String NOT_FOUND = "error.msg.self.service.existing.client.not.found";
  public static final String ALREADY_LINKED = "error.msg.self.service.client.already.linked";
  public static final String NO_CONTACT = "error.msg.self.service.existing.client.no.contact";
  public static final String NO_REFERENCE_DATE =
      "error.msg.self.service.existing.client.no.reference.date";
  public static final String SESSION_EXPIRED =
      "error.msg.self.service.existing.client.session.expired";
  public static final String VERIFICATION_FAILED =
      "error.msg.self.service.existing.client.verification.failed";
  public static final String CHANNEL_UNAVAILABLE =
      "error.msg.self.service.existing.client.channel.unavailable";
  public static final String CODE_INVALID = "error.msg.self.service.existing.client.code.invalid";
  public static final String CODE_EXPIRED = "error.msg.self.service.existing.client.code.expired";
  public static final String RESEND_TOO_SOON =
      "error.msg.self.service.existing.client.resend.too.soon";
  public static final String RESEND_LIMIT = "error.msg.self.service.existing.client.resend.limit";
  public static final String TOO_MANY_REQUESTS =
      "error.msg.self.service.existing.client.too.many.requests";
  public static final String USERNAME_INVALID =
      "error.msg.self.service.existing.client.username.invalid";
  public static final String DUPLICATE_USERNAME = "error.msg.user.duplicate.username";
  public static final String PASSWORD_INVALID =
      "error.msg.self.service.existing.client.password.invalid";

  private final int httpStatus;
  private final String errorCode;
  private final Map<String, Object> details;

  public ExistingClientOnboardingException(int httpStatus, String errorCode, String message) {
    this(httpStatus, errorCode, message, Collections.emptyMap());
  }

  public ExistingClientOnboardingException(
      int httpStatus, String errorCode, String message, Map<String, Object> details) {
    super(message);
    this.httpStatus = httpStatus;
    this.errorCode = errorCode;
    this.details = Collections.unmodifiableMap(new LinkedHashMap<>(details));
  }

  public int getHttpStatus() {
    return httpStatus;
  }

  public String getErrorCode() {
    return errorCode;
  }

  public Map<String, Object> getDetails() {
    return details;
  }
}
