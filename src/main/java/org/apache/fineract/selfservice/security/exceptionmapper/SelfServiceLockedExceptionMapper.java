/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.security.exceptionmapper;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.selfservice.security.exception.SelfServiceLockedException;
import org.springframework.stereotype.Component;

/**
 * Maps {@link SelfServiceLockedException} to HTTP 403 with the code {@code error.msg.user.locked},
 * so the client can offer the password recovery instead of a generic error. The exception is only
 * thrown after the password was verified, so the answer does not reveal which users exist.
 */
@Provider
@Component
public class SelfServiceLockedExceptionMapper
    implements ExceptionMapper<SelfServiceLockedException> {

  static final String ERROR_CODE = "error.msg.user.locked";

  @Override
  public Response toResponse(final SelfServiceLockedException exception) {
    final String message = "User account is locked";

    final Map<String, Object> body = new LinkedHashMap<>();
    body.put("developerMessage", message);
    body.put("httpStatusCode", "403");
    body.put("defaultUserMessage", message);
    body.put("userMessageGlobalisationCode", ERROR_CODE);
    body.put("errors", List.of(ApiParameterError.generalError(ERROR_CODE, message)));

    return Response.status(Response.Status.FORBIDDEN)
        .entity(body)
        .type(MediaType.APPLICATION_JSON)
        .build();
  }
}
