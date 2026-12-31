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

import java.util.Locale;

/**
 * Masks profile values so the caller can recognise them without the response leaking them.
 *
 * <ul>
 *   <li>Name: the first two letters of each word ({@code JUAN PEREZ} → {@code JU** PE***}); words
 *       of one or two letters keep only the first letter.
 *   <li>Email: first two letters of the local part and the first letter of the domain, keeping the
 *       top-level domain ({@code juan.perez@gmail.com} → {@code ju***@g***.com}).
 *   <li>Mobile: only the last four digits ({@code ******1234}).
 * </ul>
 */
public final class ExistingClientMasker {

  private static final char MASK = '*';

  private ExistingClientMasker() {}

  public static String maskName(String name) {
    if (name == null || name.isBlank()) {
      return "";
    }
    String[] words = name.trim().toUpperCase(Locale.ROOT).split("\\s+");
    StringBuilder out = new StringBuilder();
    for (String word : words) {
      if (out.length() > 0) {
        out.append(' ');
      }
      int length = word.codePointCount(0, word.length());
      int keep = length > 2 ? 2 : 1;
      out.append(word, 0, word.offsetByCodePoints(0, keep));
      out.append(String.valueOf(MASK).repeat(Math.max(length - keep, 1)));
    }
    return out.toString();
  }

  public static String maskEmail(String email) {
    if (email == null || email.isBlank()) {
      return null;
    }
    String value = email.trim().toLowerCase(Locale.ROOT);
    int at = value.indexOf('@');
    if (at <= 0 || at == value.length() - 1) {
      return "***";
    }
    String local = value.substring(0, at);
    String domain = value.substring(at + 1);
    int keep = local.codePointCount(0, local.length()) > 2 ? 2 : 1;
    String head = local.substring(0, local.offsetByCodePoints(0, keep));
    int dot = domain.lastIndexOf('.');
    String tld = dot > 0 ? domain.substring(dot) : "";
    String domainHead = domain.substring(0, domain.offsetByCodePoints(0, 1));
    return head + "***@" + domainHead + "***" + tld;
  }

  public static String maskMobile(String mobile) {
    String digits = digitsOnly(mobile);
    if (digits.isEmpty()) {
      return null;
    }
    if (digits.length() <= 4) {
      return String.valueOf(MASK).repeat(digits.length());
    }
    return "******" + digits.substring(digits.length() - 4);
  }

  /** The national 10-digit number used as login name, or {@code null} when there is none. */
  public static String usernameFromMobile(String mobile) {
    String digits = digitsOnly(mobile);
    if (digits.length() < 10) {
      return null;
    }
    return digits.substring(digits.length() - 10);
  }

  static String digitsOnly(String value) {
    return value == null ? "" : value.replaceAll("\\D", "");
  }
}
