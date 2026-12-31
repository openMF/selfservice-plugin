/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.security.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DeviceFingerprintUtilTest {

  @ParameterizedTest
  @ValueSource(strings = {",", ",,", " , ", ", 192.0.2.1"})
  void anEmptyFirstForwardedAddressFallsBackToRealIp(String forwarded) {
    HttpServletRequest request = mock(HttpServletRequest.class);
    when(request.getHeader("X-Forwarded-For")).thenReturn(forwarded);
    when(request.getHeader("X-Real-Ip")).thenReturn(" 192.0.2.2 ");

    assertEquals("192.0.2.2", DeviceFingerprintUtil.resolveClientIp(request));
  }

  @Test
  void aValidForwardedAddressStillTakesPrecedence() {
    HttpServletRequest request = mock(HttpServletRequest.class);
    when(request.getHeader("X-Forwarded-For")).thenReturn(" 192.0.2.1, 192.0.2.2");
    when(request.getHeader("X-Real-Ip")).thenReturn("192.0.2.3");

    assertEquals("192.0.2.1", DeviceFingerprintUtil.resolveClientIp(request));
  }

  @Test
  void anEmptyForwardedAddressFallsBackToTheRemoteAddress() {
    HttpServletRequest request = mock(HttpServletRequest.class);
    when(request.getHeader("X-Forwarded-For")).thenReturn(",");
    when(request.getRemoteAddr()).thenReturn("192.0.2.4");

    assertEquals("192.0.2.4", DeviceFingerprintUtil.resolveClientIp(request));
  }

  @Test
  void truncationDoesNotSplitSurrogatePairsInStoredSignalsOrLabels() {
    HttpServletRequest request = mock(HttpServletRequest.class);
    when(request.getHeader("User-Agent")).thenReturn("a".repeat(79) + "😀" + "b".repeat(432));
    when(request.getHeader("Accept-Language")).thenReturn("x".repeat(127) + "😀");

    DeviceFingerprintUtil.DeviceSignals signals = DeviceFingerprintUtil.from(request, null);

    assertEquals("a".repeat(79) + "😀" + "b".repeat(431), signals.userAgent());
    assertEquals("x".repeat(127), signals.acceptLanguage());
    assertEquals("a".repeat(79), signals.deviceLabel());
  }

  @Test
  void storedUserAgentKeepsCompleteCharactersAtTheLimit() {
    HttpServletRequest request = mock(HttpServletRequest.class);
    when(request.getHeader("User-Agent")).thenReturn("a".repeat(511) + "😀");

    assertEquals("a".repeat(511), DeviceFingerprintUtil.from(request, null).userAgent());
  }
}
