package org.apache.fineract.selfservice.account.service;

import java.util.List;
import java.util.Map;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
import org.apache.fineract.selfservice.account.data.SinpeSubscriptionEditRequest;
import org.apache.fineract.selfservice.account.data.SinpeSubscriptionRequest;

public interface SelfServiceSinpeEnrollmentWritePlatformService {

  CommandProcessingResult requestEnrollment(String mobileNumber);

  CommandProcessingResult confirmEnrollment(String mobileNumber, String otp);

  CommandProcessingResult createSubscription(SinpeSubscriptionRequest request, String otp);

  CommandProcessingResult editSubscription(SinpeSubscriptionEditRequest request, String otp);

  CommandProcessingResult requestDeleteSubscription(String phoneNumber);

  CommandProcessingResult deleteSubscription(String phoneNumber, String otp);

  /** Lists SINPE subscription operations awaiting or undergoing reconciliation. */
  List<Map<String, Object>> retrievePendingSubscriptionOperationsForReconciliation();

  /**
   * Attempts non-mutating gateway verification via {@code GET /phone/{phoneNumber}} and
   * auto-resolves only unambiguous states (e.g., DELETE followed by 404, or CREATE followed by
   * 404). Ambiguous states are kept in {@code PENDING_RECONCILIATION} for explicit staff
   * confirmation.
   */
  CommandProcessingResult verifyAndReconcileSubscriptionOperation(
      String operationReference, Long reconciledBy, String notes);

  /** Reconciles an uncertain SINPE subscription operation from a confirmed gateway outcome. */
  CommandProcessingResult reconcileSubscriptionOperation(
      String operationReference, boolean gatewaySucceeded);

  /**
   * Reconciles an uncertain SINPE subscription operation with staff attribution and audit notes.
   */
  CommandProcessingResult reconcileSubscriptionOperation(
      String operationReference, boolean gatewaySucceeded, Long reconciledBy, String notes);
}
