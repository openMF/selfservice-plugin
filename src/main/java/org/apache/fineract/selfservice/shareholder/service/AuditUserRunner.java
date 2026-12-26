/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.service;

import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.useradministration.domain.AppUser;
import org.apache.fineract.useradministration.domain.AppUserRepository;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Runs something as the audit user of the enrolment: a shareholder has no platform user, and
 * Fineract needs one to store a document.
 */
@Component
@RequiredArgsConstructor
public class AuditUserRunner {

  private final Environment env;
  private final JdbcTemplate jdbcTemplate;
  private final AppUserRepository appUserRepository;

  public <T> T run(final Supplier<T> action) {
    final String username = env.getProperty("fineract.selfservice.enrollment.audit-user", "mifos");
    final AppUser user =
        jdbcTemplate
            .queryForList("SELECT id FROM m_appuser WHERE username = ?", Long.class, username)
            .stream()
            .findFirst()
            .flatMap(appUserRepository::findById)
            .orElseThrow(
                () -> new IllegalStateException("The enrolment audit user does not exist"));
    final SecurityContext previous = SecurityContextHolder.getContext();
    final SecurityContext context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(
        new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
    SecurityContextHolder.setContext(context);
    try {
      return action.get();
    } finally {
      SecurityContextHolder.setContext(previous);
    }
  }
}
