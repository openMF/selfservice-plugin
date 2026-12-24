/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.infrastructure.core.service;

import jakarta.mail.internet.MimeMessage;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.configuration.data.SMTPCredentialsData;
import org.apache.fineract.infrastructure.configuration.service.ExternalServicesPropertiesReadPlatformService;
import org.apache.fineract.infrastructure.core.domain.EmailDetail;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

/**
 * Service responsible for sending emails in the self-service plugin. Overrides the default
 * non-functional Fineract core implementation.
 *
 * <p>SMTP credentials are resolved via a <strong>fallback chain</strong>:
 *
 * <ol>
 *   <li>Fineract core DB table ({@code c_external_service_properties})
 *   <li>Spring {@code Environment} properties ({@code fineract.selfservice.smtp.*})
 * </ol>
 *
 * <p>If neither source provides the required fields ({@code host} and {@code from-email}), a {@link
 * SmtpConfigurationUnavailableException} is thrown.
 */
@Slf4j
@Service
@Primary
@ConditionalOnProperty(
    name = "mifos.self.service.plugin.email.enabled",
    havingValue = "true",
    matchIfMissing = true)
public class SelfServicePluginEmailService implements PlatformEmailService {

  private final ExternalServicesPropertiesReadPlatformService externalServicesReadPlatformService;
  private final org.springframework.core.env.Environment env;

  /** Guards the one-time WARN log when falling back from DB to Spring properties. */
  private final AtomicBoolean smtpFallbackLogged = new AtomicBoolean(false);

  @Autowired
  public SelfServicePluginEmailService(
      final ExternalServicesPropertiesReadPlatformService externalServicesReadPlatformService,
      final org.springframework.core.env.Environment env) {
    this.externalServicesReadPlatformService = externalServicesReadPlatformService;
    this.env = env;
  }

  /**
   * Sends an email to a newly created user account with their initial credentials.
   *
   * @param organisationName the name of the organization
   * @param contactName the recipient's name
   * @param address the recipient's email address
   * @param username the allocated username
   * @param unencodedPassword the initial unencoded password
   */
  @Override
  public void sendToUserAccount(
      String organisationName,
      String contactName,
      String address,
      String username,
      String unencodedPassword) {

    final String subject = "Welcome " + contactName + " to " + organisationName;
    final String body =
        "You are receiving this email as your email account: "
            + address
            + " has being used to create a user account for an organisation named ["
            + organisationName
            + "] on Mifos.\n"
            + "You can login using the following credentials:\nusername: "
            + username
            + "\n"
            + "password: "
            + unencodedPassword
            + "\n"
            + "You must change this password upon first log in using Uppercase, Lowercase, number"
            + " and character.\n"
            + "Thank you and welcome to the organisation.";

    final EmailDetail emailDetail = new EmailDetail(subject, body, address, contactName);
    try {
      sendDefinedEmail(emailDetail);
    } catch (SmtpConfigurationUnavailableException e) {
      throw new PlatformEmailSendException(e);
    }
  }

  /**
   * Sends an HTML formatted email.
   *
   * @param emailDetails the email details containing recipient, subject, and HTML body
   * @throws PlatformEmailSendException if the email fails to send
   * @throws SmtpConfigurationUnavailableException if SMTP credentials cannot be resolved
   */
  public void sendFormattedEmail(EmailDetail emailDetails) {
    final SMTPCredentialsData smtpCredentialsData;
    try {
      smtpCredentialsData = resolveSmtpCredentials();
    } catch (SmtpConfigurationUnavailableException e) {
      throw new PlatformEmailSendException(e);
    }
    final JavaMailSenderImpl mailSender = configureMailSender(smtpCredentialsData);

    try {
      final MimeMessage mimeMessage = mailSender.createMimeMessage();
      final MimeMessageHelper message = new MimeMessageHelper(mimeMessage, "UTF-8");
      message.setFrom(smtpCredentialsData.getFromEmail());
      message.setTo(emailDetails.getAddress());
      message.setSubject(emailDetails.getSubject());
      message.setText(emailDetails.getBody(), true);
      mailSender.send(mimeMessage);

    } catch (Exception e) {
      throw new PlatformEmailSendException(e);
    }
  }

  @Override
  public void sendForgotPasswordEmail(
      String organisationName,
      String contactName,
      String address,
      String username,
      String temporaryPassword) {
    // Reuse the same SMTP path as sendToUserAccount; adjust subject/body for password reset
    final String subject = organisationName + " - Password Reset";
    final String body =
        "Hello "
            + contactName
            + ",\n\nYour temporary password is: "
            + temporaryPassword
            + "\nUsername: "
            + username
            + "\n\nPlease change it after login.";
    sendDefinedEmail(new EmailDetail(subject, body, address, contactName));
  }

  /**
   * Sends a plain text email.
   *
   * @param emailDetails the email details containing recipient, subject, and plain text body
   * @throws PlatformEmailSendException if the email fails to send
   * @throws SmtpConfigurationUnavailableException if SMTP credentials cannot be resolved
   */
  @Override
  public void sendDefinedEmail(EmailDetail emailDetails) {
    final SMTPCredentialsData smtpCredentialsData;
    try {
      smtpCredentialsData = resolveSmtpCredentials();
    } catch (SmtpConfigurationUnavailableException e) {
      throw new PlatformEmailSendException(e);
    }
    final JavaMailSenderImpl mailSender = configureMailSender(smtpCredentialsData);

    try {
      SimpleMailMessage message = new SimpleMailMessage();
      message.setFrom(smtpCredentialsData.getFromEmail());
      message.setTo(emailDetails.getAddress());
      message.setSubject(emailDetails.getSubject());
      message.setText(emailDetails.getBody());
      mailSender.send(message);

    } catch (Exception e) {
      throw new PlatformEmailSendException(e);
    }
  }

