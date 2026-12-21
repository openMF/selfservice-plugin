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
package org.apache.fineract.selfservice.shareaccounts.data;

import com.google.gson.JsonElement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.data.DataValidatorBuilder;
import org.apache.fineract.infrastructure.core.exception.InvalidJsonException;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.portfolio.accounts.constants.ShareAccountApiConstants;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class SelfShareAccountsDataValidator {

  private final FromJsonHelper fromApiJsonHelper;

  @Autowired
  public SelfShareAccountsDataValidator(final FromJsonHelper fromApiJsonHelper) {
    this.fromApiJsonHelper = fromApiJsonHelper;
  }

  public HashMap<String, Object> validateShareAccountApplication(final String json) {
    if (StringUtils.isBlank(json)) {
      throw new InvalidJsonException();
    }

    final List<ApiParameterError> dataValidationErrors = new ArrayList<>();
    final DataValidatorBuilder baseDataValidator =
        new DataValidatorBuilder(dataValidationErrors)
            .resource(ShareAccountApiConstants.shareEntityType);

    final JsonElement element = this.fromApiJsonHelper.parse(json);
    if (element == null || !element.isJsonObject()) {
      throw new InvalidJsonException();
    }

    final String clientId =
        this.fromApiJsonHelper.extractStringNamed(
            ShareAccountApiConstants.clientid_paramname, element);
    baseDataValidator
        .reset()
        .parameter(ShareAccountApiConstants.clientid_paramname)
        .value(clientId)
        .notNull()
        .longGreaterThanZero();

    final String savingsAccountId =
        this.fromApiJsonHelper.extractStringNamed(
            ShareAccountApiConstants.savingsaccountid_paramname, element);
    baseDataValidator
        .reset()
        .parameter(ShareAccountApiConstants.savingsaccountid_paramname)
        .value(savingsAccountId)
        .ignoreIfNull()
        .longGreaterThanZero();

    if (!dataValidationErrors.isEmpty()) {
      throw new PlatformApiDataValidationException(dataValidationErrors);
    }

    HashMap<String, Object> retAttr = new HashMap<>();
    retAttr.put(ShareAccountApiConstants.clientid_paramname, Long.parseLong(clientId));

    if (savingsAccountId != null) {
      retAttr.put(
          ShareAccountApiConstants.savingsaccountid_paramname, Long.parseLong(savingsAccountId));
    }

    return retAttr;
  }
}
