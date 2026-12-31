/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.service;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.selfservice.client.kyc.KycDocumentType;
import org.apache.fineract.selfservice.client.kyc.KycDocumentValidator;
import org.apache.fineract.selfservice.client.kyc.SelfClientDocumentStore;
import org.apache.fineract.selfservice.client.kyc.ValidatedKycDocument;
import org.apache.fineract.selfservice.shareholder.domain.Shareholder;
import org.apache.fineract.selfservice.shareholder.domain.ShareholderDocumentKind;
import org.apache.fineract.selfservice.shareholder.exception.ShareholderException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** What a shareholder does from the link: opens it, captures, uploads and sends. */
@Service
@RequiredArgsConstructor
public class ShareholderVerificationService {

  /** The session closes after this time without activity. */
  public static final Duration IDLE = Duration.ofMinutes(15);

  private static final int MAX_PHONE_FAILURES = 5;
  private static final int PHONE_DIGITS = 4;

  private final ShareholderRepository repository;
  private final ShareholderSettingsProvider settingsProvider;
  private final SelfClientDocumentStore documentStore;
  private final AuditUserRunner auditUser;
  private final TransactionDateUtil transactionDateUtil;
  private final TransactionTemplate transactionTemplate;

  /** The session of a person and what they have so far. */
  public record Opened(String session, Shareholder shareholder) {}

  /**
   * Opens the link. The last digits of the phone make sure that a message sent to a wrong address
   * does not show whose it was.
   *
   * @param ip where the consents were given from
   */
  public Opened open(
      final String token, final String phoneDigits, final JsonObject body, final String ip) {
    final ShareholderSettings settings = requireEnabled();
    if (!ShareholderTokens.isValid(token)) {
      throw ShareholderException.badLink();
    }
    requireConsents(body, settings);
    final String hash = ShareholderTokens.hash(token);
    // Before the transaction: on MariaDB a read before the lock would freeze what is seen after it.
    final Long id =
        repository.findByTokenHash(hash).orElseThrow(ShareholderException::badLink).id();
    // A wrong try is counted, so the transaction ends before the error is thrown.
    final Supplier<Opened> outcome =
        transactionTemplate.execute(
            status -> {
              repository.lock(id);
              final Shareholder shareholder = repository.findByTokenHash(hash).orElse(null);
              if (shareholder == null || shareholder.tokenExpiresAt().isBefore(now())) {
                return fail(ShareholderException.badLink());
              }
              if (shareholder.phoneFailures() >= MAX_PHONE_FAILURES) {
                return fail(ShareholderException.blocked());
              }
              if (phoneDigits == null
                  || phoneDigits.length() != PHONE_DIGITS
                  || !shareholder.phone().endsWith(phoneDigits)) {
                repository.addPhoneFailure(shareholder.id());
                final int remaining = MAX_PHONE_FAILURES - shareholder.phoneFailures() - 1;
                return fail(
                    remaining == 0
                        ? ShareholderException.blocked()
                        : ShareholderException.badPhone(remaining));
              }
              final String session = ShareholderTokens.next();
              repository.openSession(
                  shareholder.id(),
                  ShareholderTokens.hash(session),
                  now().plus(IDLE),
                  consents(settings, ip));
              final Shareholder opened = repository.findById(shareholder.id()).orElseThrow();
              return () -> new Opened(session, opened);
            });
    return outcome.get();
  }

  /** The person of this session, which stays open for another while. */
  public Shareholder current(final String session) {
    requireEnabled();
    final Shareholder shareholder =
        (ShareholderTokens.isValid(session)
                ? repository.findBySession(ShareholderTokens.hash(session), now())
                : java.util.Optional.<Shareholder>empty())
            .orElseThrow(ShareholderException::sessionExpired);
    repository.extendSession(shareholder.id(), now().plus(IDLE));
    return shareholder;
  }

  public Shareholder saveSection(
      final String session, final String section, final JsonObject body) {
    current(session);
    final JsonObject clean = ShareholderSections.validate(section, body, tenantNow().toLocalDate());
    return change(
        session,
        locked -> {
          final JsonObject data = dataOf(locked);
          data.add(section, clean);
          repository.saveData(locked.id(), data.toString());
        });
  }

