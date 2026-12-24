/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.stepup.domain;

import java.util.List;

/**
 * Sensitive operations that can be protected by step-up authentication.
 *
 * <p>Each action declares the ordered request fields that are bound into the payload hash. The same
 * field set is used when a client asks for a challenge and when the protected endpoint validates
 * the grant, so an OTP approved for one payload can never authorise another one.
 */
public enum StepUpAction {
  /** Third-party transfer: {@code POST /v1/self/accounttransfers?type=tpt}. */
  TPT_TRANSFER(
      List.of(
          PayloadField.required("fromAccountId", FieldKind.ID),
          PayloadField.required("fromAccountType", FieldKind.ID),
          PayloadField.required("toAccountId", FieldKind.ID),
          PayloadField.required("toAccountType", FieldKind.ID),
          PayloadField.required("transferAmount", FieldKind.AMOUNT))),
  /** Transfer between own accounts: {@code POST /v1/self/accounttransfers}. */
  OWN_TRANSFER(
      List.of(
          PayloadField.required("fromAccountId", FieldKind.ID),
          PayloadField.required("fromAccountType", FieldKind.ID),
          PayloadField.required("toAccountId", FieldKind.ID),
          PayloadField.required("toAccountType", FieldKind.ID),
          PayloadField.required("transferAmount", FieldKind.AMOUNT))),
  /** Transfer confirmation: {@code POST /v1/self/accounttransfers/confirm}. */
  CONFIRM_TRANSFER(
      List.of(
          PayloadField.required("fromAccount", FieldKind.TEXT),
          PayloadField.optional("fromAccountType", FieldKind.ID),
          PayloadField.optional("toAccount", FieldKind.TEXT),
          PayloadField.optional("toAccountType", FieldKind.ID),
          PayloadField.optional("toPhoneNumber", FieldKind.TEXT),
          PayloadField.required("transferType", FieldKind.UPPER_TEXT),
          PayloadField.optional("currencyCode", FieldKind.UPPER_TEXT),
          PayloadField.required("transferAmount", FieldKind.AMOUNT))),
  /** Password change: {@code PUT /v1/self/user}. Bound to the action only (never the password). */
  CHANGE_PASSWORD(List.of()),
  /**
   * Pairing, re-issuing the recovery codes of, or removing the authenticator app: {@code POST
   * /v1/self/stepup/totp/enrollment/confirm}, {@code POST .../recovery-codes}, {@code DELETE
   * /v1/self/stepup/totp}. Bound to the action only.
   */
  MANAGE_AUTHENTICATOR(List.of()),
  /**
   * Second signature on a held ENTITY transfer: {@code POST
   * /v1/self/accounttransfers/approvals/{approvalId}?command=approve}. Bound to the approval, so an
   * OTP verified for one held transfer can never approve another.
   */
  APPROVE_SECOND_SIGNATURE(List.of(PayloadField.required("approvalId", FieldKind.ID))),
  /**
   * Enrolling or changing the transaction PIN: {@code POST /v1/self/transaction-pin/enroll} and
   * {@code POST /v1/self/transaction-pin/change}. Always verified over SMS, e-mail or the
   * authenticator app (never with the PIN itself). Bound to the action only.
   */
  MANAGE_TRANSACTION_PIN(List.of()),
  /**
   * Recovering a forgotten transaction PIN: {@code POST /v1/self/transaction-pin/reset/confirm}.
   * Always verified over SMS, e-mail or the authenticator app. Bound to the action only.
   */
  RESET_TRANSACTION_PIN(List.of()),
  /**
   * Adding a third-party transfer beneficiary: {@code POST /v1/self/beneficiaries/tpt}. Bound to
   * every destination field the request can carry, so an authorization for one beneficiary can
   * never create another. {@code transferLimit} is its amount.
   */
  ADD_BENEFICIARY(beneficiaryFields()),
  /**
   * Changing a beneficiary (name or transfer limit): {@code PUT /v1/self/beneficiaries/tpt/{id}}.
   * Bound to the beneficiary and the new values. {@code transferLimit} is its amount.
   */
  UPDATE_BENEFICIARY(
      List.of(
          PayloadField.required("beneficiaryId", FieldKind.ID),
          PayloadField.optional("name", FieldKind.TEXT),
          PayloadField.optional("transferLimit", FieldKind.AMOUNT))),
  /** Removing a beneficiary: {@code DELETE /v1/self/beneficiaries/tpt/{id}}. */
  DELETE_BENEFICIARY(List.of(PayloadField.required("beneficiaryId", FieldKind.ID))),
  /**
   * Sending a remittance abroad: {@code POST /v1/self/remittance/confirm}. Bound to the account it
   * is paid from, the amount and everything that decides who receives it and how. {@code amount} is
   * its amount.
   */
  SEND_REMITTANCE(remittanceFields()),
  /**
   * Updating the transaction profile: {@code PUT /v1/self/transaction-profile}. Bound to every
   * declared value, so what the person confirmed is what is stored.
   */
  UPDATE_TRANSACTION_PROFILE(
      List.of(
          PayloadField.required("accountReasons", FieldKind.TEXT),
          PayloadField.required("incomeAmount", FieldKind.AMOUNT),
          PayloadField.required("incomePeriod", FieldKind.TEXT),
          PayloadField.required("sourceOfFunds", FieldKind.TEXT),
          PayloadField.required("monthlyExpenses", FieldKind.AMOUNT),
          PayloadField.required("depositCount", FieldKind.TEXT),
          PayloadField.required("depositAmount", FieldKind.TEXT),
          PayloadField.required("withdrawalCount", FieldKind.TEXT),
          PayloadField.required("withdrawalAmount", FieldKind.TEXT),
          PayloadField.required("depositMethods", FieldKind.TEXT),
          PayloadField.required("withdrawalMethods", FieldKind.TEXT),
          PayloadField.required("internationalTransfers", FieldKind.TEXT),
          PayloadField.optional("occupation", FieldKind.TEXT),
          PayloadField.optional("activitySector", FieldKind.TEXT),
          PayloadField.optional("economicActivity", FieldKind.TEXT)));

