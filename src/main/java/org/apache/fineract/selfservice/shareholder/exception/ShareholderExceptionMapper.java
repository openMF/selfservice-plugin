/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.exception;

import com.google.gson.Gson;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/** {@code {code, message, fields}}, the errors the online banking already reads. */
@Provider
@Component
public class ShareholderExceptionMapper implements ExceptionMapper<ShareholderException> {

  private static final Gson GSON = new Gson();

  @Override
  public Response toResponse(final ShareholderException exception) {
    final Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", exception.getCode());
    body.put("message", exception.getMessage());
    body.put("fields", exception.getFields());
    return Response.status(exception.getStatus())
        .entity(GSON.toJson(body))
        .type(MediaType.APPLICATION_JSON)
        .build();
  }
}
