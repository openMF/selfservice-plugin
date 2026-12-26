/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.service;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.apache.fineract.selfservice.shareholder.exception.ShareholderException;

/**
 * What a shareholder captures: identity, address and profile. The names of the fields and their
 * options are the ones of the account opening of the online banking.
 */
public final class ShareholderSections {

  public static final String PERSON = "persona";
  public static final String ADDRESS = "domicilio";
  public static final String PROFILE = "perfil";
  public static final List<String> ALL = List.of(PERSON, ADDRESS, PROFILE);

  static final Set<String> STATES =
      Set.of(
          "AS", "BC", "BS", "CC", "CS", "CH", "DF", "CL", "CM", "DG", "MC", "GT", "GR", "HG", "JC",
          "MN", "MS", "NT", "NL", "OC", "PL", "QT", "QR", "SP", "SL", "SR", "TC", "TS", "TL", "VZ",
          "YN", "ZS");
  private static final Set<String> OCCUPATIONS =
      Set.of(
          "empleado_privado",
          "empleado_publico",
          "profesionista",
          "comerciante",
          "empresario",
          "hogar",
          "estudiante",
          "jubilado",
          "otro");
  private static final Set<String> SOURCES =
      Set.of(
          "salario",
          "honorarios",
          "negocio",
          "ventas",
          "aportaciones",
          "financiamiento",
          "pension",
          "ahorro",
          "herencia",
          "otro");
  private static final String CURP = "[A-Z]{4}\\d{6}[HMX][A-Z]{2}[B-DF-HJ-NP-TV-Z]{3}[A-Z\\d]\\d";
  private static final String RFC = "[A-ZÑ&]{4}\\d{6}[A-Z\\d]{3}";
  private static final String CURP_ALPHABET = "0123456789ABCDEFGHIJKLMNÑOPQRSTUVWXYZ";
  private static final String NAME = "[\\p{L}][\\p{L}\\p{M}.'\\- ]{0,59}";
  private static final int OLDEST = 120;

  private ShareholderSections() {}

  /**
   * @return only the known fields, clean
   * @throws ShareholderException 422 with a message for each field that is wrong
   */
  public static JsonObject validate(
      final String section, final JsonObject raw, final LocalDate today) {
    final Reader reader = new Reader(raw);
    switch (section) {
      case PERSON -> person(reader, today);
      case ADDRESS -> address(reader);
      case PROFILE -> profile(reader);
      default -> throw ShareholderException.notFound();
    }
    if (!reader.errors.isEmpty()) {
      throw ShareholderException.invalid(reader.errors);
    }
    return reader.out;
  }

  private static void person(final Reader in, final LocalDate today) {
    final String nationality =
        in.option("nacionalidad", Set.of("MX", "OTRA"), "Elige tu nacionalidad.");
    final boolean mexican = "MX".equals(nationality);
    in.pattern("nombre", NAME, "Escribe tu nombre.", true);
    in.pattern("primerApellido", NAME, "Escribe tu primer apellido.", true);
    in.pattern("segundoApellido", NAME, "Revisa tu segundo apellido.", false);
    final LocalDate birth = in.date("fechaNacimiento", today);
    in.option("genero", Set.of("M", "H", "X"), "Elige una opción.");
    final String state = in.text("entidadNacimiento");
    if (STATES.contains(state) || "NE".equals(state)) {
      in.keep("entidadNacimiento", state);
    } else {
      in.wrong("entidadNacimiento", "Elige la entidad.");
    }
    if (!mexican && !nationality.isEmpty()) {
      in.pattern("pais", NAME, "Escribe el país.", true);
    }
    final String curp = in.text("curp").toUpperCase(Locale.ROOT);
    if (!curp.isEmpty() || mexican) {
      if (!isCurp(curp)) {
        in.wrong("curp", "Revisa la CURP: tiene 18 caracteres y un dígito verificador.");
      } else if (birth != null && !curp.substring(4, 10).equals(yymmdd(birth))) {
        in.wrong("fechaNacimiento", "La fecha no coincide con tu CURP.");
      } else {
        in.keep("curp", curp);
      }
    }
    in.pattern("rfc", RFC, "Revisa el RFC: tiene 13 caracteres.", false);
    in.pattern("serieFirma", "\\d{20}", "El número de serie tiene 20 dígitos.", false);
  }

