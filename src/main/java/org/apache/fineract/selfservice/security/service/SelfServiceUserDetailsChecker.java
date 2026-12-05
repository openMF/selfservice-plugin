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
package org.apache.fineract.selfservice.security.service;

import org.apache.fineract.selfservice.security.exception.SelfServiceDisabledException;
import org.apache.fineract.selfservice.security.exception.SelfServiceLockedException;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.springframework.security.authentication.AccountExpiredException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsChecker;

public class SelfServiceUserDetailsChecker implements UserDetailsChecker {
  private final UserDetailsChecker delegate;
  private final boolean checkDisabled;
  private final boolean checkAccountStatus;

  public SelfServiceUserDetailsChecker(UserDetailsChecker delegate) {
    this(delegate, false, false);
  }

  public SelfServiceUserDetailsChecker(UserDetailsChecker delegate, boolean checkDisabled) {
    this(delegate, checkDisabled, checkDisabled);
  }

  public SelfServiceUserDetailsChecker(
      UserDetailsChecker delegate, boolean checkDisabled, boolean checkAccountStatus) {
    this.delegate = delegate;
    this.checkDisabled = checkDisabled;
    this.checkAccountStatus = checkAccountStatus;
  }

  @Override
  public void check(UserDetails user) {
    if (delegate != null) {
      try {
        delegate.check(user);
      } catch (LockedException ex) {
        if (checkAccountStatus) {
          if (user instanceof AppSelfServiceUser) {
            throw new SelfServiceLockedException(ex.getMessage(), (AppSelfServiceUser) user);
          }
          throw ex;
        }
      } catch (AccountExpiredException ex) {
        if (checkAccountStatus) {
          throw ex;
        }
      } catch (DisabledException ex) {
        if (checkDisabled) {
          if (user instanceof AppSelfServiceUser) {
            throw new SelfServiceDisabledException(ex.getMessage(), (AppSelfServiceUser) user);
          }
          throw ex;
        }
      }
    }

    if (checkAccountStatus) {
      if (!user.isAccountNonLocked()) {
        if (user instanceof AppSelfServiceUser) {
          throw new SelfServiceLockedException("User account is locked", (AppSelfServiceUser) user);
        }
        throw new LockedException("User account is locked");
      }

      if (!user.isAccountNonExpired()) {
        throw new AccountExpiredException("User account has expired");
      }
    }

    if (checkDisabled && !user.isEnabled()) {
      if (user instanceof AppSelfServiceUser) {
        throw new SelfServiceDisabledException("User is disabled", (AppSelfServiceUser) user);
      }
      throw new DisabledException("User is disabled");
    }
  }
}
