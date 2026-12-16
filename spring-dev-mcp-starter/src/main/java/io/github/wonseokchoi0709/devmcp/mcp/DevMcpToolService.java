package io.github.wonseokchoi0709.devmcp.mcp;

import io.github.wonseokchoi0709.devmcp.analyzer.NPlusOneDetector.SuspectedNPlusOne;
import io.github.wonseokchoi0709.devmcp.collector.CapturedSql;
import io.github.wonseokchoi0709.devmcp.security.SensitiveDataMasker;
import io.github.wonseokchoi0709.devmcp.storage.BoundedTraceRingBuffer;
import io.github.wonseokchoi0709.devmcp.storage.CompletedTrace;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.boot.origin.Origin;
import org.springframework.boot.origin.OriginLookup;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;

public class DevMcpToolService {

  private static final int DEFAULT_TRACE_LIMIT = 10;
  private static final int MAX_TRACE_LIMIT = 100;

  private final BoundedTraceRingBuffer traceBuffer;
  private final ConfigurableEnvironment environment;
  private final SensitiveDataMasker sensitiveDataMasker;

  public DevMcpToolService(
      BoundedTraceRingBuffer traceBuffer,
      ConfigurableEnvironment environment,
      SensitiveDataMasker sensitiveDataMasker) {
    this.traceBuffer = Objects.requireNonNull(traceBuffer, "traceBuffer must not be null");
    this.environment = Objects.requireNonNull(environment, "environment must not be null");
    this.sensitiveDataMasker = Objects.requireNonNull(
        sensitiveDataMasker, "sensitiveDataMasker must not be null");
  }

  /**
   * - 최근 API 실행 기록을 최신순으로 조회해 요약 목록으로 반환한다.
   * - limit 이 0 이하이면 기본값(10)을 사용하고, onlySuspected 가 true 면 N+1 의심 요청만 추린다.
   */
  public Map<String, Object> getRecentApiTraces(int limit, boolean onlySuspected) {
    int effectiveLimit = normalizeLimit(limit);
    List<CompletedTrace> traces = traceBuffer.getRecent(effectiveLimit, onlySuspected);

    List<Map<String, Object>> summaries = new ArrayList<>(traces.size());
    for (CompletedTrace trace : traces) {
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("traceId", trace.traceId());
      item.put("method", trace.method());
      item.put("uri", trace.uri());
      item.put("status", trace.status());
      item.put("durationMs", trace.durationMs());
      item.put("totalQueryCount", trace.totalQueryCount());
      item.put("truncated", trace.truncated());
      item.put("suspectedNPlusOneCount", trace.suspectedNPlusOnes().size());
      item.put("hasSuspectedNPlusOne", !trace.suspectedNPlusOnes().isEmpty());
      item.put("recordedAt", trace.recordedAt());
      summaries.add(item);
    }

    Map<String, Object> result = new LinkedHashMap<>();
    result.put("count", summaries.size());
    result.put("onlySuspected", onlySuspected);
    result.put("traces", summaries);
    return result;
  }

