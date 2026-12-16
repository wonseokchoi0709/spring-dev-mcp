package io.github.wonseokchoi0709.devmcp.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SensitiveDataMaskerTest {

  private final SensitiveDataMasker masker = new SensitiveDataMasker();

  /**
   * - password, secret, key, token, credential 키워드가 대소문자 무관하게 포함된 키는 길이와 짧은 SHA-256 핑거프린트로 마스킹되는지 검증
   */
  @ParameterizedTest
  @ValueSource(strings = {
      "spring.datasource.password",
      "JWT_SECRET",
      "api.accessKey",
      "oauth.refresh_token",
      "aws.credentials.access"
  })
  void masksValuesForSensitiveKeys(String key) {
    assertThat(masker.isSensitiveKey(key)).isTrue();
    String masked = masker.mask(key, "super-sensitive-value");
    assertThat(masked).matches("\\*\\*\\*\\*\\*\\* \\(len=21, sha256:[0-9a-f]{8}\\)");
    assertThat(masked).doesNotContain("super-sensitive-value");
  }

  /**
   * - 같은 민감 값은 같은 핑거프린트를, 다른 민감 값이나 빈 문자열은 구분 가능한 길이/핑거프린트를 생성하는지 검증
   */
  @Test
  void producesDeterministicFingerprintForSensitiveValues() {
    String first = masker.mask("app.jwt.secret", "same-secret");
    String second = masker.mask("app.jwt.secret", "same-secret");
    String different = masker.mask("app.jwt.secret", "other-secret");
    String empty = masker.mask("app.jwt.secret", "");

    assertThat(first).isEqualTo(second);
    assertThat(first).isNotEqualTo(different);
    assertThat(empty).startsWith("****** (len=0, sha256:");
  }

  /**
   * - 일반 설정 키는 원본 값을 유지하고, 값이 null 인 경우 null 을 반환하는지 검증
   */
  @Test
  void keepsNonSensitiveValuesAndHandlesNull() {
    assertThat(masker.isSensitiveKey("spring.application.name")).isFalse();
    assertThat(masker.mask("spring.application.name", "sample-app")).isEqualTo("sample-app");
    assertThat(masker.mask("server.port", 8080)).isEqualTo("8080");
    assertThat(masker.mask("spring.datasource.password", null)).isNull();
  }

  /**
   * - 다양한 형식의 jdbc: URL 에서 계정, 호스트, 민감 파라미터가 마스킹되고 인메모리 H2 주소는 유지되는지 검증
   */
  @Test
  void masksCredentialsAndHostsInJdbcUrls() {
    assertThat(masker.mask("spring.datasource.url",
        "jdbc:mysql://user:pass@db.prod.internal:3306/mydb?useSSL=true"))
        .isEqualTo("jdbc:mysql://******/mydb?useSSL=true");

    assertThat(masker.mask("spring.datasource.url",
        "jdbc:postgresql://10.0.1.5:5432/orders?user=admin&password=secret&ssl=true"))
        .isEqualTo("jdbc:postgresql://******/orders?user=******&password=******&ssl=true");

    assertThat(masker.mask("spring.datasource.url",
        "jdbc:sqlserver://myhost:1433;databaseName=mydb;user=sa;password=123"))
        .isEqualTo("jdbc:sqlserver://******;databaseName=mydb;user=******;password=******");

    assertThat(masker.mask("spring.datasource.url",
        "jdbc:oracle:thin:scott/tiger@myhost:1521:orcl"))
        .isEqualTo("jdbc:oracle:thin:@******");

    assertThat(masker.mask("spring.datasource.url",
        "jdbc:oracle:thin:scott/tiger@//myhost:1521/orcl"))
        .isEqualTo("jdbc:oracle:thin://******/orcl");

    assertThat(masker.mask("spring.datasource.url",
        "jdbc:h2:mem:testdb;DB_CLOSE_DELAY=-1"))
        .isEqualTo("jdbc:h2:mem:testdb;DB_CLOSE_DELAY=-1");
  }
}
