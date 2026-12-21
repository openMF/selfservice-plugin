/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.api;

import com.google.gson.Gson;
import jakarta.ws.rs.core.CacheControl;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/** JSON answers that must never be cached: they can carry an authorization token (SR-02). */
final class NoStoreResponses {

  private static final Gson GSON = new Gson();
  private static final CacheControl NO_STORE = noStore();

  private NoStoreResponses() {}

  static Response ok(final Object body) {
    return build(Response.Status.OK, body);
  }

  static Response created(final Object body) {
    return build(Response.Status.CREATED, body);
  }

  private static Response build(final Response.Status status, final Object body) {
    return Response.status(status)
        .type(MediaType.APPLICATION_JSON)
        .entity(GSON.toJson(body))
        .cacheControl(NO_STORE)
        .header("Pragma", "no-cache")
        .build();
  }

  private static CacheControl noStore() {
    final CacheControl cacheControl = new CacheControl();
    cacheControl.setNoStore(true);
    cacheControl.setNoCache(true);
    cacheControl.setPrivate(true);
    return cacheControl;
  }
}
