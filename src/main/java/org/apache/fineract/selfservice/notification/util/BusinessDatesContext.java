/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.notification.util;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import org.apache.fineract.infrastructure.businessdate.domain.BusinessDateType;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;

/**
 * Binary-compatible access to the business dates held in {@link ThreadLocalContextUtil}.
 *
 * <p>Fineract changed the signatures of {@code getBusinessDates()} (return type {@code HashMap} to
 * {@code Map}) and {@code setBusinessDates(..)} (parameter {@code HashMap} to {@code Map}). The JVM
 * links methods by their exact descriptor, so a plugin compiled against one Fineract build fails
 * with {@link NoSuchMethodError} on the other. This helper resolves both methods by name at class
 * load time, so the same plugin jar works with either Fineract version.
 */
public final class BusinessDatesContext {

  private static final Method GET_BUSINESS_DATES = findMethod("getBusinessDates", 0);
  private static final Method SET_BUSINESS_DATES = findMethod("setBusinessDates", 1);

  private BusinessDatesContext() {}

  /**
   * Returns a copy of the business dates bound to the current thread, or {@code null} when none
   * are set (Fineract asserts non-null and throws {@link IllegalArgumentException} in that case).
   */
  public static HashMap<BusinessDateType, LocalDate> snapshot() {
    try {
      Map<BusinessDateType, LocalDate> dates = get();
      return dates == null ? null : new HashMap<>(dates);
    } catch (IllegalArgumentException | IllegalStateException ex) {
      return null;
    }
  }

  /**
   * Same as {@code ThreadLocalContextUtil.getBusinessDates()}; propagates the original exception
   * (e.g. {@link IllegalArgumentException} when no dates are bound to the thread).
   */
  @SuppressWarnings("unchecked")
  public static Map<BusinessDateType, LocalDate> get() {
    return (Map<BusinessDateType, LocalDate>) invoke(GET_BUSINESS_DATES);
  }

  /**
   * Same as {@code ThreadLocalContextUtil.setBusinessDates(..)}. A {@link HashMap} copy is passed
   * so that it satisfies both the old ({@code HashMap}) and new ({@code Map}) parameter type.
   */
  public static void set(Map<BusinessDateType, LocalDate> dates) {
    invoke(SET_BUSINESS_DATES, dates == null ? null : new HashMap<>(dates));
  }

  private static Object invoke(Method method, Object... args) {
    try {
      return method.invoke(null, args);
    } catch (InvocationTargetException ex) {
      Throwable cause = ex.getCause();
      if (cause instanceof RuntimeException runtimeException) {
        throw runtimeException;
      }
      if (cause instanceof Error error) {
        throw error;
      }
      throw new IllegalStateException(cause);
    } catch (IllegalAccessException ex) {
      throw new IllegalStateException(
          "Cannot access ThreadLocalContextUtil." + method.getName(), ex);
    }
  }

  private static Method findMethod(String name, int parameterCount) {
    for (Method method : ThreadLocalContextUtil.class.getMethods()) {
      if (method.getName().equals(name) && method.getParameterCount() == parameterCount) {
        return method;
      }
    }
    throw new IllegalStateException(
        "ThreadLocalContextUtil." + name + " with " + parameterCount + " parameter(s) not found");
  }
}