  /** Every field of the beneficiary create request except the locale. */
  private static List<PayloadField> beneficiaryFields() {
    final List<PayloadField> fields = new java.util.ArrayList<>();
    for (final String name :
        List.of(
            "name",
            "officeName",
            "accountNumber",
            "accountType",
            "destinationIban",
            "phoneNumber",
            "holder",
            "holderId",
            "holderIdType",
            "destinationCustomerName",
            "destinationCustomerId",
            "destinationIdType",
            "currencyCode",
            "entityCode",
            "entityName",
            "paymentType",
            "currency")) {
      fields.add(PayloadField.optional(name, FieldKind.TEXT));
    }
    fields.add(PayloadField.optional("transferLimit", FieldKind.AMOUNT));
    return List.copyOf(fields);
  }

  /** The fields of a remittance confirmation that decide what is sent, from where and to whom. */
  private static List<PayloadField> remittanceFields() {
    final List<PayloadField> fields = new java.util.ArrayList<>();
    fields.add(PayloadField.optional("savingsAccountId", FieldKind.ID));
    fields.add(PayloadField.optional("amount", FieldKind.AMOUNT));
    fields.add(PayloadField.optional("currency", FieldKind.UPPER_TEXT));
    for (final String name :
        List.of(
            "vendor",
            "operationType",
            "quoteId",
            "countryFrom",
            "countryTo",
            "deliveryMethod",
            "productId",
            "amountType",
            "recipientFirstName",
            "recipientMiddleName",
            "recipientLastName",
            "recipientDocumentType",
            "recipientDocumentNumber",
            "recipientPhone",
            "recipientEmail",
            "recipientCountry",
            "recipientState",
            "recipientCity",
            "recipientAddress",
            "recipientZipCode",
            "bankAccountNo",
            "bankRoutingCode",
            "bankId",
            "payoutPartnerId",
            "payoutLocationId")) {
      fields.add(PayloadField.optional(name, FieldKind.TEXT));
    }
    return List.copyOf(fields);
  }

  /** The payload field that holds the amount of the operation (for the additional factor). */
  public String amountField() {
    return switch (this) {
      case ADD_BENEFICIARY, UPDATE_BENEFICIARY -> "transferLimit";
      case SEND_REMITTANCE -> "amount";
      default -> "transferAmount";
    };
  }

  /**
   * {@code true} for the actions that send money, whose amounts add up to the daily total. A
   * beneficiary's transfer limit is an amount too, but setting it moves nothing.
   */
  public boolean movesMoney() {
    return switch (this) {
      case TPT_TRANSFER,
          OWN_TRANSFER,
          CONFIRM_TRANSFER,
          APPROVE_SECOND_SIGNATURE,
          SEND_REMITTANCE ->
          true;
      default -> false;
    };
  }

  /**
   * {@code true} for the actions that manage the PIN itself; they can never be authorised by it.
   */
  public boolean managesTransactionPin() {
    return this == MANAGE_TRANSACTION_PIN || this == RESET_TRANSACTION_PIN;
  }

  /** How a payload field is normalised before hashing. */
  public enum FieldKind {
    /** Free text; all whitespace removed. */
    TEXT,
    /** Free text; all whitespace removed and upper-cased. */
    UPPER_TEXT,
    /** Integer identifier; compared numerically. */
    ID,
    /** Monetary amount; compared numerically ignoring scale. */
    AMOUNT
  }

  /** One field of the canonical payload. */
  public record PayloadField(String name, FieldKind kind, boolean isRequired) {
    static PayloadField required(String name, FieldKind kind) {
      return new PayloadField(name, kind, true);
    }

    static PayloadField optional(String name, FieldKind kind) {
      return new PayloadField(name, kind, false);
    }
  }

  private final List<PayloadField> payloadFields;

  StepUpAction(List<PayloadField> payloadFields) {
    this.payloadFields = payloadFields;
  }

  /** Ordered fields bound into the payload hash (empty when only the action is bound). */
  public List<PayloadField> getPayloadFields() {
    return payloadFields;
  }
}
