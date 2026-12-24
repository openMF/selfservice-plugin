/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.dualapproval.service;

import com.google.gson.reflect.TypeToken;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.api.JsonCommand;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResultBuilder;
import org.apache.fineract.infrastructure.core.data.DataValidatorBuilder;
import org.apache.fineract.infrastructure.core.exception.InvalidJsonException;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.exception.ResourceNotFoundException;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.portfolio.client.domain.ClientRepositoryWrapper;
import org.apache.fineract.portfolio.client.domain.LegalForm;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Staff management of the dual approval set-up of an ENTITY client (MX-504): who may sign ({@code
 * m_selfservice_entity_signatory}) and from what amount per currency a transfer needs a second
 * signature ({@code m_selfservice_client_approval_threshold}). Both tables come from 087 and are
 * read by the transfer confirm flow of MX-489. Staff only reach clients of their own office and the
 * offices below it, and can only add or restore self-service users from those offices.
 */
@Service
@RequiredArgsConstructor
public class DualApprovalSettingsService {

  /** Largest amount and finest fraction that {@code DECIMAL(19,6)} holds. */
  private static final BigDecimal AMOUNT_LIMIT = BigDecimal.TEN.pow(13);

  private static final int AMOUNT_SCALE = 6;

  private final JdbcTemplate jdbcTemplate;
  private final ClientRepositoryWrapper clientRepositoryWrapper;
  private final PlatformSecurityContext context;
  private final FromJsonHelper fromJsonHelper;

