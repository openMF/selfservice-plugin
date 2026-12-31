package org.apache.fineract.selfservice.registration.existingclient;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ExistingClientMaskerTest {

  @Test
  void masksEachWordKeepingTwoLetters() {
    assertThat(ExistingClientMasker.maskName("Juan Perez de la Rosa"))
        .isEqualTo("JU** PE*** D* L* RO**");
  }

  @Test
  void masksBlankName() {
    assertThat(ExistingClientMasker.maskName("  ")).isEmpty();
    assertThat(ExistingClientMasker.maskName(null)).isEmpty();
  }

  @Test
  void masksEmailKeepingTopLevelDomain() {
    assertThat(ExistingClientMasker.maskEmail("Juan.Perez@Example.com"))
        .isEqualTo("ju***@e***.com");
    assertThat(ExistingClientMasker.maskEmail("a@b.mx")).isEqualTo("a***@b***.mx");
    assertThat(ExistingClientMasker.maskEmail("broken")).isEqualTo("***");
    assertThat(ExistingClientMasker.maskEmail(null)).isNull();
  }

  @Test
  void masksSupplementaryCharactersWithoutSplittingThem() {
    assertThat(ExistingClientMasker.maskName("A𐐀B 𐐀"))
        .isEqualTo("A𐐀* 𐐀*");
    assertThat(ExistingClientMasker.maskEmail("a𐐨b@𐐨example.com"))
        .isEqualTo("a𐐨***@𐐨***.com");
  }

  @Test
  void masksMobileKeepingLastFourDigits() {
    assertThat(ExistingClientMasker.maskMobile("+52 55 1234 5678")).isEqualTo("******5678");
    assertThat(ExistingClientMasker.maskMobile("123")).isEqualTo("***");
    assertThat(ExistingClientMasker.maskMobile("")).isNull();
  }

  @Test
  void usernameIsTheLastTenDigits() {
    assertThat(ExistingClientMasker.usernameFromMobile("+52 55 1234 5678")).isEqualTo("5512345678");
    assertThat(ExistingClientMasker.usernameFromMobile("12345")).isNull();
  }
}
