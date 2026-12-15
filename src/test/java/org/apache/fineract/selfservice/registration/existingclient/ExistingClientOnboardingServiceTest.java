package org.apache.fineract.selfservice.registration.existingclient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.infrastructure.security.service.PlatformPasswordEncoder;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.portfolio.client.domain.ClientRepositoryWrapper;
import org.apache.fineract.selfservice.notification.SelfServiceNotificationEvent;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRegistration;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRegistrationRepository;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRequestType;
import org.apache.fineract.selfservice.registration.service.SelfServiceAuthorizationTokenService;
import org.apache.fineract.selfservice.registration.service.SelfServiceRegistrationWritePlatformService;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserClientMappingRepository;
import org.apache.fineract.selfservice.useradministration.service.AppSelfServiceUserReadPlatformService;
import org.apache.fineract.useradministration.domain.PasswordValidationPolicy;
import org.apache.fineract.useradministration.domain.PasswordValidationPolicyRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.env.Environment;

@ExtendWith(MockitoExtension.class)
class ExistingClientOnboardingServiceTest {

  private static final String EXTERNAL_ID = "TEST000000XX01";
  private static final String LOOKUP_ID = "0123456789abcdef0123456789abcdef";
  private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 14, 10, 0);
  private static final LocalDate BIRTH = LocalDate.of(1990, 5, 17);

  @Mock private ExistingClientLookupRepository lookupRepository;
  @Mock private SelfServiceRegistrationRepository registrationRepository;
  @Mock private ClientRepositoryWrapper clientRepository;
  @Mock private AppSelfServiceUserClientMappingRepository mappingRepository;
  @Mock private AppSelfServiceUserReadPlatformService appUserReadPlatformService;
  @Mock private PasswordValidationPolicyRepository policyRepository;
  @Mock private PlatformPasswordEncoder passwordEncoder;
  @Mock private SelfServiceAuthorizationTokenService tokenService;
  @Mock private SelfServiceRegistrationWritePlatformService writeService;
  @Mock private TransactionDateUtil transactionDateUtil;
  @Mock private ApplicationEventPublisher eventPublisher;
  @Mock private Environment env;
  @Mock private HttpServletRequest httpRequest;

  private ExistingClientOnboardingService service;

  @BeforeEach
  void setUp() {
    service =
        new ExistingClientOnboardingService(
            lookupRepository,
            new ExistingClientRateLimiter(),
            registrationRepository,
            clientRepository,
            mappingRepository,
            appUserReadPlatformService,
            policyRepository,
            passwordEncoder,
            tokenService,
            writeService,
            transactionDateUtil,
            eventPublisher,
            env);
    lenient().when(transactionDateUtil.getCurrentTenantLocalDateTime()).thenReturn(NOW);
    lenient()
        .when(env.getProperty(anyString(), eq(Integer.class), anyInt()))
        .thenAnswer(inv -> inv.getArgument(2));
    lenient().when(httpRequest.getRemoteAddr()).thenReturn("10.0.0.1");
    lenient().when(passwordEncoder.encode(any())).thenReturn("encoded");
  }

  private static ExistingClientRecord person(String email, String mobile) {
    return new ExistingClientRecord(
        7L, "000000042", 1, 300, "Juan Perez", "Juan", null, "Perez", null, email, mobile, BIRTH,
        null);
  }

  private static ExistingClientLookup lookup() {
    ExistingClientLookup lookup = new ExistingClientLookup();
    lookup.setToken(LOOKUP_ID);
    lookup.setClientId(7L);
    lookup.setCreatedAt(NOW.minusMinutes(1));
    lookup.setExpiresAt(NOW.plusMinutes(10));
    return lookup;
  }

  @Test
  void lookupAnswersMaskedProfileWithoutRawData() {
    when(lookupRepository.findClient(eq(EXTERNAL_ID), any()))
        .thenReturn(Optional.of(person("juan@example.com", "5512345678")));

    Map<String, Object> out =
        service.lookup(
            "{\"externalId\":\"" + EXTERNAL_ID.toLowerCase() + "\",\"accountNumber\":\"42\"}",
            httpRequest);

    assertThat(out.get("maskedName")).isEqualTo("JU** PE***");
    assertThat(out.get("maskedEmail")).isEqualTo("ju***@e***.com");
    assertThat(out.get("maskedMobile")).isEqualTo("******5678");
    assertThat(out.get("channels")).isEqualTo(List.of("email", "mobile"));
    assertThat(out.get("legalForm")).isEqualTo("PERSON");
    assertThat(out.toString()).doesNotContain("juan@example.com").doesNotContain("5512345678");
    verify(lookupRepository).insert(any());
  }

  @Test
  void accountNumberCandidatesIncludePaddedValue() {
    assertThat(ExistingClientOnboardingService.accountNumberCandidates("42"))
        .containsExactly("42", "000000042");
    assertThat(ExistingClientOnboardingService.accountNumberCandidates("000000042"))
        .containsExactly("000000042", "42");
  }

  @Test
  void lookupMismatchAndInactiveClientAnswerTheSame404() {
    when(lookupRepository.findClient(eq(EXTERNAL_ID), any())).thenReturn(Optional.empty());
    assertThatThrownBy(
            () ->
                service.lookup(
                    "{\"externalId\":\"" + EXTERNAL_ID + "\",\"accountNumber\":\"1\"}",
                    httpRequest))
        .isInstanceOfSatisfying(
            ExistingClientOnboardingException.class,
            e -> assertThat(e.getHttpStatus()).isEqualTo(404));

    ExistingClientRecord inactive =
        new ExistingClientRecord(
            7L, "1", 1, 600, "x", "x", null, "y", null, "a@b.mx", null, BIRTH, null);
    when(lookupRepository.findClient(eq(EXTERNAL_ID), any())).thenReturn(Optional.of(inactive));
    assertThatThrownBy(
            () ->
                service.lookup(
                    "{\"externalId\":\"" + EXTERNAL_ID + "\",\"accountNumber\":\"1\"}",
                    httpRequest))
        .isInstanceOfSatisfying(
            ExistingClientOnboardingException.class,
            e -> assertThat(e.getHttpStatus()).isEqualTo(404));
  }

  @Test
  void lookupRejectsAlreadyLinkedClient() {
    when(lookupRepository.findClient(eq(EXTERNAL_ID), any()))
        .thenReturn(Optional.of(person("a@b.mx", null)));
    when(mappingRepository.existsByClientId(7L)).thenReturn(true);
    assertThatThrownBy(
            () ->
                service.lookup(
                    "{\"externalId\":\"" + EXTERNAL_ID + "\",\"accountNumber\":\"1\"}",
                    httpRequest))
        .isInstanceOfSatisfying(
            ExistingClientOnboardingException.class,
            e ->
                assertThat(e.getErrorCode())
                    .isEqualTo(ExistingClientOnboardingException.ALREADY_LINKED));
    verify(lookupRepository, never()).insert(any());
  }

  @Test
  void lookupRejectsUnknownParameters() {
    assertThatThrownBy(() -> service.lookup("{\"externalId\":\"x\",\"pin\":\"1\"}", httpRequest))
        .isInstanceOfSatisfying(
            ExistingClientOnboardingException.class,
            e -> assertThat(e.getHttpStatus()).isEqualTo(400));
  }

  @Test
  void wrongBirthDateCountsAttemptsAndClosesTheLookup() {
    ExistingClientLookup lookup = lookup();
    when(lookupRepository.findByToken(LOOKUP_ID)).thenReturn(Optional.of(lookup));
    when(lookupRepository.findClientById(7L))
        .thenReturn(Optional.of(person("a@b.mx", "5512345678")));
    String body = "{\"lookupId\":\"" + LOOKUP_ID + "\",\"birthDate\":\"1991-01-01\"}";

    for (int remaining = 2; remaining >= 0; remaining--) {
      final int expected = remaining;
      assertThatThrownBy(() -> service.verify(body))
          .isInstanceOfSatisfying(
              ExistingClientOnboardingException.class,
              e -> assertThat(e.getDetails().get("attemptsRemaining")).isEqualTo(expected));
    }
    assertThat(lookup.isConsumed()).isTrue();
    verify(tokenService, never()).generateToken();
  }

  @Test
  void rightBirthDateSendsTheCodeToTheChosenChannel() {
    ExistingClientLookup lookup = lookup();
    when(lookupRepository.findByToken(LOOKUP_ID)).thenReturn(Optional.of(lookup));
    when(lookupRepository.findClientById(7L))
        .thenReturn(Optional.of(person("a@b.mx", "5512345678")));
    when(clientRepository.findOneWithNotFoundDetection(7L)).thenReturn(mock(Client.class));
    when(tokenService.generateToken()).thenReturn("123456");
    when(tokenService.calculateExpiry(NOW)).thenReturn(NOW.plusMinutes(10));
    SelfServiceRegistration saved = mock(SelfServiceRegistration.class);
    when(saved.getId()).thenReturn(77L);
    when(saved.getExpiresAt()).thenReturn(NOW.plusMinutes(10));
    when(registrationRepository.saveAndFlush(any())).thenReturn(saved);

    Map<String, Object> out =
        service.verify(
            "{\"lookupId\":\""
                + LOOKUP_ID
                + "\",\"birthDate\":\"1990-05-17\",\"channel\":\"mobile\"}");

    assertThat(out.get("channel")).isEqualTo("mobile");
    assertThat(out.get("maskedDestination")).isEqualTo("******5678");
    assertThat(out.get("codeExpiresInSeconds")).isEqualTo(600L);
    assertThat(lookup.isBirthDateVerified()).isTrue();
    assertThat(lookup.getRegistrationId()).isEqualTo(77L);
    assertThat(lookup.getSendCount()).isEqualTo(1);

    ArgumentCaptor<SelfServiceRegistration> captor =
        ArgumentCaptor.forClass(SelfServiceRegistration.class);
    verify(registrationRepository).saveAndFlush(captor.capture());
    assertThat(captor.getValue().getRequestType()).isEqualTo(SelfServiceRequestType.REGISTRATION);
    assertThat(captor.getValue().getUsername()).isEqualTo("xc-" + LOOKUP_ID);
    verify(eventPublisher).publishEvent(any(SelfServiceNotificationEvent.class));
  }

  @Test
  void resendIsBlockedDuringTheCooldown() {
    ExistingClientLookup lookup = lookup();
    lookup.setBirthDateVerified(true);
    lookup.setChannel("email");
    lookup.setRegistrationId(77L);
    lookup.setSendCount(1);
    lookup.setLastSentAt(NOW.minusSeconds(20));
    when(lookupRepository.findByToken(LOOKUP_ID)).thenReturn(Optional.of(lookup));
    when(lookupRepository.findClientById(7L)).thenReturn(Optional.of(person("a@b.mx", null)));

    assertThatThrownBy(() -> service.resend("{\"lookupId\":\"" + LOOKUP_ID + "\"}"))
        .isInstanceOfSatisfying(
            ExistingClientOnboardingException.class,
            e -> {
              assertThat(e.getHttpStatus()).isEqualTo(429);
              assertThat(e.getDetails().get("retryAfterSeconds")).isEqualTo(40L);
            });
  }

  @Test
  void wrongCodeCountsAttempts() {
    ExistingClientLookup lookup = lookup();
    lookup.setBirthDateVerified(true);
    lookup.setRegistrationId(77L);
    when(lookupRepository.findByToken(LOOKUP_ID)).thenReturn(Optional.of(lookup));
    when(registrationRepository.getRequestByIdAndAuthenticationToken(
            77L, "000000", SelfServiceRequestType.REGISTRATION))
        .thenReturn(null);

    assertThatThrownBy(
            () -> service.confirm("{\"lookupId\":\"" + LOOKUP_ID + "\",\"code\":\"000000\"}"))
        .isInstanceOfSatisfying(
            ExistingClientOnboardingException.class,
            e -> assertThat(e.getDetails().get("attemptsRemaining")).isEqualTo(4));
    assertThat(lookup.getCodeFailures()).isEqualTo(1);
  }

  @Test
  void confirmOpensTheCompletionWindow() {
    ExistingClientLookup lookup = lookup();
    lookup.setBirthDateVerified(true);
    lookup.setRegistrationId(77L);
    when(lookupRepository.findByToken(LOOKUP_ID)).thenReturn(Optional.of(lookup));
    when(lookupRepository.findClientById(7L))
        .thenReturn(Optional.of(person("a@b.mx", "5512345678")));
    SelfServiceRegistration registration = mock(SelfServiceRegistration.class);
    when(registration.isExpired(NOW)).thenReturn(false);
    when(registrationRepository.getRequestByIdAndAuthenticationToken(
            77L, "123456", SelfServiceRequestType.REGISTRATION))
        .thenReturn(registration);

    Map<String, Object> out =
        service.confirm("{\"lookupId\":\"" + LOOKUP_ID + "\",\"code\":\"123456\"}");

    assertThat(out.get("verified")).isEqualTo(true);
    assertThat(out.get("usernameRequired")).isEqualTo(false);
    assertThat(out.get("maskedUsername")).isEqualTo("******5678");
    assertThat(lookup.isCodeVerified()).isTrue();
    verify(registration).setExpiresAt(NOW.plusMinutes(30));
  }

  @Test
  void completeCreatesTheUserWithTheMobileOnFileAsUsername() {
    ExistingClientLookup lookup = lookup();
    lookup.setBirthDateVerified(true);
    lookup.setCodeVerified(true);
    lookup.setRegistrationId(77L);
    when(lookupRepository.findByToken(LOOKUP_ID)).thenReturn(Optional.of(lookup));
    when(lookupRepository.findClientById(7L))
        .thenReturn(Optional.of(person("a@b.mx", "+52 5512345678")));
    SelfServiceRegistration registration = mock(SelfServiceRegistration.class);
    when(registration.getId()).thenReturn(77L);
    when(registrationRepository.getRequestByIdAndAuthenticationToken(
            77L, "123456", SelfServiceRequestType.REGISTRATION))
        .thenReturn(registration);
    PasswordValidationPolicy policy = mock(PasswordValidationPolicy.class);
    when(policy.getRegex()).thenReturn("^.{12,50}$");
    when(policyRepository.findActivePasswordValidationPolicy()).thenReturn(policy);
    AppSelfServiceUser user = mock(AppSelfServiceUser.class);
    when(user.getId()).thenReturn(501L);
    when(writeService.createSelfServiceUser(anyString(), any())).thenReturn(user);
    String pw = "Valid-Pass-2026";

    Map<String, Object> out =
        service.complete(
            "{\"lookupId\":\"" + LOOKUP_ID + "\",\"code\":\"123456\",\"password\":\"" + pw + "\"}",
            httpRequest);

    assertThat(out.get("username")).isEqualTo("5512345678");
    assertThat(out.get("userId")).isEqualTo(501L);
    verify(registration).assignCredentials("5512345678", "encoded");
    ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
    verify(writeService).createSelfServiceUser(json.capture(), eq(httpRequest));
    assertThat(json.getValue()).contains("\"requestId\":77").contains("\"authenticationToken\"");
    assertThat(lookup.isConsumed()).isTrue();
  }

  @Test
  void completeRefusesBeforeTheCodeWasConfirmed() {
    ExistingClientLookup lookup = lookup();
    lookup.setBirthDateVerified(true);
    lookup.setRegistrationId(77L);
    when(lookupRepository.findByToken(LOOKUP_ID)).thenReturn(Optional.of(lookup));

    assertThatThrownBy(
            () ->
                service.complete(
                    "{\"lookupId\":\"" + LOOKUP_ID + "\",\"code\":\"123456\"}", httpRequest))
        .isInstanceOfSatisfying(
            ExistingClientOnboardingException.class,
            e -> assertThat(e.getHttpStatus()).isEqualTo(410));
    verify(writeService, never()).createSelfServiceUser(anyString(), any());
    verify(mappingRepository, never()).existsByClientId(anyLong());
  }
}
