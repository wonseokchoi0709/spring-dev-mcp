package io.github.wonseokchoi0709.devmcp.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SensitiveDataMasker {

  public static final String MASKED_VALUE = "******";
  private static final int FINGERPRINT_BYTES = 4;

  private static final List<String> SENSITIVE_KEY_KEYWORDS = List.of(
      "password", "secret", "key", "token", "credential"
  );

  // jdbc:subprotocol://[user:pass@]host[:port]... 형태의 계정 및 호스트 구간 매칭
  private static final Pattern JDBC_AUTHORITY_PATTERN = Pattern.compile(
      "(jdbc:(?:[a-zA-Z0-9_.-]+:)+)(?:(?:(?!//)[^;@])+@)?(//)([^/?;]+)",
      Pattern.CASE_INSENSITIVE
  );

  // jdbc:oracle:thin:[user/pass]@host:port... 형태의 계정 및 호스트 구간 매칭
  private static final Pattern JDBC_AT_HOST_PATTERN = Pattern.compile(
      "(jdbc:(?:[a-zA-Z0-9_.-]+:)+)([^;@]*)@([^/?;]+)",
      Pattern.CASE_INSENSITIVE
  );

  // JDBC URL 쿼리 또는 세미콜론 파라미터에 포함된 민감 정보 매칭
  private static final Pattern JDBC_SENSITIVE_PARAM_PATTERN = Pattern.compile(
      "([?&;])(user|username|password|passwd|pwd|secret|token|key|credential)=([^&;]*)",
      Pattern.CASE_INSENSITIVE
  );

  /**
   * - 키 이름에 민감 키워드가 포함되면 길이와 짧은 SHA-256 핑거프린트를 함께 마스킹해 반환한다.
   * - 값이 jdbc: 로 시작하는 DB URL 이면 계정, 호스트, 민감 파라미터를 마스킹한다.
   * - 값이 null 이면 null 을 그대로 반환한다.
   */
  public String mask(String key, Object rawValue) {
    if (rawValue == null) {
      return null;
    }
    String value = String.valueOf(rawValue);
    if (isSensitiveKey(key)) {
      return formatMaskedWithFingerprint(value);
    }
    if (value.toLowerCase(Locale.ROOT).startsWith("jdbc:")) {
      return maskJdbcUrl(value);
    }
    return value;
  }

  /**
   * - 민감 값의 원문은 숨기고 길이와 SHA-256 앞 8자리 해시(핑거프린트)만 반환한다.
   */
  private String formatMaskedWithFingerprint(String value) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
      String shortHash = HexFormat.of().formatHex(hash, 0, FINGERPRINT_BYTES);
      return MASKED_VALUE + " (len=" + value.length() + ", sha256:" + shortHash + ")";
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 algorithm is not available", e);
    }
  }

  /**
   * - 키 이름을 소문자로 변환해 password, secret, key, token, credential 포함 여부를 판별한다.
   */
  public boolean isSensitiveKey(String key) {
    if (key == null || key.isBlank()) {
      return false;
    }
    String lowerKey = key.toLowerCase(Locale.ROOT);
    for (String keyword : SENSITIVE_KEY_KEYWORDS) {
      if (lowerKey.contains(keyword)) {
        return true;
      }
    }
    return false;
  }

  /**
   * - jdbc: URL 에서 // 뒤의 계정·호스트 구간 또는 @ 기반 호스트 구간을 ****** 로 치환한다.
   * - URL 쿼리/세미콜론 파라미터에 포함된 계정 및 비밀번호 값도 함께 마스킹한다.
   */
  public String maskJdbcUrl(String jdbcUrl) {
    if (jdbcUrl == null || jdbcUrl.isBlank()) {
      return jdbcUrl;
    }
    String masked = jdbcUrl;

    Matcher authorityMatcher = JDBC_AUTHORITY_PATTERN.matcher(masked);
    if (authorityMatcher.find()) {
      masked = authorityMatcher.replaceFirst(
          Matcher.quoteReplacement(authorityMatcher.group(1) + authorityMatcher.group(2) + MASKED_VALUE)
      );
    } else {
      Matcher atHostMatcher = JDBC_AT_HOST_PATTERN.matcher(masked);
      if (atHostMatcher.find()) {
        masked = atHostMatcher.replaceFirst(
            Matcher.quoteReplacement(atHostMatcher.group(1) + "@" + MASKED_VALUE)
        );
      }
    }

    return JDBC_SENSITIVE_PARAM_PATTERN.matcher(masked).replaceAll("$1$2=" + MASKED_VALUE);
  }
}
