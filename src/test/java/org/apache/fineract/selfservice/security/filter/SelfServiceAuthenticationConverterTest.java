/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.security.filter;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.springframework.mock.web.MockHttpServletRequest;

@ResourceLock(Resources.LOCALE)
class SelfServiceAuthenticationConverterTest {

  @Test
  void acceptsBasicSchemeRegardlessOfDefaultLocale() {
    Locale original = Locale.getDefault();
    try {
      Locale.setDefault(Locale.forLanguageTag("tr-TR"));
      String credentials =
          Base64.getEncoder().encodeToString("user:password".getBytes(StandardCharsets.UTF_8));
      for (String scheme : new String[] {"Basic", "BASIC", "bAsIc"}) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", scheme + " " + credentials);
        var authentication = new SelfServiceAuthenticationConverter().convert(request);
        assertThat(authentication).isNotNull();
        assertThat(authentication.getName()).isEqualTo("user");
        assertThat(authentication.getCredentials()).isEqualTo("password");
      }
    } finally {
      Locale.setDefault(original);
    }
  }
}
