/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.notification.service;

import jakarta.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.text.StringEscapeUtils;
import org.apache.fineract.infrastructure.campaigns.sms.data.SmsProviderData;
import org.apache.fineract.infrastructure.campaigns.sms.service.SmsCampaignDropdownReadPlatformService;
import org.apache.fineract.infrastructure.configuration.data.NotificationCredentialsData;
import org.apache.fineract.infrastructure.core.domain.EmailDetail;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.service.SelfServicePluginEmailService;
import org.apache.fineract.infrastructure.core.service.SmtpConfigurationUnavailableException;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.infrastructure.sms.domain.SmsMessage;
import org.apache.fineract.infrastructure.sms.domain.SmsMessageRepository;
import org.apache.fineract.infrastructure.sms.domain.SmsMessageStatusType;
import org.apache.fineract.infrastructure.sms.scheduler.SmsMessageScheduledJobService;
import org.apache.fineract.selfservice.external.client.ExternalNotificationSystemClient;
import org.apache.fineract.selfservice.notification.NotificationCooldownCache;
import org.apache.fineract.selfservice.notification.SelfServiceNotificationEvent;
import org.apache.fineract.selfservice.notification.SelfServiceTemplateService;
import org.apache.fineract.selfservice.notification.util.BusinessDatesContext;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class SelfServiceNotificationService {

  private final SelfServiceTemplateService selfServiceTemplateService;
  private final SelfServicePluginEmailService emailService;
  private final SmsMessageRepository smsMessageRepository;
  private final SmsMessageScheduledJobService smsScheduledJobService;
  private final SmsCampaignDropdownReadPlatformService smsProviderService;
  private final NotificationCooldownCache notificationCooldownCache;
  private final Environment env;
  private final ExternalNotificationSystemClient externalNotificationSystemClient;

  /**
   * Asks SMS providers whether they are there. It is apart from the notification executor, so a
   * provider that hangs does not hold up the notifications, and their queue does not delay the
   * answer. When every thread is waiting for a provider, new checks are rejected.
   */
  private final ThreadPoolExecutor mobileCheckExecutor =
      new ThreadPoolExecutor(
          0,
          8,
          30,
          TimeUnit.SECONDS,
          new SynchronousQueue<>(),
          Thread.ofPlatform().daemon().name("mobile-check-", 1).factory());

  private final AtomicBoolean smtpConfigWarningLogged = new AtomicBoolean(false);

  public SelfServiceNotificationService(
      SelfServiceTemplateService selfServiceTemplateService,
      SelfServicePluginEmailService emailService,
      SmsMessageRepository smsMessageRepository,
      SmsMessageScheduledJobService smsScheduledJobService,
      SmsCampaignDropdownReadPlatformService smsProviderService,
      NotificationCooldownCache notificationCooldownCache,
      Environment env,
      @Nullable ExternalNotificationSystemClient externalNotificationSystemClient) {
    this.selfServiceTemplateService = selfServiceTemplateService;
    this.emailService = emailService;
    this.smsMessageRepository = smsMessageRepository;
    this.smsScheduledJobService = smsScheduledJobService;
    this.smsProviderService = smsProviderService;
    this.notificationCooldownCache = notificationCooldownCache;
    this.env = env;
    this.externalNotificationSystemClient = externalNotificationSystemClient;
  }

  @Async("notificationExecutor")
  @EventListener
  public void handleNotification(SelfServiceNotificationEvent event) {
    restoreTenantContext(event);
    try {
      boolean globalEnabled =
          env.getProperty("fineract.selfservice.notification.enabled", Boolean.class, true);
      if (!globalEnabled) return;

      boolean eventEnabled =
          env.getProperty(
              "fineract.selfservice.notification."
                  + event.getType().getTemplatePrefix()
                  + ".enabled",
              Boolean.class,
              event.getType() != SelfServiceNotificationEvent.Type.LOGIN_FAILURE);
      if (!eventEnabled) return;

      String cacheKey = NotificationCooldownCache.keyFor(event.getType(), event.getUserId());
      if (!notificationCooldownCache.tryAcquire(cacheKey)) {
        log.info(
            "Skipping notification for event type {} and user ID {} due to cooldown.",
            event.getType(),
            event.getUserId());
        return;
      }

      Map<String, Object> params = buildTemplateParams(event);

      // Sensitive events (e.g. step-up OTPs) must only travel over the chosen e-mail/SMS channel,
      // never fan out to WhatsApp / in-app notifications of the external gateway.
      final boolean sensitive =
          event.getContextData() != null
              && Boolean.TRUE.equals(event.getContextData().get("sensitive"));

      // 1. Resolve External Notification Configuration from Database
      NotificationCredentialsData credentials = null;
      boolean isExternalEnabled = false;

      if (externalNotificationSystemClient != null) {
        try {
          credentials = externalNotificationSystemClient.resolveNotificationCredentials();
          isExternalEnabled = credentials != null && credentials.isEnabled();
        } catch (Exception e) {
          log.error("Failed to resolve external notification credentials from database", e);
        }
      }

      // ==========================================
      // 2. CHANNEL ROUTING & FALLBACK LOGIC
      // ==========================================

      // --- EMAIL ---
      boolean emailSentExternally = false;
      if (isExternalEnabled
          && credentials != null
          && credentials.isEmail()
          && StringUtils.isNotBlank(event.getEmail())) {
        emailSentExternally = sendExternalEmail(event, credentials, params);
      }

      if (!emailSentExternally) {
        if (event.isEmailMode() || StringUtils.isBlank(event.getMobileNumber())) {
          if (StringUtils.isBlank(event.getEmail())) {
            log.warn(
                "Email notification skipped for event {} because no email address is available",
                event.getType());
            releaseCooldown(event);
          } else {
            sendLegacyEmail(event, params);
          }
        }
      }

      // --- SMS ---
      boolean smsSentExternally = false;
      if (isExternalEnabled
          && credentials != null
          && credentials.isSms()
          && StringUtils.isNotBlank(event.getMobileNumber())) {
        smsSentExternally = sendExternalSms(event, credentials, params);
      }

      if (!smsSentExternally) {
        if (!event.isEmailMode() || StringUtils.isBlank(event.getEmail())) {
          if (StringUtils.isBlank(event.getMobileNumber())) {
            log.warn(
                "SMS notification skipped for event {} because no mobile number is available",
                event.getType());
            releaseCooldown(event);
          } else {
            sendLegacySms(event, params);
          }
        }
      }

      // --- WHATSAPP ---
      if (isExternalEnabled
          && credentials != null
          && !sensitive
          && credentials.isWhatsapp()
          && StringUtils.isNotBlank(event.getMobileNumber())) {
        sendExternalWhatsapp(event, credentials, params);
      }

      // --- IN-APP ---
      if (isExternalEnabled
          && credentials != null
          && !sensitive
          && credentials.isInApp()
          && StringUtils.isNotBlank(event.getMobileNumber())) {
        sendExternalInApp(event, credentials, params);
      }

    } catch (org.apache.fineract.infrastructure.core.service.PlatformEmailSendException emailEx) {
      if (emailEx.getCause() instanceof SmtpConfigurationUnavailableException) {
        handleSmtpConfigError(event, (SmtpConfigurationUnavailableException) emailEx.getCause());
      } else {
        releaseCooldown(event);
        log.error("Failed to handle notification for event type {}", event.getType(), emailEx);
      }
    } catch (Exception e) {
      releaseCooldown(event);
      log.error("Failed to handle notification for event type {}", event.getType(), e);
    } finally {
      ThreadLocalContextUtil.reset();
      log.debug(
          "Reset tenant context on thread {} after notification processing",
          Thread.currentThread().getName());
    }
  }

  /**
   * Whether a message for a mobile number has a way out: the external notification service or an SMS
   * provider. Asking the provider can be slow, so it runs in the background and the caller decides
   * how long to wait.
   *
   * @param smsOrWhatsappOnly {@code false} also counts the external e-mail and in-app channels
   * @param email e-mail address of the user (may be blank/null)
   */
  public CompletableFuture<Boolean> canReachMobile(boolean smsOrWhatsappOnly, String email) {
    FineractPlatformTenant tenant = ThreadLocalContextUtil.getTenant();
    try {
      return CompletableFuture.supplyAsync(
          () -> {
            ThreadLocalContextUtil.setTenant(tenant);
            try {
              return hasMobileChannel(smsOrWhatsappOnly, email);
            } finally {
              ThreadLocalContextUtil.reset();
            }
          },
          mobileCheckExecutor);
    } catch (RejectedExecutionException e) {
      return CompletableFuture.failedFuture(e);
    }
  }

  private boolean hasMobileChannel(boolean smsOrWhatsappOnly, String email) {
    NotificationCredentialsData external =
        externalNotificationSystemClient == null
            ? null
            : externalNotificationSystemClient.resolveNotificationCredentials();
    if (external != null && external.isEnabled()) {
      boolean reachable =
          external.isSms()
              || external.isWhatsapp()
              || (!smsOrWhatsappOnly
                  && (external.isInApp() || (external.isEmail() && StringUtils.isNotBlank(email))));
      if (reachable && StringUtils.isNotBlank(external.getHost())) {
        return true;
      }
      if (external.isSms()) {
        // The SMS goes to the external service, never to a provider, and without a host it is lost.
        return false;
      }
    }
    return hasSmsProvider();
  }

  private boolean hasSmsProvider() {
    try {
      Collection<SmsProviderData> providers = smsProviderService.retrieveSmsProviders();
      return providers != null && !providers.isEmpty() && resolveSmsProviderId(providers) != null;
    } catch (Exception e) {
      log.warn("No SMS provider available: {}", e.getMessage());
      return false;
    }
  }

  // ==========================================
  // EXTERNAL NOTIFICATION SENDERS (Exact JSON Structures)
  // ==========================================

  private boolean sendExternalEmail(
      SelfServiceNotificationEvent event,
      NotificationCredentialsData credentials,
      Map<String, Object> params) {
    try {
      String subject =
          selfServiceTemplateService.mergeTemplate(event.getType(), "EMAIL_SUBJECT", params);
      String message = selfServiceTemplateService.mergeTemplate(event.getType(), "EMAIL", params);

      Map<String, String> payload = new HashMap<>();
      payload.put("email", event.getEmail());
      payload.put("subject", subject);
      payload.put("message", message);

      externalNotificationSystemClient.sendPostRequest(payload);
      return true;
    } catch (Exception e) {
      log.error(
          "Error sending external email for event {}: {}", event.getType(), e.getMessage(), e);
      return false; // Returning false triggers the legacy fallback
    }
  }

  private boolean sendExternalSms(
      SelfServiceNotificationEvent event,
      NotificationCredentialsData credentials,
      Map<String, Object> params) {
    try {
      String message = selfServiceTemplateService.mergeTemplate(event.getType(), "SMS", params);
      message = stripHtml(message);

      Map<String, String> payload = new HashMap<>();
      payload.put("phone", event.getMobileNumber());
      payload.put("message", message);

      externalNotificationSystemClient.sendPostRequest(payload);
      return true;
    } catch (Exception e) {
      log.error("Error sending external SMS for event {}: {}", event.getType(), e.getMessage(), e);
      return false;
    }
  }

  private boolean sendExternalWhatsapp(
      SelfServiceNotificationEvent event,
      NotificationCredentialsData credentials,
      Map<String, Object> params) {
    try {
      String message =
          selfServiceTemplateService.mergeTemplate(event.getType(), "WHATSAPP", params);
      message = stripHtml(message);

      Map<String, String> payload = new HashMap<>();
      payload.put("phone", event.getMobileNumber());
      payload.put("message", message);

      externalNotificationSystemClient.sendPostRequest(payload);
      return true;
    } catch (Exception e) {
      log.error(
          "Error sending external WhatsApp for event {}: {}", event.getType(), e.getMessage(), e);
      return false;
    }
  }

  private boolean sendExternalInApp(
      SelfServiceNotificationEvent event,
      NotificationCredentialsData credentials,
      Map<String, Object> params) {
    try {
      String message = selfServiceTemplateService.mergeTemplate(event.getType(), "IN_APP", params);
      message = stripHtml(message);

      Map<String, String> payload = new HashMap<>();
      payload.put("phone", event.getMobileNumber());
      payload.put("message", message);

      externalNotificationSystemClient.sendPostRequest(payload);
      return true;
    } catch (Exception e) {
      log.error(
          "Error sending external In-App for event {}: {}", event.getType(), e.getMessage(), e);
      return false;
    }
  }

  private String stripHtml(String content) {
    if (content == null) return "";
    String noTags = content.replaceAll("<[^>]*>", "");
    String unescaped = StringEscapeUtils.unescapeHtml4(noTags);
    return unescaped.trim().replaceAll("(?m)^[ \t]*\r?\n", "").replaceAll("\n{3,}", "\n\n");
  }

  // ==========================================
  // LEGACY FALLBACK SENDERS
  // ==========================================

  private void sendLegacyEmail(SelfServiceNotificationEvent event, Map<String, Object> params) {
    // Exceptions are intentionally NOT caught here so they propagate to handleNotification's
    // catch blocks, which correctly handle cooldown release and specific SMTP config error logging.
    String subject =
        selfServiceTemplateService.mergeTemplate(event.getType(), "EMAIL_SUBJECT", params);
    String htmlBody = selfServiceTemplateService.mergeTemplate(event.getType(), "EMAIL", params);
    String recipientName = buildRecipientName(event.getFirstName(), event.getLastName());
    EmailDetail emailDetail = new EmailDetail(subject, htmlBody, event.getEmail(), recipientName);
    emailService.sendFormattedEmail(emailDetail);
  }

  private void sendLegacySms(SelfServiceNotificationEvent event, Map<String, Object> params) {
    Collection<SmsProviderData> providers = smsProviderService.retrieveSmsProviders();
    if (providers == null || providers.isEmpty()) {
      log.warn(
          "No SMS provider configured, legacy SMS notification skipped for event {}",
          event.getType());
      releaseCooldown(event);
      return;
    }

    Long providerId = resolveSmsProviderId(providers);
    if (providerId == null) {
      log.warn(
          "No valid SMS provider found, legacy SMS notification skipped for event {}",
          event.getType());
      releaseCooldown(event);
      return;
    }

    String textBody = selfServiceTemplateService.mergeTemplate(event.getType(), "SMS", params);
    SmsMessage smsMessage =
        SmsMessage.instance(
            null,
            null,
            null,
            null,
            SmsMessageStatusType.PENDING,
            textBody,
            event.getMobileNumber(),
            null,
            true);
    smsMessage = smsMessageRepository.save(smsMessage);

    try {
      smsScheduledJobService.sendTriggeredMessage(new ArrayList<>(List.of(smsMessage)), providerId);
      smsMessage.setStatusType(SmsMessageStatusType.SENT.getValue());
      smsMessageRepository.save(smsMessage);
    } catch (Exception e) {
      smsMessage.setStatusType(SmsMessageStatusType.FAILED.getValue());
      smsMessageRepository.save(smsMessage);
      releaseCooldown(event);
      throw e; // Rethrow so handleNotification catches it
    }
  }

  // ==========================================
  // HELPER METHODS
  // ==========================================

  private Map<String, Object> buildTemplateParams(SelfServiceNotificationEvent event) {
    Map<String, Object> params = new HashMap<>();
    params.put("firstname", event.getFirstName());
    params.put("lastname", event.getLastName());
    params.put("username", event.getUsername());
    params.put("email", event.getEmail());
    params.put("mobileNumber", event.getMobileNumber());
    params.put("clientIp", event.getIpAddress());
    params.put("locale", event.getLocale() != null ? event.getLocale().toString() : "en");
    params.put("emailMode", event.isEmailMode());

    if (event.getContextData() != null) {
      params.putAll(event.getContextData());
    }

    params.put("firstName", event.getFirstName());
    params.put("lastName", event.getLastName());
    params.put("ipAddress", event.getIpAddress());
    params.put("eventTimestamp", java.time.ZonedDateTime.now(java.time.ZoneOffset.UTC));

    return params;
  }

  private Long resolveSmsProviderId(Collection<SmsProviderData> providers) {
    if (providers.size() == 1) {
      return providers.iterator().next().getId();
    }
    Long configuredProviderId =
        env.getProperty("fineract.selfservice.notification.sms.providerId", Long.class);
    if (configuredProviderId != null) {
      for (SmsProviderData provider : providers) {
        if (configuredProviderId.equals(provider.getId())) {
          return provider.getId();
        }
      }
    }
    return null;
  }

  private void handleSmtpConfigError(
      SelfServiceNotificationEvent event, SmtpConfigurationUnavailableException configEx) {
    releaseCooldown(event);
    if (smtpConfigWarningLogged.compareAndSet(false, true)) {
      log.warn(
          "Legacy email notification skipped for event type {} — SMTP configuration unavailable:"
              + " {}. Further config errors will be logged at DEBUG.",
          event.getType(),
          configEx.getMessage());
    } else {
      log.debug(
          "Legacy email notification skipped for event type {} — SMTP configuration unavailable.",
          event.getType());
    }
  }

  private String buildRecipientName(String firstName, String lastName) {
    StringBuilder name = new StringBuilder();
    if (firstName != null && !firstName.isBlank()) name.append(firstName);
    if (lastName != null && !lastName.isBlank()) {
      if (name.length() > 0) name.append(" ");
      name.append(lastName);
    }
    return name.length() > 0 ? name.toString() : "User";
  }

  private void releaseCooldown(SelfServiceNotificationEvent event) {
    String cacheKey = NotificationCooldownCache.keyFor(event.getType(), event.getUserId());
    notificationCooldownCache.release(cacheKey);
  }

  void restoreTenantContext(SelfServiceNotificationEvent event) {
    FineractPlatformTenant eventTenant = event.getTenant();
    if (eventTenant != null) {
      ThreadLocalContextUtil.setTenant(eventTenant);
      log.debug(
          "Restored tenant '{}' from notification event on thread {}",
          eventTenant.getTenantIdentifier(),
          Thread.currentThread().getName());
    } else {
      FineractPlatformTenant threadTenant = null;
      try {
        threadTenant = ThreadLocalContextUtil.getTenant();
      } catch (IllegalStateException ignored) {
      }
      if (threadTenant != null) {
        log.debug(
            "Using TaskDecorator-propagated tenant '{}' on thread {}",
            threadTenant.getTenantIdentifier(),
            Thread.currentThread().getName());
      } else {
        log.warn(
            "No tenant context available for notification event {} on thread {} — database"
                + " operations may fail",
            event.getType(),
            Thread.currentThread().getName());
      }
    }
    if (event.getBusinessDates() != null) {
      BusinessDatesContext.set(event.getBusinessDates());
    }
  }
}
