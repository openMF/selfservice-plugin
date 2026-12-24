/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.domain;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The closed answers of the profile, with the text of each one in both languages. */
public final class ProfileCatalog {

  /** One answer a person can choose. */
  public record Option(String key, String spanish, String english) {
    public String label(final String language) {
      return "en".equals(language) ? english : spanish;
    }
  }

  public static final List<Option> ECONOMIC_ACTIVITIES =
      List.of(
          new Option(
              "EMPLOYEE", "Empleo en empresa o gobierno", "Employed by a company or government"),
          new Option("BUSINESS_OWNER", "Negocio o empresa propia", "Own business"),
          new Option("SELF_EMPLOYED", "Trabajo por cuenta propia", "Self-employed"),
          new Option("COMMERCE", "Comercio", "Retail or trade"),
          new Option("AGRICULTURE", "Campo, ganadería o pesca", "Farming, livestock or fishing"),
          new Option("HOUSEHOLD", "Hogar", "Homemaker"),
          new Option("STUDENT", "Estudios", "Student"),
          new Option("RETIRED", "Jubilación o pensión", "Retired"),
          new Option("UNEMPLOYED", "Sin empleo por ahora", "Not working right now"),
          new Option("OTHER", "Otra", "Other"));

  public static final List<Option> SOURCES_OF_FUNDS =
      List.of(
          new Option("SALARY", "Sueldo", "Salary"),
          new Option("BUSINESS_INCOME", "Ingresos de mi negocio", "Income from my business"),
          new Option("PROFESSIONAL_FEES", "Honorarios", "Professional fees"),
          new Option("PENSION", "Pensión", "Pension"),
          new Option("REMITTANCES", "Remesas", "Remittances"),
          new Option("FAMILY_SUPPORT", "Apoyo de mi familia", "Family support"),
          new Option("GOVERNMENT_PROGRAM", "Programa de gobierno", "Government programme"),
          new Option("SAVINGS", "Ahorros o inversiones", "Savings or investments"),
          new Option("LOAN", "Crédito", "Loan"),
          new Option("OTHER", "Otro", "Other"));

  public static final List<Option> ACCOUNT_PURPOSES =
      List.of(
          new Option("PAYROLL", "Recibir mi sueldo", "Receive my salary"),
          new Option("PERSONAL_EXPENSES", "Gastos personales", "Personal expenses"),
          new Option("SAVINGS", "Ahorrar", "Save"),
          new Option("BUSINESS", "Operar mi negocio", "Run my business"),
          new Option("REMITTANCES", "Recibir remesas", "Receive remittances"),
          new Option("LOAN_PAYMENT", "Pagar un crédito", "Pay a loan"),
          new Option("OTHER", "Otro", "Other"));

  private ProfileCatalog() {}

  public static boolean contains(final List<Option> options, final String key) {
    return options.stream().anyMatch(option -> option.key().equals(key));
  }

  /** The three lists as the API returns them. */
  public static Map<String, Object> toMap(final String language) {
    final Map<String, Object> out = new LinkedHashMap<>();
    out.put(ProfileField.ECONOMIC_ACTIVITY.key(), rows(ECONOMIC_ACTIVITIES, language));
    out.put(ProfileField.SOURCE_OF_FUNDS.key(), rows(SOURCES_OF_FUNDS, language));
    out.put(ProfileField.ACCOUNT_PURPOSE.key(), rows(ACCOUNT_PURPOSES, language));
    return out;
  }

  private static List<Map<String, String>> rows(final List<Option> options, final String language) {
    return options.stream()
        .map(option -> Map.of("key", option.key(), "name", option.label(language)))
        .toList();
  }

  /** Names of the enum-like fields, for messages. */
  static List<Option> of(final ProfileField field) {
    return switch (field) {
      case ECONOMIC_ACTIVITY -> ECONOMIC_ACTIVITIES;
      case SOURCE_OF_FUNDS -> SOURCES_OF_FUNDS;
      case ACCOUNT_PURPOSE -> ACCOUNT_PURPOSES;
      default -> List.of();
    };
  }

  /** Every key of every list, for the tests. */
  static List<String> keys() {
    return Arrays.stream(ProfileField.values())
        .flatMap(field -> of(field).stream())
        .map(Option::key)
        .toList();
  }
}
