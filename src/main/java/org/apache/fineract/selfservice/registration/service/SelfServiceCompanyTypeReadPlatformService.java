/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.registration.service;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.selfservice.registration.data.CompanyTypeData;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Reads the company types (the values of Fineract's "Constitution" code) of the current tenant. */
@Service
@RequiredArgsConstructor
public class SelfServiceCompanyTypeReadPlatformService {

  private static final String CONSTITUTION_CODE_NAME = "Constitution";

  private static final String ACTIVE_VALUES_SQL =
      "SELECT cv.id, cv.code_value, cv.order_position FROM m_code_value cv"
          + " JOIN m_code c ON cv.code_id = c.id"
          + " WHERE c.code_name = ? AND cv.is_active = true"
          + " ORDER BY cv.order_position, cv.code_value";

  private final JdbcTemplate jdbcTemplate;

  public List<CompanyTypeData> retrieveCompanyTypes() {
    return jdbcTemplate.query(
        ACTIVE_VALUES_SQL,
        (rs, rowNum) ->
            new CompanyTypeData(
                rs.getLong("id"), rs.getString("code_value"), rs.getInt("order_position")),
        CONSTITUTION_CODE_NAME);
  }
}
