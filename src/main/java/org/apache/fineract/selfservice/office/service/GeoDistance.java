/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.service;

/** Great-circle distance and search-box helpers for coordinates in decimal degrees. */
final class GeoDistance {

  /** Earth's mean radius (IUGG). */
  static final double EARTH_RADIUS_METERS = 6_371_008.8;

  /** Widens the box slightly so rounding never drops an office that is inside the radius. */
  private static final double BOX_MARGIN_DEGREES = 1e-6;

  private GeoDistance() {}

  /** Returns the Haversine distance in meters between two points. */
  static double meters(double lat1, double lon1, double lat2, double lon2) {
    final double phi1 = Math.toRadians(lat1);
    final double phi2 = Math.toRadians(lat2);
    final double halfDeltaPhi = Math.toRadians(lat2 - lat1) / 2;
    final double halfDeltaLambda = Math.toRadians(lon2 - lon1) / 2;
    final double h =
        Math.sin(halfDeltaPhi) * Math.sin(halfDeltaPhi)
            + Math.cos(phi1)
                * Math.cos(phi2)
                * Math.sin(halfDeltaLambda)
                * Math.sin(halfDeltaLambda);
    return 2 * EARTH_RADIUS_METERS * Math.asin(Math.min(1, Math.sqrt(h)));
  }

  /**
   * Returns a latitude/longitude box that contains every point within {@code radiusMeters} of the
   * centre. The longitude bounds are {@code null} when the box would reach a pole or cross the
   * ±180° meridian; callers then filter on latitude only and rely on the exact distance check.
   */
  static BoundingBox around(double latitude, double longitude, double radiusMeters) {
    final double angularRadius = radiusMeters / EARTH_RADIUS_METERS;
    final double deltaLatitude = Math.toDegrees(angularRadius) + BOX_MARGIN_DEGREES;
    final double minLatitude = latitude - deltaLatitude;
    final double maxLatitude = latitude + deltaLatitude;
    if (minLatitude <= -90 || maxLatitude >= 90) {
      return new BoundingBox(Math.max(minLatitude, -90), Math.min(maxLatitude, 90), null, null);
    }

    final double ratio = Math.sin(angularRadius) / Math.cos(Math.toRadians(latitude));
    if (ratio >= 1) {
      return new BoundingBox(minLatitude, maxLatitude, null, null);
    }
    final double deltaLongitude = Math.toDegrees(Math.asin(ratio)) + BOX_MARGIN_DEGREES;
    final double minLongitude = longitude - deltaLongitude;
    final double maxLongitude = longitude + deltaLongitude;
    if (minLongitude < -180 || maxLongitude > 180) {
      return new BoundingBox(minLatitude, maxLatitude, null, null);
    }
    return new BoundingBox(minLatitude, maxLatitude, minLongitude, maxLongitude);
  }

  /** A search box; longitude bounds are both {@code null} or both set. */
  record BoundingBox(
      double minLatitude, double maxLatitude, Double minLongitude, Double maxLongitude) {

    boolean hasLongitudeBounds() {
      return minLongitude != null;
    }
  }
}
