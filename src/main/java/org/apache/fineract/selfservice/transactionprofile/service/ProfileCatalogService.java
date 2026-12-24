/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.service;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileField;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileOption;
import org.apache.fineract.selfservice.transactionprofile.exception.ProfileException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Replaces the catalogues of the profile, whole or not at all. */
@Service
@RequiredArgsConstructor
public class ProfileCatalogService {

  private final ProfileCatalogRepository repository;
  private final TransactionTemplate transactionTemplate;

  /**
   * @return how many options the catalogue has now
   */
  public int replace(final ProfileField field, final List<ProfileOption> options) {
    return transactionTemplate.execute(
        status -> {
          if (field == ProfileField.ECONOMIC_ACTIVITY) {
            final Set<String> sectors =
                repository.load().active(ProfileField.ACTIVITY_SECTOR).stream()
                    .map(ProfileOption::key)
                    .collect(Collectors.toSet());
            options.stream()
                .map(ProfileOption::parentKey)
                .filter(parent -> !sectors.contains(parent))
                .findFirst()
                .ifPresent(
                    parent -> {
                      throw ProfileException.unknownSector(parent);
                    });
          }
          repository.replace(field, options);
          return options.size();
        });
  }
}
