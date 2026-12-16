package io.github.wonseokchoi0709.devmcp.autoconfigure;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "dev.mcp")
public class DevMcpProperties {

  /**
   * - 로컬 디버깅용 MCP 기능 활성화 여부 (기본값 false, 명시적으로 true 설정 시에만 동작)
   */
  private boolean enabled = false;

  /**
   * - StackWalker 가 SQL 호출 코드 위치를 찾을 때 우선 탐색할 사용자 기본 패키지명
   */
  private String basePackage = "";

  /**
   * - 메모리 저장소(BoundedTraceRingBuffer)에 보관할 최대 API 요청 기록 개수
   */
  private int maxTraces = 50;

  /**
   * - 단일 API 요청당 문자열로 보관할 최대 SQL 개수
   */
  private int maxSqlPerRequest = 200;

  /**
   * - 동일 SQL 및 호출 위치가 이 횟수 이상 반복되면 N+1 의심으로 판별
   */
  private int nPlusOneThreshold = 3;

  /**
   * - Spring Security 가 적용된 앱에서 /dev-mcp/** 전용 루프백 SecurityFilterChain 을 자동 등록할지 여부 (기본값 true)
   */
  private boolean securityAutoPermit = true;

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(boolean enabled) {
    this.enabled = enabled;
  }

  public String getBasePackage() {
    return basePackage;
  }

  public void setBasePackage(String basePackage) {
    this.basePackage = basePackage != null ? basePackage : "";
  }

  public int getMaxTraces() {
    return maxTraces;
  }

  public void setMaxTraces(int maxTraces) {
    this.maxTraces = maxTraces > 0 ? maxTraces : 50;
  }

  public int getMaxSqlPerRequest() {
    return maxSqlPerRequest;
  }

  public void setMaxSqlPerRequest(int maxSqlPerRequest) {
    this.maxSqlPerRequest = maxSqlPerRequest > 0 ? maxSqlPerRequest : 200;
  }

  public int getNPlusOneThreshold() {
    return nPlusOneThreshold;
  }

  public void setNPlusOneThreshold(int nPlusOneThreshold) {
    this.nPlusOneThreshold = nPlusOneThreshold > 0 ? nPlusOneThreshold : 3;
  }

  public boolean isSecurityAutoPermit() {
    return securityAutoPermit;
  }

  public void setSecurityAutoPermit(boolean securityAutoPermit) {
    this.securityAutoPermit = securityAutoPermit;
  }
}
