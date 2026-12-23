/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.registration.data;

import java.io.Serial;
import java.io.Serializable;
import lombok.Data;

/** A company type an entity can enroll with: {@code id} is sent as {@code constitutionId}. */
@Data
public class CompanyTypeData implements Serializable {

  @Serial private static final long serialVersionUID = 1L;

  private final Long id;
  private final String name;
  private final Integer position;
}
