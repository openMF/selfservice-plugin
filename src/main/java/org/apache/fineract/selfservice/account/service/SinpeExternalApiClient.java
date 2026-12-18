/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.service;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.net.ssl.SSLHandshakeException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.fineract.infrastructure.core.exception.GeneralPlatformDomainRuleException;
import org.apache.fineract.selfservice.account.data.SinpeSubscriptionEditRequest;
import org.apache.fineract.selfservice.account.data.SinpeSubscriptionRequest;
import org.apache.fineract.selfservice.account.data.SinpeTransferRequest;
import org.apache.fineract.selfservice.account.exception.SinpeGatewayRejectedException;
import org.apache.fineract.selfservice.account.exception.SinpeGatewayUncertainOutcomeException;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

/**
 * Client for interacting with the external SINPE Móvil API.
 *
 * <p>Configuration (host, headers, enabled status) is dynamically fetched from the {@code
 * c_external_service} and {@code c_external_service_properties} tables for the service named
 * 'SinpeService'.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class SinpeExternalApiClient {

  static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
  static final Duration READ_TIMEOUT = Duration.ofSeconds(10);

  private final JdbcTemplate jdbcTemplate;
  private final RestTemplate restTemplate = createRestTemplate();

  private static final String SERVICE_NAME = "SinpeService";

  private static RestTemplate createRestTemplate() {
    SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
    requestFactory.setConnectTimeout(CONNECT_TIMEOUT);
    requestFactory.setReadTimeout(READ_TIMEOUT);
    return new RestTemplate(requestFactory);
  }

  /**
   * Fetches all configuration properties for the SinpeService from the database.
   *
   * @return a map of property names to their values (e.g., "host" -> "https://...")
   */
  private Map<String, String> getServiceProperties() {
    log.info("Fetching SINPE service properties from DB for serviceName={}", SERVICE_NAME);
    Map<String, String> props = new HashMap<>();
    String sql =
        "SELECT p.name, p.value FROM c_external_service_properties p "
            + "INNER JOIN c_external_service s ON p.external_service_id = s.id "
            + "WHERE s.name = ?";
    List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, SERVICE_NAME);
    log.info("Loaded {} property row(s) for {}", rows.size(), SERVICE_NAME);
    for (Map<String, Object> row : rows) {
      String name = (String) row.get("name");
      String value = (String) row.get("value");
      if (name != null && value != null) {
        props.put(name, value);
        // Avoid logging secret header values at info
        if ("headerValue".equalsIgnoreCase(name)) {
          log.info("  property: {} = [REDACTED]", name);
        } else {
          log.info("  property: {} = {}", name, value);
        }
      }
    }
    log.info("Resolved property keys: {}", props.keySet());
    return props;
  }

  /** Checks if the SinpeService is enabled in the database configuration. */
  private boolean isEnabled(Map<String, String> props) {
    boolean enabled = "true".equalsIgnoreCase(props.get("isEnabled"));
    log.info("SinpeService isEnabled check: raw={}, resolved={}", props.get("isEnabled"), enabled);
    return enabled;
  }

  private Map<String, String> requireEnabledProperties() {
    Map<String, String> props = getServiceProperties();
    if (!isEnabled(props)) {
      throw new GeneralPlatformDomainRuleException(
          "error.msg.sinpe.service.disabled", "SinpeService is disabled in configuration");
    }
    return props;
  }

  /** Retrieves the base host URL from the database configuration. */
  private String getHost(Map<String, String> props) {
    String host = props.getOrDefault("host", "");
    log.info("SinpeService host resolved to: '{}'", host);
    return host;
  }

  /** Builds HTTP headers, injecting the custom API key header if configured in the database. */
  private HttpHeaders buildHeaders(Map<String, String> props) {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    String headerName = props.get("header");
    String headerValue = props.get("headerValue");
    if (headerName != null && !headerName.isBlank() && headerValue != null) {
      headers.set(headerName, headerValue);
      log.info("Custom API header applied: name='{}' (value redacted)", headerName);
    } else {
      log.info(
          "No custom API header configured (header={}, headerValue present={})",
          headerName,
          headerValue != null);
    }
    return headers;
  }

  public void createSubscription(SinpeSubscriptionRequest request) {
    log.info("createSubscription START");
    Map<String, String> props = requireEnabledProperties();
    String url = getHost(props) + "/subscription";
    log.info("createSubscription calling POST url={}", url);
    HttpEntity<SinpeSubscriptionRequest> entity = new HttpEntity<>(request, buildHeaders(props));
    try {
      String responseBody = restTemplate.postForObject(url, entity, String.class);
      log.info("createSubscription completed (responsePresent={})", responseBody != null);
      log.info("SINPE subscription created successfully");
    } catch (Exception e) {
      throw handleGatewayException("createSubscription", e, true);
    }
    log.info("createSubscription END");
  }

  public void editSubscription(SinpeSubscriptionEditRequest request) {
    log.info("editSubscription START");
    Map<String, String> props = requireEnabledProperties();
    String url = getHost(props) + "/subscription/edit";
    log.info("editSubscription calling POST url={}", url);
    HttpEntity<SinpeSubscriptionEditRequest> entity =
        new HttpEntity<>(request, buildHeaders(props));
    try {
      String responseBody = restTemplate.postForObject(url, entity, String.class);
      log.info("editSubscription completed (responsePresent={})", responseBody != null);
      log.info("SINPE subscription edited successfully");
    } catch (Exception e) {
      throw handleGatewayException("editSubscription", e, true);
    }
    log.info("editSubscription END");
  }

  public void deleteSubscription(String phoneNumber) {
    log.info("deleteSubscription START");
    Map<String, String> props = requireEnabledProperties();
    String host = getHost(props);
    String url = host + "/subscription/" + phoneNumber;
    log.info("deleteSubscription calling DELETE url={}/subscription/[REDACTED]", host);
    HttpEntity<Void> entity = new HttpEntity<>(buildHeaders(props));
    try {
      ResponseEntity<String> response =
          restTemplate.exchange(url, HttpMethod.DELETE, entity, String.class);
      log.info("deleteSubscription HTTP status={}", response.getStatusCode());
      log.info("SINPE subscription deleted successfully");
    } catch (Exception e) {
      throw handleGatewayException("deleteSubscription", e, true);
    }
    log.info("deleteSubscription END");
  }

  public String transferToPhone(SinpeTransferRequest request) {
    log.info("transferToPhone START");
    Map<String, String> props = requireEnabledProperties();
    String url = getHost(props) + "/transfer/account-to-phone";
    log.info("transferToPhone calling POST url={}", url);
    HttpEntity<SinpeTransferRequest> entity = new HttpEntity<>(request, buildHeaders(props));
    try {
      String response = restTemplate.postForObject(url, entity, String.class);
      log.info("transferToPhone completed (responsePresent={})", response != null);
      log.info("SINPE transfer processed successfully");
      log.info("transferToPhone END");
      return response;
    } catch (Exception e) {
      throw handleGatewayException("transferToPhone", e, true);
    }
  }

  /**
   * Consult details of a SINPE transaction using the receipt or reference number.
   *
   * @param referenceNumber The receipt number (e.g. 1162026072637383000000001161)
   * @return String JSON response from the external SINPE API
   */
  public String getTransactionDetail(String referenceNumber) {
    log.info("getTransactionDetail START referenceNumber={}", referenceNumber);
    Map<String, String> props = getServiceProperties();
    if (!isEnabled(props)) {
      log.warn(
          "SinpeService is disabled in c_external_service. Skipping getTransactionDetail for ref:"
              + " {}",
          referenceNumber);
      return null;
    }
    String url = getHost(props) + "/transfer/data/" + referenceNumber;
    log.info("getTransactionDetail calling GET url={}", url);
    HttpEntity<Void> entity = new HttpEntity<>(buildHeaders(props));
    try {
      ResponseEntity<String> response =
          restTemplate.exchange(url, HttpMethod.GET, entity, String.class);
      log.info(
          "getTransactionDetail HTTP status={}, responsePresent={}",
          response.getStatusCode(),
          response.getBody() != null);
      log.info("SINPE transaction details fetched successfully for ref: {}", referenceNumber);
      log.info("getTransactionDetail END referenceNumber={}", referenceNumber);
      return response.getBody();
    } catch (Exception e) {
      throw handleGatewayException("getTransactionDetail", e, false);
    }
  }

  public String getPhoneInfo(String phoneNumber) {
    log.info("getPhoneInfo START");
    Map<String, String> props = getServiceProperties();
    if (!isEnabled(props)) {
      log.warn("SinpeService is disabled in c_external_service. Skipping getPhoneInfo");
      return null;
    }
    String host = getHost(props);
    String url = host + "/phone/" + phoneNumber;
    log.info("getPhoneInfo calling GET url={}/phone/[REDACTED]", host);
    HttpEntity<Void> entity = new HttpEntity<>(buildHeaders(props));
    try {
      ResponseEntity<String> response =
          restTemplate.exchange(url, HttpMethod.GET, entity, String.class);
      log.info("getPhoneInfo HTTP status={}", response.getStatusCode());
      log.info("SINPE phone details fetched successfully");
      log.info("getPhoneInfo END");
      return response.getBody();
    } catch (Exception e) {
      throw handleGatewayException("getPhoneInfo", e, false);
    }
  }

  /**
   * Logs only non-sensitive diagnostic metadata (HTTP status, fixed error reason, exception class)
   * and returns an exception whose message and cause never carry raw gateway response bodies, URLs,
   * phone numbers, IBANs, or customer names.
   */
  private RuntimeException handleGatewayException(String operation, Exception e, boolean mutating) {
    ClassifiedError classified = classifyError(e);
    log.error(
        "SINPE gateway call failed: operation={}, reason={}, httpStatus={}, exceptionType={},"
            + " uncertainOutcome={}",
        operation,
        classified.reason(),
        classified.httpStatus(),
        e != null ? e.getClass().getSimpleName() : "unknown",
        mutating && classified.uncertain());

    if (mutating && classified.uncertain()) {
      return new SinpeGatewayUncertainOutcomeException(
          operation, classified.reason(), classified.httpStatus());
    }
    if (!classified.uncertain() && classified.httpStatus() != null) {
      return new SinpeGatewayRejectedException(
          operation, classified.reason(), classified.httpStatus());
    }
    if (!classified.uncertain()) {
      return new SinpeGatewayRejectedException(operation, classified.reason(), null);
    }
    if (classified.httpStatus() != null) {
      return new RuntimeException(
          String.format(
              "SINPE gateway error during %s (%s, HTTP %d)",
              operation, classified.reason(), classified.httpStatus()));
    }
    return new RuntimeException(
        String.format("SINPE gateway error during %s (%s)", operation, classified.reason()));
  }

  private static ClassifiedError classifyError(Exception e) {
    if (e instanceof HttpClientErrorException clientError) {
      return new ClassifiedError(
          "gateway_client_error", clientError.getStatusCode().value(), false);
    }
    if (e instanceof RestClientResponseException responseError) {
      int status = responseError.getStatusCode().value();
      boolean isClientError = responseError.getStatusCode().is4xxClientError();
      return new ClassifiedError(
          isClientError ? "gateway_client_error" : "gateway_server_error", status, !isClientError);
    }
    if (e instanceof ResourceAccessException accessException) {
      return classifyResourceAccess(accessException);
    }
    return new ClassifiedError("unexpected_gateway_error", null, true);
  }

  private static ClassifiedError classifyResourceAccess(ResourceAccessException e) {
    Throwable current = e.getCause();
    while (current != null) {
      if (current instanceof ConnectException
          || current instanceof UnknownHostException
          || current instanceof NoRouteToHostException) {
        return new ClassifiedError("gateway_unreachable", null, false);
      }
      if (current instanceof SSLHandshakeException) {
        return new ClassifiedError("gateway_tls_error", null, false);
      }
      if (current instanceof SocketTimeoutException timeout) {
        // Inspect the JDK timeout reason internally without ever exposing or logging it.
        String msg = timeout.getMessage();
        if (msg != null && msg.toLowerCase(Locale.ROOT).contains("connect timed out")) {
          return new ClassifiedError("gateway_connect_timeout", null, false);
        }
        return new ClassifiedError("gateway_read_timeout", null, true);
      }
      current = current.getCause();
    }
    return new ClassifiedError("gateway_io_error", null, true);
  }

  private record ClassifiedError(String reason, Integer httpStatus, boolean uncertain) {}
}