  private static void address(final Reader in) {
    in.pattern("codigoPostal", "\\d{5}", "Escribe 5 dígitos.", true);
    in.option("estado", STATES, "Elige el estado.");
    in.free("municipio", 80, "Escribe el municipio o alcaldía.", true);
    in.free("ciudad", 80, "Revisa la ciudad.", false);
    in.free("colonia", 80, "Escribe la colonia.", true);
    in.free("calle", 100, "Escribe la calle.", true);
    in.free("numeroExterior", 20, "Escribe el número, o S/N.", true);
    in.free("numeroInterior", 20, "Revisa el número interior.", false);
    in.flag("coincideIne", "Elige una opción.");
  }

  private static void profile(final Reader in) {
    in.option("ocupacion", OCCUPATIONS, "Elige tu ocupación.");
    in.free("detalleOcupacion", 120, "Escribe a qué te dedicas.", true);
    in.option("origenRecursos", SOURCES, "Elige el origen de los recursos.");
    final Boolean own = in.flag("cuentaPropia", "Elige una opción.");
    if (Boolean.FALSE.equals(own)) {
      in.free("titularReal", 200, "Escribe el nombre completo de esa persona.", true);
    }
    final Boolean exposed = in.flag("pep", "Elige una opción.");
    if (Boolean.TRUE.equals(exposed)) {
      in.free("detallePep", 200, "Escribe el cargo o el parentesco.", true);
    }
  }

  /** Structure and check digit. */
  static boolean isCurp(final String curp) {
    if (!curp.matches(CURP)) {
      return false;
    }
    int sum = 0;
    for (int i = 0; i < 17; i++) {
      sum += CURP_ALPHABET.indexOf(curp.charAt(i)) * (18 - i);
    }
    return curp.charAt(17) - '0' == (10 - sum % 10) % 10;
  }

  private static String yymmdd(final LocalDate date) {
    return String.format(
        Locale.ROOT,
        "%02d%02d%02d",
        date.getYear() % 100,
        date.getMonthValue(),
        date.getDayOfMonth());
  }

  /** Reads the fields one by one and gathers what is wrong. */
  private static final class Reader {
    private final JsonObject raw;
    private final JsonObject out = new JsonObject();
    private final Map<String, String> errors = new LinkedHashMap<>();

    Reader(final JsonObject raw) {
      this.raw = raw;
    }

    String text(final String field) {
      final JsonElement value = raw.get(field);
      return value == null || !value.isJsonPrimitive()
          ? ""
          : value.getAsString().replaceAll("[\\p{Cntrl}\\s]+", " ").trim();
    }

    void keep(final String field, final String value) {
      out.addProperty(field, value);
    }

    void wrong(final String field, final String message) {
      errors.put(field, message);
    }

    void pattern(
        final String field, final String pattern, final String message, final boolean required) {
      final String value = text(field);
      if (value.matches(pattern)) {
        keep(field, value);
      } else if (required || !value.isEmpty()) {
        wrong(field, message);
      }
    }

    void free(final String field, final int max, final String message, final boolean required) {
      final String value = text(field);
      if (value.isEmpty() ? required : value.length() > max) {
        wrong(field, message);
      } else if (!value.isEmpty()) {
        keep(field, value);
      }
    }

    String option(final String field, final Set<String> options, final String message) {
      final String value = text(field);
      if (!options.contains(value)) {
        wrong(field, message);
        return "";
      }
      keep(field, value);
      return value;
    }

    /** {@code null} when it was not answered. */
    Boolean flag(final String field, final String message) {
      final String value = text(field);
      if (!value.equals("true") && !value.equals("false")) {
        wrong(field, message);
        return null;
      }
      out.addProperty(field, Boolean.valueOf(value));
      return Boolean.valueOf(value);
    }

    LocalDate date(final String field, final LocalDate today) {
      try {
        final LocalDate date = LocalDate.parse(text(field));
        if (date.isBefore(today) && date.isAfter(today.minusYears(OLDEST))) {
          keep(field, date.toString());
          return date;
        }
      } catch (DateTimeParseException e) {
        // reported below
      }
      wrong(field, "Revisa la fecha.");
      return null;
    }
  }
}
