/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class EnvironmentPepperSourceTest {

  private final Map<String, String> env = new HashMap<>();
  private final EnvironmentPepperSource source = new EnvironmentPepperSource(env::get);

  @Test
  void versionDefaultsToOne() {
    assertEquals(1, source.currentVersion());
    env.put(EnvironmentPepperSource.VERSION_KEY, "not-a-number");
    assertEquals(1, source.currentVersion());
    env.put(EnvironmentPepperSource.VERSION_KEY, " 3 ");
    assertEquals(3, source.currentVersion());
  }

  @Test
  void pepperMustBeLongEnough() {
    env.put(EnvironmentPepperSource.PEPPER_KEY_PREFIX + "1", "too-short");
    assertFalse(source.pepper(1).isPresent());
    final String good = "p".repeat(EnvironmentPepperSource.MIN_LENGTH);
    env.put(EnvironmentPepperSource.PEPPER_KEY_PREFIX + "1", good);
    assertTrue(source.pepper(1).isPresent());
    assertEquals(good, new String(source.pepper(1).get(), StandardCharsets.UTF_8));
    assertFalse(source.pepper(2).isPresent());
  }

  @Test
  void toStringRevealsNoPepper() {
    env.put(EnvironmentPepperSource.PEPPER_KEY_PREFIX + "1", "SECRET-" + "x".repeat(40));
    assertFalse(source.toString().contains("SECRET"));
  }
}