  /**
   * - traceId 로 단건 요청 기록을 찾아 전체 SQL 순서, 호출 위치, 트랜잭션 상태, N+1 의심 목록을 반환한다.
   * - traceId 가 비어 있거나 일치하는 기록이 없으면 IllegalArgumentException 을 던진다.
   */
  public Map<String, Object> inspectTraceDetail(String traceId) {
    if (traceId == null || traceId.isBlank()) {
      throw new IllegalArgumentException("traceId must not be blank");
    }

    CompletedTrace trace = traceBuffer.findById(traceId.trim())
        .orElseThrow(() -> new IllegalArgumentException("Trace not found: " + traceId));

    List<Map<String, Object>> suspectedList = new ArrayList<>(trace.suspectedNPlusOnes().size());
    for (SuspectedNPlusOne suspected : trace.suspectedNPlusOnes()) {
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("normalizedSql", suspected.normalizedSql());
      item.put("callerLocation", suspected.callerLocation());
      item.put("executionCount", suspected.executionCount());
      suspectedList.add(item);
    }

    List<Map<String, Object>> queryList = new ArrayList<>(trace.queries().size());
    int outsideTxCount = 0;
    int sequence = 1;
    for (CapturedSql query : trace.queries()) {
      if (!query.transactionActive()) {
        outsideTxCount++;
      }
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("sequence", sequence++);
      item.put("sql", query.sql());
      item.put("normalizedSql", query.normalizedSql());
      item.put("callerLocation", query.callerLocation());
      item.put("transactionActive", query.transactionActive());
      item.put("readOnly", query.readOnly());
      item.put("timestamp", query.timestamp());
      queryList.add(item);
    }

    Map<String, Object> result = new LinkedHashMap<>();
    result.put("traceId", trace.traceId());
    result.put("method", trace.method());
    result.put("uri", trace.uri());
    result.put("status", trace.status());
    result.put("durationMs", trace.durationMs());
    result.put("totalQueryCount", trace.totalQueryCount());
    result.put("capturedQueryCount", trace.queries().size());
    result.put("truncated", trace.truncated());
    result.put("queriesOutsideTransactionCount", outsideTxCount);
    result.put("suspectedNPlusOnes", suspectedList);
    result.put("queries", queryList);
    result.put("recordedAt", trace.recordedAt());
    return result;
  }

  /**
   * - Spring Environment 의 PropertySources 를 우선순위 순서대로 순회해 설정값의 최종 출처와 밀려난 후보들을 조회한다.
   * - 모든 값에는 SensitiveDataMasker 를 적용해 비밀번호, 토큰, JDBC URL 계정·호스트 노출을 방지한다.
   */
  public Map<String, Object> explainPropertyOrigin(String propertyKey) {
    if (propertyKey == null || propertyKey.isBlank()) {
      throw new IllegalArgumentException("propertyKey must not be blank");
    }

    String key = propertyKey.trim();
    List<Map<String, Object>> candidates = new ArrayList<>();
    String effectiveSource = null;
    String effectiveOrigin = null;

    for (PropertySource<?> propertySource : environment.getPropertySources()) {
      if (!propertySource.containsProperty(key)) {
        continue;
      }

      Object rawValue = propertySource.getProperty(key);
      String maskedValue = sensitiveDataMasker.mask(key, rawValue);
      Origin origin = OriginLookup.getOrigin(propertySource, key);
      String originText = origin != null ? origin.toString() : null;
      boolean active = candidates.isEmpty();

      if (active) {
        effectiveSource = propertySource.getName();
        effectiveOrigin = originText;
      }

      Map<String, Object> candidate = new LinkedHashMap<>();
      candidate.put("priority", candidates.size() + 1);
      candidate.put("sourceName", propertySource.getName());
      candidate.put("value", maskedValue);
      candidate.put("origin", originText);
      candidate.put("active", active);
      candidates.add(candidate);
    }

    String resolvedRaw = environment.getProperty(key);
    String effectiveValue = sensitiveDataMasker.mask(key, resolvedRaw);
    boolean found = !candidates.isEmpty() || resolvedRaw != null;

    Map<String, Object> result = new LinkedHashMap<>();
    result.put("propertyKey", key);
    result.put("found", found);
    result.put("masked", sensitiveDataMasker.isSensitiveKey(key));
    result.put("effectiveValue", effectiveValue);
    result.put("effectiveSource", effectiveSource);
    result.put("effectiveOrigin", effectiveOrigin);
    result.put("candidates", candidates);
    return result;
  }

  /**
   * - 저장소에 누적된 모든 API 추적 기록을 초기화한다.
   */
  public Map<String, Object> clearTraces() {
    traceBuffer.clear();
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("cleared", true);
    result.put("message", "All recorded traces have been cleared.");
    return result;
  }

  private int normalizeLimit(int limit) {
    if (limit <= 0) {
      return DEFAULT_TRACE_LIMIT;
    }
    return Math.min(limit, MAX_TRACE_LIMIT);
  }
}
