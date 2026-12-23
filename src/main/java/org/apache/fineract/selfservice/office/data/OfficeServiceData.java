/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.office.data;

/** Immutable data transfer object representing a service offered by an office. */
public final class OfficeServiceData {

  private final Long serviceId;
  private final String serviceName;
  private final String serviceExternalId;
  private final String serviceWorkingHours;

  private final String code;
  private final String name;
  private final String description;
  private final String customerInstructions;
  private final String workingHours;
  private final java.util.List<BranchData.Requirement> requirements;

  public OfficeServiceData(
      final Long serviceId,
      final String serviceName,
      final String serviceExternalId,
      final String serviceWorkingHours,
      BranchData.Service service) {
    name = serviceName;
    workingHours = serviceWorkingHours;
    code = service == null ? null : service.code();
    description = service == null ? null : service.description();
    customerInstructions = service == null ? null : service.customerInstructions();
    requirements = service == null ? java.util.List.of() : service.requirements();
    this.serviceId = serviceId;
    this.serviceName = serviceName;
    this.serviceExternalId = serviceExternalId;
    this.serviceWorkingHours = serviceWorkingHours;
  }

  /**
   * Creates a new instance.
   *
   * @param serviceId the service identifier
   * @param serviceName the human-readable service name
   * @param serviceExternalId the external identifier for the service
   * @param serviceWorkingHours the working hours description
   * @return a new {@code OfficeServiceData}
   */
  public static OfficeServiceData instance(
      final Long serviceId,
      final String serviceName,
      final String serviceExternalId,
      final String serviceWorkingHours) {
    return new OfficeServiceData(
        serviceId, serviceName, serviceExternalId, serviceWorkingHours, null);
  }

  public Long getServiceId() {
    return serviceId;
  }

  public String getServiceName() {
    return serviceName;
  }

  public String getServiceExternalId() {
    return serviceExternalId;
  }

  public String getServiceWorkingHours() {
    return serviceWorkingHours;
  }

  public String getCode() {
    return code;
  }

  public String getName() {
    return name;
  }

  public String getDescription() {
    return description;
  }

  public String getCustomerInstructions() {
    return customerInstructions;
  }

  public String getWorkingHours() {
    return workingHours;
  }

  public java.util.List<BranchData.Requirement> getRequirements() {
    return requirements;
  }
}