  @Transactional(readOnly = true)
  public List<Map<String, Object>> retrieveSignatories(Long clientId) {
    requireEntityClient(clientId);
    return jdbcTemplate.queryForList(
        "SELECT s.id, s.client_id AS \"clientId\", s.appuser_id AS \"appUserId\", u.username,"
            + " s.is_active AS \"active\", s.created_at AS \"createdAt\""
            + " FROM m_selfservice_entity_signatory s"
            + " JOIN m_appselfservice_user u ON u.id = s.appuser_id"
            + " WHERE s.client_id = ? ORDER BY s.id",
        clientId);
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> retrieveThresholds(Long clientId) {
    requireEntityClient(clientId);
    return jdbcTemplate.queryForList(
        "SELECT id, client_id AS \"clientId\", currency_code AS \"currencyCode\","
            + " threshold_amount AS \"amount\""
            + " FROM m_selfservice_client_approval_threshold WHERE client_id = ? ORDER BY id",
        clientId);
  }

  /** Body {@code {"appUserId": 12}}: an enabled self-service user in the staff member's offices. */
  @Transactional
  public CommandProcessingResult createSignatory(JsonCommand command) {
    Long clientId = command.getClientId();
    Client client = requireEntityClient(clientId);
    requireOnly(command, "appUserId");
    // longValueOfParameterNamed throws NumberFormatException, a 500, on a value like "abc"
    String value = command.stringValueOfParameterNamed("appUserId");
    validate(
        "signatory",
        "appUserId",
        value,
        v -> v.notBlank().matchesRegularExpression("[1-9][0-9]{0,17}"));
    Long appUserId = Long.valueOf(value);

    requireReachableUser(appUserId);
    if (count(
            "SELECT COUNT(*) FROM m_selfservice_entity_signatory"
                + " WHERE client_id = ? AND appuser_id = ?",
            clientId,
            appUserId)
        > 0) {
      throw alreadySignatory();
    }

    try {
      jdbcTemplate.update(
          "INSERT INTO m_selfservice_entity_signatory"
              + " (client_id, appuser_id, is_active, created_at)"
              + " VALUES (?, ?, ?, CURRENT_TIMESTAMP)",
          clientId,
          appUserId,
          true);
    } catch (DuplicateKeyException e) {
      // another request added the same user after the check above
      throw alreadySignatory();
    }
    Long id =
        jdbcTemplate.queryForObject(
            "SELECT id FROM m_selfservice_entity_signatory WHERE client_id = ? AND appuser_id = ?",
            Long.class,
            clientId,
            appUserId);
    return result(command, client, id, Map.of("appUserId", appUserId, "active", true));
  }

  /**
   * Body {@code {"active": false}} revokes a signatory, {@code true} restores them. Rows are never
   * deleted, so the history of who could sign stays. The result reports {@code
   * pendingApprovalsWithoutApprover}: held transfers that no active signatory other than their
   * initiator can now decide. They stay PENDING (held transfers do not expire) until a signatory is
   * added or restored.
   */
  @Transactional
  public CommandProcessingResult updateSignatory(JsonCommand command) {
    Long clientId = command.getClientId();
    Client client = requireEntityClient(clientId);
    requireOnly(command, "active");
    // booleanObjectValueOfParameterNamed reads "yes" or 1 as false, which would revoke
    String value = command.stringValueOfParameterNamed("active");
    validate(
        "signatory", "active", value, v -> v.notBlank().isOneOfTheseStringValues("true", "false"));
    boolean active = Boolean.parseBoolean(value);
    if (active) {
      // Restoring gives signing authority again, so it needs the same check as adding
      List<Long> users =
          jdbcTemplate.queryForList(
              "SELECT appuser_id FROM m_selfservice_entity_signatory"
                  + " WHERE id = ? AND client_id = ?",
              Long.class,
              command.entityId(),
              clientId);
      if (users.isEmpty()) {
        throw notFound("signatory", command.entityId(), clientId);
      }
      requireReachableUser(users.get(0));
    }

    // Changes to one client's signatories take turns, or two revokes would each still count the
    // signer the other one is removing
    jdbcTemplate.queryForList(
        "SELECT id FROM m_selfservice_entity_signatory WHERE client_id = ? ORDER BY id FOR UPDATE",
        Long.class,
        clientId);
    int updated =
        jdbcTemplate.update(
            "UPDATE m_selfservice_entity_signatory SET is_active = ?"
                + " WHERE id = ? AND client_id = ?",
            active,
            command.entityId(),
            clientId);
    if (updated == 0) {
      throw notFound("signatory", command.entityId(), clientId);
    }

    Map<String, Object> changes = new LinkedHashMap<>();
    changes.put("active", active);
    changes.put("pendingApprovalsWithoutApprover", pendingWithoutApprover(clientId));
    return result(command, client, command.entityId(), changes);
  }

  /**
   * The signatories of the client who can decide a held transfer: active, an enabled user, and
   * holding the permission the approve and reject endpoints need. Their rows stay locked until the
   * caller's transaction ends, so a revoke and a transfer being held see each other.
   */
  public List<Long> lockSigners(Long clientId) {
    return jdbcTemplate
        .queryForList(
            "SELECT appuser_id FROM m_selfservice_entity_signatory"
                + " WHERE client_id = ? AND is_active = ? ORDER BY id FOR UPDATE",
            Long.class,
            clientId,
            true)
        .stream()
        .filter(this::mayDecide)
        .toList();
  }

  private boolean mayDecide(Long appUserId) {
    return count(
            "SELECT COUNT(*) FROM m_appselfservice_user u"
                + " JOIN m_appselfservice_user_role ur ON ur.appuser_id = u.id"
                + " JOIN m_role_permission rp ON rp.role_id = ur.role_id"
                + " JOIN m_permission p ON p.id = rp.permission_id"
                + " WHERE u.id = ? AND u.enabled = ? AND u.is_deleted = ?"
                // The codes AppSelfServiceUser.validateHasCreatePermission accepts on a decision
                + " AND p.code IN ('ALL_FUNCTIONS', 'ALL_FUNCTIONS_READ',"
                + " 'CREATE_ACCOUNTTRANSFER')",
            appUserId,
            true,
            false)
        > 0;
  }

  /** Counts held transfers that no signatory other than their initiator can decide. */
  private long pendingWithoutApprover(Long clientId) {
    List<Long> signers = lockSigners(clientId);
    // A locking read: MariaDB would otherwise miss a transfer committed while we waited above
    return jdbcTemplate
        .queryForList(
            "SELECT requested_by FROM m_selfservice_transfer_approval"
                + " WHERE client_id = ? AND status = 'PENDING' FOR UPDATE",
            Long.class,
            clientId)
        .stream()
        .filter(initiator -> signers.stream().allMatch(initiator::equals))
        .count();
  }

  /**
   * Body {@code {"currencyCode": "USD", "amount": 1000}}. The currency must be one the organisation
   * uses; one threshold per client and currency.
   */
  @Transactional
  public CommandProcessingResult createThreshold(JsonCommand command) {
    Long clientId = command.getClientId();
    Client client = requireEntityClient(clientId);
    requireOnly(command, "currencyCode", "amount", "locale");
    String currencyCode = command.stringValueOfParameterNamed("currencyCode");
    BigDecimal amount = command.bigDecimalValueOfParameterNamed("amount");
    validate("threshold", "currencyCode", currencyCode, DataValidatorBuilder::notBlank);
    validateAmount(amount);

    if (count("SELECT COUNT(*) FROM m_organisation_currency WHERE code = ?", currencyCode) == 0) {
      throw fail(
          "threshold",
          "currencyCode",
          "not.organisation.currency",
          "Currency " + currencyCode + " is not configured for the organisation");
    }
    if (count(
            "SELECT COUNT(*) FROM m_selfservice_client_approval_threshold"
                + " WHERE client_id = ? AND currency_code = ?",
            clientId,
            currencyCode)
        > 0) {
      throw thresholdExists(currencyCode);
    }

    try {
      jdbcTemplate.update(
          "INSERT INTO m_selfservice_client_approval_threshold"
              + " (client_id, currency_code, threshold_amount) VALUES (?, ?, ?)",
          clientId,
          currencyCode,
          amount);
    } catch (DuplicateKeyException e) {
      throw thresholdExists(currencyCode);
    }
    Long id =
        jdbcTemplate.queryForObject(
            "SELECT id FROM m_selfservice_client_approval_threshold"
                + " WHERE client_id = ? AND currency_code = ?",
            Long.class,
            clientId,
            currencyCode);
    return result(command, client, id, Map.of("currencyCode", currencyCode, "amount", amount));
  }

  /** Body {@code {"amount": 2000}}. The currency of a threshold cannot change. */
  @Transactional
  public CommandProcessingResult updateThreshold(JsonCommand command) {
    Long clientId = command.getClientId();
    Client client = requireEntityClient(clientId);
    requireOnly(command, "amount", "locale");
    BigDecimal amount = command.bigDecimalValueOfParameterNamed("amount");
    validateAmount(amount);

    int updated =
        jdbcTemplate.update(
            "UPDATE m_selfservice_client_approval_threshold SET threshold_amount = ?"
                + " WHERE id = ? AND client_id = ?",
            amount,
            command.entityId(),
            clientId);
    if (updated == 0) {
      throw notFound("threshold", command.entityId(), clientId);
    }
    return result(command, client, command.entityId(), Map.of("amount", amount));
  }

  /**
   * Without a threshold, transfers in that currency no longer need a second signature. Transfers
   * already held stay PENDING and can still be decided.
   */
  @Transactional
  public CommandProcessingResult deleteThreshold(JsonCommand command) {
    Long clientId = command.getClientId();
    Client client = requireEntityClient(clientId);
    int deleted =
        jdbcTemplate.update(
            "DELETE FROM m_selfservice_client_approval_threshold WHERE id = ? AND client_id = ?",
            command.entityId(),
            clientId);
    if (deleted == 0) {
      throw notFound("threshold", command.entityId(), clientId);
    }
    return result(command, client, command.entityId(), Map.of());
  }

  /** Dual approval only applies to ENTITY clients, so setting it up for anyone else is refused. */
  private Client requireEntityClient(Long clientId) {
    Client client =
        clientRepositoryWrapper.getClientByClientIdAndHierarchy(
            clientId, context.officeHierarchy() + "%");
    if (!LegalForm.ENTITY.getValue().equals(client.getLegalForm())) {
      throw fail(
          "dualapproval",
          "clientId",
          "not.entity",
          "Dual approval only applies to ENTITY (business) clients");
    }
    return client;
  }

  private void requireReachableUser(Long appUserId) {
    if (count(
            "SELECT COUNT(*) FROM m_appselfservice_user u"
                + " JOIN m_office o ON o.id = u.office_id"
                + " WHERE u.id = ? AND u.enabled = ? AND u.is_deleted = ? AND o.hierarchy LIKE ?",
            appUserId,
            true,
            false,
            context.officeHierarchy() + "%")
        == 0) {
      throw fail("signatory", "appUserId", "not.found", "No active self-service user " + appUserId);
    }
  }

  private void requireOnly(JsonCommand command, String... parameters) {
    if (StringUtils.isBlank(command.json())) {
      throw new InvalidJsonException();
    }
    fromJsonHelper.checkForUnsupportedParameters(
        new TypeToken<Map<String, Object>>() {}.getType(), command.json(), Set.of(parameters));
  }

  private void validateAmount(BigDecimal amount) {
    validate("threshold", "amount", amount, v -> v.notNull());
    // positiveAmount() converts to double, which throws NumberFormatException for 1e400
    if (amount.signum() <= 0) {
      throw fail("threshold", "amount", "not.greater.than.zero", "The amount must be above zero");
    }
    if (amount.compareTo(AMOUNT_LIMIT) >= 0 || amount.stripTrailingZeros().scale() > AMOUNT_SCALE) {
      throw fail(
          "threshold",
          "amount",
          "out.of.range",
          "The amount allows up to 13 digits before the decimal point and 6 after it");
    }
  }

  private static void validate(
      String resource, String parameter, Object value, Consumer<DataValidatorBuilder> rules) {
    List<ApiParameterError> errors = new ArrayList<>();
    rules.accept(
        new DataValidatorBuilder(errors).resource(resource).parameter(parameter).value(value));
    if (!errors.isEmpty()) {
      throw new PlatformApiDataValidationException(errors);
    }
  }

  private static PlatformApiDataValidationException fail(
      String resource, String parameter, String code, String message) {
    List<ApiParameterError> errors = new ArrayList<>();
    new DataValidatorBuilder(errors)
        .resource(resource)
        .parameter(parameter)
        .failWithCode(code, message);
    return new PlatformApiDataValidationException(errors);
  }

  private static PlatformApiDataValidationException alreadySignatory() {
    return fail(
        "signatory",
        "appUserId",
        "already.signatory",
        "The user is already a signatory of this client. Use PUT to reactivate them.");
  }

  private static PlatformApiDataValidationException thresholdExists(String currencyCode) {
    return fail(
        "threshold",
        "currencyCode",
        "already.exists",
        "This client already has a threshold for " + currencyCode + ". Use PUT to change it.");
  }

  private static ResourceNotFoundException notFound(String what, Long id, Long clientId) {
    return new ResourceNotFoundException(
        "error.msg.dualapproval." + what + ".not.found",
        "No " + what + " " + id + " for client " + clientId,
        new Object[] {id, clientId});
  }

  private long count(String sql, Object... args) {
    Long count = jdbcTemplate.queryForObject(sql, Long.class, args);
    return count == null ? 0 : count;
  }

  private static CommandProcessingResult result(
      JsonCommand command, Client client, Long id, Map<String, Object> changes) {
    return new CommandProcessingResultBuilder()
        .withCommandId(command.commandId())
        .withOfficeId(client.officeId())
        .withClientId(command.getClientId())
        .withEntityId(id)
        .with(changes)
        .build();
  }
}
