/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class GeoDistanceTest {

  @Test
  void samePoint_isZero() {
    assertEquals(0, GeoDistance.meters(19.4326077, -99.133208, 19.4326077, -99.133208), 1e-9);
  }

  @Test
  void oneDegreeAlongAMeridian_isOneDegreeOfArc() {
    final double expected = GeoDistance.EARTH_RADIUS_METERS * Math.PI / 180;
    assertEquals(expected, GeoDistance.meters(0, 0, 1, 0), 1e-6);
  }

  @Test
  void antipodes_areHalfACircumferenceApart() {
    // Double rounding of the inputs costs about 0.2 m over 20,000 km.
    assertEquals(
        Math.PI * GeoDistance.EARTH_RADIUS_METERS, GeoDistance.meters(10, 20, -10, -160), 1);
  }

  @Test
  void londonToNewYork_matchesPublishedDistance() {
    // Big Ben to the Statue of Liberty: about 5,575 km.
    final double meters = GeoDistance.meters(51.5007, -0.1246, 40.6892, -74.0445);
    assertEquals(5_575_000, meters, 5_575_000 * 0.005);
  }

  @Test
  void acrossTheAntimeridian_isTheShortWay() {
    assertEquals(22_239, GeoDistance.meters(0, 179.9, 0, -179.9), 1);
  }

  @Test
  void boundingBox_containsEveryPointOnTheRadius() {
    final double latitude = 19.4326077;
    final double longitude = -99.133208;
    final double radius = 25_000;
    final GeoDistance.BoundingBox box = GeoDistance.around(latitude, longitude, radius);

    assertTrue(box.hasLongitudeBounds());
    for (int bearing = 0; bearing < 360; bearing += 5) {
      final double[] point = destination(latitude, longitude, radius, bearing);
      assertTrue(point[0] >= box.minLatitude() && point[0] <= box.maxLatitude(), "lat " + bearing);
      assertTrue(
          point[1] >= box.minLongitude() && point[1] <= box.maxLongitude(), "lng " + bearing);
    }
  }

  @Test
  void boundingBox_reachingAPole_dropsLongitudeBounds() {
    final GeoDistance.BoundingBox box = GeoDistance.around(89.9, 10, 50_000);
    assertFalse(box.hasLongitudeBounds());
    assertNull(box.maxLongitude());
    assertEquals(90, box.maxLatitude());
  }

  @Test
  void boundingBox_crossingTheAntimeridian_dropsLongitudeBounds() {
    final GeoDistance.BoundingBox box = GeoDistance.around(0, 179.95, 20_000);
    assertFalse(box.hasLongitudeBounds());
  }

  @Test
  void boundingBox_largerThanAHemisphere_dropsLongitudeBounds() {
    final GeoDistance.BoundingBox box = GeoDistance.around(0, 0, 15_000_000);
    assertFalse(box.hasLongitudeBounds());
    assertEquals(-90, box.minLatitude());
    assertEquals(90, box.maxLatitude());
  }

  /** The point reached from a start point after travelling a distance on a bearing. */
  private static double[] destination(double lat, double lng, double meters, double bearing) {
    final double angular = meters / GeoDistance.EARTH_RADIUS_METERS;
    final double phi1 = Math.toRadians(lat);
    final double lambda1 = Math.toRadians(lng);
    final double theta = Math.toRadians(bearing);
    final double phi2 =
        Math.asin(
            Math.sin(phi1) * Math.cos(angular)
                + Math.cos(phi1) * Math.sin(angular) * Math.cos(theta));
    final double lambda2 =
        lambda1
            + Math.atan2(
                Math.sin(theta) * Math.sin(angular) * Math.cos(phi1),
                Math.cos(angular) - Math.sin(phi1) * Math.sin(phi2));
    return new double[] {Math.toDegrees(phi2), Math.toDegrees(lambda2)};
  }
}
