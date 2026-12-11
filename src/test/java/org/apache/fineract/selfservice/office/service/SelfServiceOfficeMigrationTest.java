/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class SelfServiceOfficeMigrationTest {

  @Test
  void masterChangelogIncludesOfficeServiceColumnAlignmentAfterCreation() throws Exception {
    String masterXml =
        readResource("db/changelog/tenant/module/selfservice/module-changelog-master.xml");
    int createIdx = masterXml.indexOf("019-create-selfservice-office-service-table.xml");
    int alignIdx = masterXml.indexOf("022-align-selfservice-office-service-columns.xml");

    assertTrue(createIdx > 0, "019 migration must be registered");
    assertTrue(alignIdx > createIdx, "022 migration must run after 019 migration");
  }

  @Test
  void alignOfficeServiceColumnsChangesetSetsExpectedColumnTypes() throws Exception {
    String xml =
        readResource(
            "db/changelog/tenant/module/selfservice/parts/022-align-selfservice-office-service-columns.xml");

    assertTrue(xml.contains("id=\"ss-0022-1\""));
    assertTrue(xml.contains("tableName=\"m_selfservice_office_service\""));
    assertTrue(xml.contains("columnName=\"service_name\""));
    assertTrue(xml.contains("newDataType=\"VARCHAR(255)\""));
    assertTrue(xml.contains("columnName=\"working_hours\""));
    assertTrue(xml.contains("newDataType=\"VARCHAR(500)\""));
    assertTrue(xml.contains("addNotNullConstraint"));
    assertEquals(2, xml.split("<modifyDataType").length - 1);
  }

  private String readResource(final String path) throws Exception {
    try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
      assertNotNull(in, "Resource not found: " + path);
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }
}
