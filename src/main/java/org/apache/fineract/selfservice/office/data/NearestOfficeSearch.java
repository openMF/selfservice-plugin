/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.data.DataValidatorBuilder;

/**
 * A validated nearest-branch search.
 *
 * <p>Text filters are trimmed, and blank ones are {@code null}. Service filters are lower-cased and
 * de-duplicated. {@code sections} names the optional profile sections to return.
 */
public record NearestOfficeSearch(
    double latitude,
    double longitude,
    int limit,
    Double radiusKm,
    List<String> services,
    boolean openNow,
    String name,
    String externalId,
    String city,
    String state,
    Set<Section> sections) {

  /** Optional profile sections that the {@code fields} parameter can select. */
  public enum Section {
    ADDRESS,
    GEOLOCATION,
    SCHEDULE,
    SERVICES
  }

  public static final int DEFAULT_LIMIT = 5;
  public static final int MAX_SERVICES = 10;

  /** Half of Earth's circumference: no two points on the surface are farther apart. */
  public static final double MAX_RADIUS_KM = 20_037.5;

  private static final String RESOURCE = "office.nearest";

  public NearestOfficeSearch {
    services = List.copyOf(services);
    sections = Set.copyOf(sections);
  }

  public boolean includes(Section section) {
    return sections.contains(section);
  }

  /**
   * Validates raw query parameters.
   *
   * <p>Numbers arrive as text so that a malformed value is reported as a validation error (400)
   * rather than JAX-RS's 404 for an unconvertible parameter.
   *
   * @param maxLimit the largest {@code limit} a client may request; values below 1 fall back to
   *     {@link #DEFAULT_LIMIT}
   * @throws org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException if
   *     any parameter is missing or invalid
   */
  public static NearestOfficeSearch parse(
      final String latitude,
      final String longitude,
      final String limit,
      final String radiusKm,
      final List<String> services,
      final String openNow,
      final String name,
      final String externalId,
      final String city,
      final String state,
      final String fields,
      final int maxLimit) {
    final List<ApiParameterError> errors = new ArrayList<>();
    final DataValidatorBuilder validator = new DataValidatorBuilder(errors).resource(RESOURCE);

    final Double lat = parseDecimal(validator, "latitude", latitude, true, -90, 90);
    final Double lng = parseDecimal(validator, "longitude", longitude, true, -180, 180);
    final Double radius = parseDecimal(validator, "radiusKm", radiusKm, false, 0, MAX_RADIUS_KM);
    if (radius != null && radius <= 0) {
      // Check the parsed number: the raw text may hold Unicode spaces that Double.parseDouble
      // rejects.
      validator.parameter("radiusKm").value(radius).positiveAmount();
    }

    final int effectiveMaxLimit = maxLimit < 1 ? DEFAULT_LIMIT : maxLimit;
    final int parsedLimit = parseLimit(validator, limit, effectiveMaxLimit);

    final List<String> serviceFilters = parseServices(services);
    validator.parameter("services").value(serviceFilters).notExceedingListLengthOf(MAX_SERVICES);

    final boolean parsedOpenNow = parseBoolean(validator, "openNow", openNow);

    validator.throwValidationErrors();
    return new NearestOfficeSearch(
        lat,
        lng,
        parsedLimit,
        radius,
        serviceFilters,
        parsedOpenNow,
        blankToNull(name),
        blankToNull(externalId),
        blankToNull(city),
        blankToNull(state),
        parseSections(fields));
  }

  private static Double parseDecimal(
      DataValidatorBuilder validator,
      String parameter,
      String raw,
      boolean required,
      double min,
      double max) {
    final String value = blankToNull(raw);
    validator.parameter(parameter).value(value);
    if (value == null) {
      if (required) {
        validator.notNull();
      }
      return null;
    }
    final BigDecimal number;
    try {
      number = new BigDecimal(value);
    } catch (NumberFormatException e) {
      validator.failWithCode("must.be.a.number");
      return null;
    }
    final BigDecimal lower = BigDecimal.valueOf(min);
    final BigDecimal upper = BigDecimal.valueOf(max);
    // Validate the decimal before converting to double, which can round values just
    // outside the allowed range back onto the boundary.
    if (number.compareTo(lower) < 0 || number.compareTo(upper) > 0) {
      validator.failWithCode("amount.is.not.within.min.max.range", lower, upper);
      return null;
    }
    return number.doubleValue();
  }

  private static int parseLimit(DataValidatorBuilder validator, String raw, int maxLimit) {
    final String value = blankToNull(raw);
    if (value == null) {
      return Math.min(DEFAULT_LIMIT, maxLimit);
    }
    validator.parameter("limit").value(value);
    final int number;
    try {
      number = Integer.parseInt(value);
    } catch (NumberFormatException e) {
      validator.failWithCode("must.be.a.whole.number");
      return DEFAULT_LIMIT;
    }
    validator.value(number).inMinMaxRange(1, maxLimit);
    return number;
  }

  private static boolean parseBoolean(
      DataValidatorBuilder validator, String parameter, String raw) {
    final String value = blankToNull(raw);
    if (value == null) {
      return false;
    }
    if ("true".equalsIgnoreCase(value)) {
      return true;
    }
    if (!"false".equalsIgnoreCase(value)) {
      validator.parameter(parameter).value(value).failWithCode("must.be.true.or.false");
    }
    return false;
  }

  private static List<String> parseServices(List<String> raw) {
    if (raw == null) {
      return List.of();
    }
    final Set<String> services = new LinkedHashSet<>();
    for (String value : raw) {
      if (value == null) {
        continue;
      }
      for (String service : value.split(",")) {
        final String trimmed = service.strip();
        if (!trimmed.isEmpty()) {
          services.add(trimmed.toLowerCase(Locale.ROOT));
        }
      }
    }
    return List.copyOf(services);
  }

  private static Set<Section> parseSections(String fields) {
    if (fields == null || fields.isBlank()) {
      return EnumSet.allOf(Section.class);
    }
    final Set<Section> sections = EnumSet.noneOf(Section.class);
    Arrays.stream(fields.split(","))
        .map(field -> field.strip().toUpperCase(Locale.ROOT))
        .forEach(
            field -> {
              for (Section section : Section.values()) {
                if (section.name().equals(field)) {
                  sections.add(section);
                }
              }
            });
    return sections;
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.strip();
  }
}
