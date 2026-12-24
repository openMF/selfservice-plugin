/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.security.exceptionmapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

import jakarta.ws.rs.core.Response;
import java.util.Map;
import org.apache.fineract.selfservice.security.exception.SelfServiceLockedException;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.junit.jupiter.api.Test;

class SelfServiceLockedExceptionMapperTest {

  @Test
  void toResponse_answers403WithTheLockedCode() {
    SelfServiceLockedException exception =
        new SelfServiceLockedException("locked", mock(AppSelfServiceUser.class));

    try (Response response = new SelfServiceLockedExceptionMapper().toResponse(exception)) {
      assertEquals(403, response.getStatus());
      Map<?, ?> body = (Map<?, ?>) response.getEntity();
      assertEquals("error.msg.user.locked", body.get("userMessageGlobalisationCode"));
      assertEquals("403", body.get("httpStatusCode"));
    }
  }
}
