/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.security.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Collections;
import org.apache.fineract.selfservice.registration.SelfServiceApiConstants;
import org.apache.fineract.selfservice.security.domain.PlatformSelfServiceUserRepository;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.service.SelfServiceRoleReadPlatformService;
import org.apache.fineract.useradministration.data.RoleData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

@ExtendWith(MockitoExtension.class)
class TenantAwareJpaPlatformSelfServiceUserDetailsServiceTest {

  @Mock private PlatformSelfServiceUserRepository platformUserRepository;
  @Mock private SelfServiceRoleReadPlatformService roleReadPlatformService;

  @InjectMocks private TenantAwareJpaPlatformSelfServiceUserDetailsService service;

  private AppSelfServiceUser activeUser;

  @BeforeEach
  void setUp() {
    activeUser = mock(AppSelfServiceUser.class);
  }

  @Test
  void loadUserByUsername_throwsWhenSelfServiceRoleMissingOrDisabled() {
    when(platformUserRepository.findByUsernameAndDeleted("roberto@gmail.com", false))
        .thenReturn(activeUser);
    // Present but not flagged as self-service or without an enabled self-service role
    when(activeUser.isSelfServiceUser()).thenReturn(false);

    assertThatThrownBy(() -> service.loadUserByUsername("roberto@gmail.com"))
        .isInstanceOf(UsernameNotFoundException.class);
  }

  @Test
  void loadUserByUsername_throwsUsernameNotFoundException_whenUserNotFound() {
    when(platformUserRepository.findByUsernameAndDeleted("unknown@test.com", false))
        .thenReturn(null);

    assertThatThrownBy(() -> service.loadUserByUsername("unknown@test.com"))
        .isInstanceOf(UsernameNotFoundException.class)
        .hasMessageContaining("unknown@test.com");
  }

  @Test
  void loadUserByUsername_throwsUsernameNotFoundException_whenUserIsDeleted() {
    // deleted=false means we only look for non-deleted users.
    // A deleted user won't match these criteria, so the repository returns null.
    when(platformUserRepository.findByUsernameAndDeleted("deleted@test.com", false))
        .thenReturn(null);

    assertThatThrownBy(() -> service.loadUserByUsername("deleted@test.com"))
        .isInstanceOf(UsernameNotFoundException.class);
  }

  @Test
  void loadUserByUsername_returnsUser_whenUserIsDisabled() {
    when(platformUserRepository.findByUsernameAndDeleted("disabled@test.com", false))
        .thenReturn(activeUser);
    when(activeUser.isSelfServiceUser()).thenReturn(true);
    RoleData role = mock(RoleData.class);
    when(role.getName()).thenReturn(SelfServiceApiConstants.SELF_SERVICE_USER_ROLE);
    when(roleReadPlatformService.retrieveAppUserRoles(any()))
        .thenReturn(Collections.singletonList(role));

    UserDetails result = service.loadUserByUsername("disabled@test.com");
    assertThat(result).isNotNull();
  }
}
