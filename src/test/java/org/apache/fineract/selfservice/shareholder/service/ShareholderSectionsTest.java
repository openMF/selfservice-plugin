/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Set;
import org.apache.fineract.selfservice.shareholder.exception.ShareholderException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ShareholderSectionsTest {

  private static final LocalDate TODAY = LocalDate.of(2026, 12, 26);
  // Built here: no identity number is written in the sources.
  private static final String CURP = fakeCurp("PUFL900514MGTRCC0");

  private static String fakeCurp(final String first) {
    for (int digit = 0; digit < 10; digit++) {
      if (ShareholderSections.isCurp(first + digit)) {
        return first + digit;
      }
    }
    throw new IllegalStateException();
  }

  private static JsonObject person() {
    final JsonObject json =
        JsonParser.parseString(
                "{'nacionalidad':'MX','nombre':' Lucía ','primerApellido':'Prueba',"
                    + "'fechaNacimiento':'1990-05-14','genero':'M','entidadNacimiento':'GT',"
                    + "'extra':'x'}")
            .getAsJsonObject();
    json.addProperty("curp", CURP);
    return json;
  }

  private static Set<String> wrong(final String section, final JsonObject json) {
    return assertThrows(
            ShareholderException.class, () -> ShareholderSections.validate(section, json, TODAY))
        .getFields()
        .keySet();
  }

  @ParameterizedTest
  @ValueSource(strings = {"ar-EG", "tr-TR"})
  void theLanguageOfTheServerDoesNotMatter(final String language) {
    final Locale before = Locale.getDefault();
    Locale.setDefault(Locale.forLanguageTag(language));
    try {
      final JsonObject json = person();
      json.addProperty("curp", fakeCurp("PIFL900514MGTRCC0").toLowerCase(Locale.ROOT));
      ShareholderSections.validate("persona", json, TODAY);
    } finally {
      Locale.setDefault(before);
    }
  }

  @Test
  void keepsOnlyWhatItKnows() {
    final JsonObject clean = ShareholderSections.validate("persona", person(), TODAY);
    assertEquals("Lucía", clean.get("nombre").getAsString());
    assertFalse(clean.has("extra"));
    assertFalse(clean.has("rfc"));
  }

  @Test
  void theCurpHasItsCheckDigitAndTheBirthDate() {
    final JsonObject other = person();
    other.addProperty("fechaNacimiento", "1990-05-15");
    assertEquals(Set.of("fechaNacimiento"), wrong("persona", other));
    final JsonObject typo = person();
    typo.addProperty("curp", CURP.substring(0, 17) + (CURP.charAt(17) == '9' ? '0' : '9'));
    assertEquals(Set.of("curp"), wrong("persona", typo));
  }

  @Test
  void aForeignerNeedsTheCountryAndNotTheCurp() {
    final JsonObject json = person();
    json.remove("curp");
    assertEquals(Set.of("curp"), wrong("persona", json));
    json.addProperty("nacionalidad", "OTRA");
    assertEquals(Set.of("pais"), wrong("persona", json));
    json.addProperty("pais", "Colombia");
    assertTrue(ShareholderSections.validate("persona", json, TODAY).has("pais"));
  }

  @Test
  void anEmptySectionSaysEverythingThatIsMissing() {
    assertEquals(
        Set.of(
            "codigoPostal",
            "estado",
            "municipio",
            "colonia",
            "calle",
            "numeroExterior",
            "coincideIne"),
        wrong("domicilio", new JsonObject()));
    assertEquals(
        Set.of("ocupacion", "detalleOcupacion", "origenRecursos", "cuentaPropia", "pep"),
        wrong("perfil", new JsonObject()));
  }

  @Test
  void someAnswersNeedADetail() {
    final JsonObject json =
        JsonParser.parseString(
                "{'ocupacion':'empresario','detalleOcupacion':'Comercio','origenRecursos':"
                    + "'negocio','cuentaPropia':false,'pep':true}")
            .getAsJsonObject();
    assertEquals(Set.of("titularReal", "detallePep"), wrong("perfil", json));
  }

  @Test
  void anUnknownSectionDoesNotExist() {
    assertEquals(
        404,
        assertThrows(
                ShareholderException.class,
                () -> ShareholderSections.validate("empresa", new JsonObject(), TODAY))
            .getStatus());
  }
}
