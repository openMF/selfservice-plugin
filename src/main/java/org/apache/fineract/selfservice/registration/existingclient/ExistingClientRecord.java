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

import java.time.LocalDate;

/**
 * The client profile fields the existing-client onboarding needs. Never serialized to the API:
 * the caller only receives the masked values built by {@link ExistingClientMasker}.
 *
 * @param clientId Fineract client id
 * @param accountNumber client account number ({@code m_client.account_no})
 * @param legalForm {@code m_client.legal_form_enum}: 1 person, 2 entity
 * @param statusEnum {@code m_client.status_enum}: 300 is active
 * @param displayName {@code m_client.display_name}
 * @param firstName person first name
 * @param middleName person middle name
 * @param lastName person last name
 * @param fullName entity name
 * @param email email on file
 * @param mobile mobile number on file
 * @param dateOfBirth person birth date
 * @param incorporationDate entity constitution date ({@code m_client_non_person})
 */
public record ExistingClientRecord(
    Long clientId,
    String accountNumber,
    Integer legalForm,
    Integer statusEnum,
    String displayName,
    String firstName,
    String middleName,
    String lastName,
    String fullName,
    String email,
    String mobile,
    LocalDate dateOfBirth,
    LocalDate incorporationDate) {

  public static final int LEGAL_FORM_ENTITY = 2;
  public static final int STATUS_ACTIVE = 300;

  public boolean isEntity() {
    return legalForm != null && legalForm == LEGAL_FORM_ENTITY;
  }

  public boolean isActive() {
    return statusEnum != null && statusEnum == STATUS_ACTIVE;
  }

  /** Birth date for a person, constitution date for an entity. */
  public LocalDate referenceDate() {
    return isEntity() ? incorporationDate : dateOfBirth;
  }

  /** Name shown (masked) to the caller. */
  public String nameForDisplay() {
    if (isEntity()) {
      return firstNonBlank(fullName, displayName);
    }
    String joined =
        String.join(
                " ",
                nullToEmpty(firstName),
                nullToEmpty(middleName),
                nullToEmpty(lastName))
            .trim()
            .replaceAll("\\s+", " ");
    return firstNonBlank(joined, displayName);
  }

  public boolean hasEmail() {
    return email != null && !email.isBlank();
  }

  public boolean hasMobile() {
    return mobile != null && !mobile.isBlank();
  }

  private static String nullToEmpty(String value) {
    return value == null ? "" : value;
  }

  private static String firstNonBlank(String a, String b) {
    if (a != null && !a.isBlank()) {
      return a;
    }
    return b == null ? "" : b;
  }
}