  public Shareholder putDocument(final String session, final String kindKey, final byte[] content) {
    current(session);
    final ShareholderDocumentKind kind = kind(kindKey);
    if (content == null || content.length == 0) {
      throw ShareholderException.document("El archivo está vacío.");
    }
    if (content.length > ShareholderDocumentKind.MAX_BYTES) {
      throw ShareholderException.document("El archivo pesa más de 10 MB.");
    }
    final String mediaType = KycDocumentValidator.detect(content);
    if (mediaType == null || !kind.mediaTypes().contains(mediaType)) {
      throw ShareholderException.document(
          kind == ShareholderDocumentKind.PROOF_OF_ADDRESS
              ? "Usa un archivo PDF, JPG o PNG."
              : "Usa una foto JPG o PNG.");
    }
    return change(session, locked -> repository.putDocument(locked.id(), kind, mediaType, content));
  }

  public Shareholder removeDocument(final String session, final String kindKey) {
    final ShareholderDocumentKind kind = kind(kindKey);
    return change(session, locked -> repository.removeDocument(locked.id(), kind));
  }

  /** Files go to the documents of the company client, and staff take it from there. */
  public Shareholder submit(final String session, final JsonObject body, final String ip) {
    final JsonObject submission = submissionOf(body, ip);
    return change(
        session,
        locked -> {
          final JsonObject data = dataOf(locked);
          if (!ShareholderSections.ALL.stream().allMatch(data::has)) {
            throw ShareholderException.incomplete("Completa tus datos antes de enviar.");
          }
          final List<ShareholderDocumentKind> required = requiredDocuments(locked);
          final List<ShareholderRepository.StoredDocument> stored =
              repository.documents(locked.id());
          for (final ShareholderDocumentKind kind : required) {
            if (stored.stream().noneMatch(document -> document.kind() == kind)) {
              throw ShareholderException.incomplete("Sube los documentos que faltan.");
            }
          }
          auditUser.run(
              () -> {
                stored.stream()
                    .filter(document -> document.documentId() == null)
                    .filter(document -> required.contains(document.kind()))
                    .forEach(document -> move(locked, document));
                return null;
              });
          repository.removeUnsentDocuments(locked.id());
          // submittedAt also identifies the reviewed version, even for same-second corrections.
          final LocalDateTime current = tenantNow();
          final LocalDateTime previous = locked.submittedAt();
          final LocalDateTime submittedAt =
              previous == null || current.isAfter(previous) ? current : previous.plusSeconds(1);
          repository.markSubmitted(locked.id(), submission.toString(), submittedAt);
        });
  }

  /** Depends on the nationality and on the address, so it changes while the person captures. */
  public static List<ShareholderDocumentKind> requiredDocuments(final Shareholder shareholder) {
    final JsonObject data = dataOf(shareholder);
    final JsonObject person = section(data, ShareholderSections.PERSON);
    final JsonObject address = section(data, ShareholderSections.ADDRESS);
    return ShareholderDocumentKind.required(
        !person.has("nacionalidad") || "MX".equals(person.get("nacionalidad").getAsString()),
        !address.has("coincideIne") || address.get("coincideIne").getAsBoolean());
  }

  public static JsonObject dataOf(final Shareholder shareholder) {
    return shareholder.data() == null
        ? new JsonObject()
        : JsonParser.parseString(shareholder.data()).getAsJsonObject();
  }

  private void move(
      final Shareholder shareholder, final ShareholderRepository.StoredDocument document) {
    final byte[] content = repository.content(document.id());
    final String extension =
        switch (document.mediaType()) {
          case "image/png" -> "png";
          case "application/pdf" -> "pdf";
          default -> "jpg";
        };
    // Without the prefix of the KYC files: the user of the company must not see these ones.
    final String name = "ACCIONISTA_" + shareholder.folio() + "_" + document.kind().key();
    final Long documentId =
        documentStore.save(
            shareholder.clientId(),
            name,
            name + "." + extension,
            new ValidatedKycDocument(
                KycDocumentType.valueOf(document.kind().name()),
                content,
                document.mediaType(),
                extension,
                KycDocumentValidator.sha256(content)),
            "Accionista " + shareholder.fullName());
    repository.moveDocument(document.id(), documentId);
  }

