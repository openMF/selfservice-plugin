/**
 * Licensed to the Apache Software Foundation (ASF) under one or more contributor license
 * agreements. See the NOTICE file distributed with this work for additional information regarding
 * copyright ownership. The ASF licenses this file to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance with the License. You may obtain a
 * copy of the License at
 *
 * <p>http://www.apache.org/licenses/LICENSE-2.0
 *
 * <p>Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either
 * express or implied. See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.fineract.selfservice.registration.existingclient;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.springframework.stereotype.Component;

/**
 * Maps {@link ExistingClientOnboardingException} to the Fineract error body plus its extras ({@code
 * attemptsRemaining}, {@code retryAfterSeconds}). 429 answers carry {@code Retry-After}.
 */
@Provider
@Component
public class ExistingClientOnboardingExceptionMapper
    implements ExceptionMapper<ExistingClientOnboardingException> {

  @Override
  public Response toResponse(final ExistingClientOnboardingException exception) {
    final ApiParameterError error =
        ApiParameterError.generalError(exception.getErrorCode(), exception.getMessage());

    final Map<String, Object> body = new LinkedHashMap<>();
    body.put("developerMessage", exception.getMessage());
    body.put("httpStatusCode", String.valueOf(exception.getHttpStatus()));
    body.put("defaultUserMessage", exception.getMessage());
    body.put("userMessageGlobalisationCode", exception.getErrorCode());
    body.put("errors", List.of(error));
    body.putAll(exception.getDetails());

    final Response.ResponseBuilder builder =
        Response.status(exception.getHttpStatus()).entity(body).type(MediaType.APPLICATION_JSON);
    final Object retryAfter = exception.getDetails().get("retryAfterSeconds");
    if (retryAfter != null) {
      builder.header("Retry-After", String.valueOf(retryAfter));
    }
    return builder.build();
  }
}