  /**
   * Sends a plain text email through the SMTP server of the tenant, with a reply address.
   *
   * @param to the recipient
   * @param replyTo who gets the answers, or {@code null} for the sender
   * @param subject the subject, in one line
   * @param body the plain text body
   * @throws PlatformEmailSendException if the email fails to send or SMTP is not configured
   */
  public void sendTextEmail(
      final String to, final String replyTo, final String subject, final String body) {
    try {
      final SMTPCredentialsData smtpCredentialsData = resolveSmtpCredentials();
      final JavaMailSenderImpl mailSender = configureMailSender(smtpCredentialsData);
      // Without limits a mail server that hangs would keep the sending thread for ever.
      final Properties props = mailSender.getJavaMailProperties();
      props.put("mail.smtp.connectiontimeout", "10000");
      props.put("mail.smtp.timeout", "20000");
      props.put("mail.smtp.writetimeout", "20000");
      final MimeMessage mimeMessage = mailSender.createMimeMessage();
      final MimeMessageHelper message = new MimeMessageHelper(mimeMessage, "UTF-8");
      message.setFrom(smtpCredentialsData.getFromEmail());
      message.setTo(to);
      if (StringUtils.isNotBlank(replyTo)) {
        message.setReplyTo(replyTo);
      }
      message.setSubject(subject);
      message.setText(body, false);
      mailSender.send(mimeMessage);
    } catch (Exception e) {
      throw new PlatformEmailSendException(e);
    }
  }

  /**
   * Resolves SMTP credentials using a fallback chain:
   *
   * <ol>
   *   <li>Fineract core DB table ({@code c_external_service_properties})
   *   <li>Spring {@code Environment} properties ({@code fineract.selfservice.smtp.*})
   * </ol>
   *
   * @return resolved SMTP credentials, never {@code null}
   * @throws SmtpConfigurationUnavailableException if neither source provides the required {@code
   *     host} and {@code from-email} fields
   */
  SMTPCredentialsData resolveSmtpCredentials() {
    try {
      return this.externalServicesReadPlatformService.getSMTPCredentials();
    } catch (DataAccessException dae) {
      if (smtpFallbackLogged.compareAndSet(false, true)) {
        log.warn(
            "SMTP configuration table unavailable ({}); falling back to Spring properties "
                + "(fineract.selfservice.smtp.*). Further occurrences will be logged at DEBUG.",
            dae.getClass().getSimpleName());
      } else {
        log.debug("SMTP configuration table unavailable, using Spring properties fallback.");
      }
      return buildCredentialsFromEnvironment(dae);
    }
  }

  private SMTPCredentialsData buildCredentialsFromEnvironment(DataAccessException originalCause) {
    String host = env.getProperty("fineract.selfservice.smtp.host");
    String fromEmail = env.getProperty("fineract.selfservice.smtp.from-email");

    if (StringUtils.isBlank(host) || StringUtils.isBlank(fromEmail)) {
      throw new SmtpConfigurationUnavailableException(
          "SMTP configuration unavailable: the Fineract core table 'c_external_service_properties'"
              + " does not exist and the required Spring properties"
              + " 'fineract.selfservice.smtp.host' and 'fineract.selfservice.smtp.from-email' are"
              + " not configured.",
          originalCause);
    }

    String port = env.getProperty("fineract.selfservice.smtp.port", "587");
    String username = env.getProperty("fineract.selfservice.smtp.username", "");
    String password = env.getProperty("fineract.selfservice.smtp.password", "");
    String fromName = env.getProperty("fineract.selfservice.smtp.from-name", "");
    boolean useTls = env.getProperty("fineract.selfservice.smtp.use-tls", Boolean.class, true);

    return new SMTPCredentialsData()
        .setHost(host)
        .setPort(port)
        .setUsername(username)
        .setPassword(password)
        .setFromEmail(fromEmail)
        .setFromName(fromName)
        .setUseTLS(useTls);
  }

  private JavaMailSenderImpl configureMailSender(SMTPCredentialsData smtpCredentialsData) {
    final JavaMailSenderImpl mailSender = new JavaMailSenderImpl();
    mailSender.setHost(smtpCredentialsData.getHost());

    String portStr = smtpCredentialsData.getPort();
    int port = 587;
    if (portStr != null && !portStr.isEmpty()) {
      try {
        int parsed = Integer.parseInt(portStr);
        if (parsed >= 1 && parsed <= 65535) {
          port = parsed;
        } else {
          log.warn("SMTP port '{}' out of valid range (1-65535), using default 587", portStr);
        }
      } catch (NumberFormatException e) {
        log.warn("Invalid SMTP port '{}', using default 587", portStr);
      }
    }
    mailSender.setPort(port);

    mailSender.setUsername(smtpCredentialsData.getUsername());
    mailSender.setPassword(smtpCredentialsData.getPassword());

    Properties props = mailSender.getJavaMailProperties();
    props.put("mail.transport.protocol", "smtp");
    if (org.apache.commons.lang3.StringUtils.isNotBlank(smtpCredentialsData.getUsername())) {
      props.put("mail.smtp.auth", "true");
    }

    String mailDebug = env.getProperty("mail.debug");
    if (mailDebug != null) {
      props.put("mail.debug", mailDebug);
    }

    if (smtpCredentialsData.isUseTLS()) {
      props.put("mail.smtp.starttls.enable", "true");
      props.put("mail.smtp.starttls.required", "true");
    }

    return mailSender;
  }
}