  /** One change at a time, only with the session that is open now, and none once it was sent. */
  private Shareholder change(
      final String session, final java.util.function.Consumer<Shareholder> action) {
    final Long id = current(session).id();
    return transactionTemplate.execute(
        status -> {
          repository.lock(id);
          // Staff could have sent another link since the session was read.
          final Shareholder locked =
              repository
                  .findBySession(ShareholderTokens.hash(session), now())
                  .orElseThrow(ShareholderException::sessionExpired);
          if (!locked.status().isOpen()) {
            throw ShareholderException.closed();
          }
          action.accept(locked);
          return repository.findById(locked.id()).orElseThrow();
        });
  }

  private ShareholderSettings requireEnabled() {
    final ShareholderSettings settings = settingsProvider.current();
    if (!settings.enabled()) {
      throw ShareholderException.disabled();
    }
    return settings;
  }

  private static void requireConsents(final JsonObject body, final ShareholderSettings settings) {
    final java.util.Map<String, String> missing = new java.util.LinkedHashMap<>();
    if (!isTrue(body, "privacy")
        || !(body.get("noticeVersion") instanceof JsonPrimitive version)
        || !settings.noticeVersion().equals(version.getAsString())) {
      missing.put("privacy", "Para continuar debes aceptar el aviso de privacidad.");
    }
    if (!isTrue(body, "financial")) {
      missing.put("financial", "Para continuar necesitamos tu consentimiento.");
    }
    if (!missing.isEmpty()) {
      throw ShareholderException.invalid(missing);
    }
  }

  private static String consents(final ShareholderSettings settings, final String ip) {
    final JsonObject consents = new JsonObject();
    consents.addProperty("noticeVersion", settings.noticeVersion());
    consents.addProperty("privacy", true);
    consents.addProperty("financial", true);
    consents.addProperty("at", now().truncatedTo(ChronoUnit.SECONDS) + "Z");
    consents.addProperty("ip", ip);
    return consents.toString();
  }

  private static JsonObject submissionOf(final JsonObject body, final String ip) {
    final JsonObject place = section(body, "geolocation");
    final double latitude = number(place, "lat");
    final double longitude = number(place, "lon");
    if (!isTrue(body, "truthful")
        || !isTrue(body, "locationConsent")
        || !(Math.abs(latitude) <= 90 && Math.abs(longitude) <= 180)) {
      throw ShareholderException.incomplete(
          "Confirma tu declaración y comparte tu ubicación para enviar.");
    }
    final JsonObject submission = new JsonObject();
    submission.addProperty("truthful", true);
    submission.addProperty("locationConsent", true);
    submission.addProperty("latitude", latitude);
    submission.addProperty("longitude", longitude);
    final double accuracy = number(place, "accuracy");
    if (!Double.isNaN(accuracy) && !Double.isInfinite(accuracy)) {
      submission.addProperty("accuracy", accuracy);
    }
    submission.addProperty("at", now().truncatedTo(ChronoUnit.SECONDS) + "Z");
    submission.addProperty("ip", ip);
    return submission;
  }

  private static JsonObject section(final JsonObject data, final String name) {
    final JsonElement value = data.get(name);
    return value != null && value.isJsonObject() ? value.getAsJsonObject() : new JsonObject();
  }

  private static double number(final JsonObject json, final String name) {
    final JsonElement value = json.get(name);
    return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
        ? value.getAsDouble()
        : Double.NaN;
  }

  private static boolean isTrue(final JsonObject json, final String name) {
    final JsonElement value = json.get(name);
    return value != null && value.isJsonPrimitive() && "true".equals(value.getAsString());
  }

  private static ShareholderDocumentKind kind(final String key) {
    return ShareholderDocumentKind.of(key).orElseThrow(ShareholderException::notFound);
  }

  private static Supplier<Opened> fail(final ShareholderException exception) {
    return () -> {
      throw exception;
    };
  }

  private LocalDateTime tenantNow() {
    return transactionDateUtil.getCurrentTenantLocalDateTime().truncatedTo(ChronoUnit.SECONDS);
  }

  private static LocalDateTime now() {
    return LocalDateTime.now(ZoneOffset.UTC);
  }
}
