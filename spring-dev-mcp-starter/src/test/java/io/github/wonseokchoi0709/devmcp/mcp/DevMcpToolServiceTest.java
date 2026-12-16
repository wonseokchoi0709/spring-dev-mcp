package io.github.wonseokchoi0709.devmcp.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.wonseokchoi0709.devmcp.analyzer.NPlusOneDetector.SuspectedNPlusOne;
import io.github.wonseokchoi0709.devmcp.collector.CapturedSql;
import io.github.wonseokchoi0709.devmcp.security.SensitiveDataMasker;
import io.github.wonseokchoi0709.devmcp.storage.BoundedTraceRingBuffer;
import io.github.wonseokchoi0709.devmcp.storage.CompletedTrace;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.origin.Origin;
import org.springframework.boot.origin.OriginLookup;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

class DevMcpToolServiceTest {

  private BoundedTraceRingBuffer buffer;
  private StandardEnvironment environment;
  private DevMcpToolService toolService;

  @BeforeEach
  void setUp() {
    buffer = new BoundedTraceRingBuffer(10);
    environment = new StandardEnvironment();
    toolService = new DevMcpToolService(buffer, environment, new SensitiveDataMasker());
  }

  /**
   * - 최근 API 기록을 최신순으로 조회하고 onlySuspected=true 일 때 N+1 의심 기록만 필터링하는지 검증
   */
  @Test
  @SuppressWarnings("unchecked")
  void getRecentApiTracesReturnsLatestSummariesAndFiltersSuspected() {
    buffer.add(sampleTrace("trace-1", "/api/users", false));
    buffer.add(sampleTrace("trace-2", "/api/orders", true));
    buffer.add(sampleTrace("trace-3", "/api/health", false));

    Map<String, Object> all = toolService.getRecentApiTraces(10, false);
    assertThat(all.get("count")).isEqualTo(3);
    List<Map<String, Object>> allTraces = (List<Map<String, Object>>) all.get("traces");
    assertThat(allTraces).extracting(item -> item.get("traceId"))
        .containsExactly("trace-3", "trace-2", "trace-1");

    Map<String, Object> suspected = toolService.getRecentApiTraces(10, true);
    assertThat(suspected.get("count")).isEqualTo(1);
    List<Map<String, Object>> suspectedTraces = (List<Map<String, Object>>) suspected.get("traces");
    assertThat(suspectedTraces).hasSize(1);
    assertThat(suspectedTraces.get(0).get("traceId")).isEqualTo("trace-2");
    assertThat(suspectedTraces.get(0).get("hasSuspectedNPlusOne")).isEqualTo(true);
  }

  /**
   * - traceId 로 상세 조회 시 SQL 실행 순서, 트랜잭션 밖 쿼리 수, N+1 의심 내역을 정확히 반환하는지 검증
   */
  @Test
  @SuppressWarnings("unchecked")
  void inspectTraceDetailReturnsQueriesAndNPlusOneInfo() {
    buffer.add(sampleTrace("trace-99", "/api/orders", true));

    Map<String, Object> detail = toolService.inspectTraceDetail("trace-99");
    assertThat(detail.get("traceId")).isEqualTo("trace-99");
    assertThat(detail.get("queriesOutsideTransactionCount")).isEqualTo(1);

    List<Map<String, Object>> queries = (List<Map<String, Object>>) detail.get("queries");
    assertThat(queries).hasSize(2);
    assertThat(queries.get(0).get("sequence")).isEqualTo(1);
    assertThat(queries.get(0).get("transactionActive")).isEqualTo(true);
    assertThat(queries.get(1).get("sequence")).isEqualTo(2);
    assertThat(queries.get(1).get("transactionActive")).isEqualTo(false);

    assertThatThrownBy(() -> toolService.inspectTraceDetail("unknown-id"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Trace not found");
  }

  /**
   * - PropertySources 우선순위에 따라 최종 적용 출처와 밀려난 후보를 추적하고 Origin 및 민감정보 마스킹이 적용되는지 검증
   */
  @Test
  @SuppressWarnings("unchecked")
  void explainPropertyOriginTracksPriorityOriginAndMasksSensitiveValues() {
    environment.getPropertySources().addFirst(new OriginAwareMapPropertySource(
        "application-base.yml",
        Map.of(
            "app.timeout", "3000",
            "spring.datasource.password", "base-secret",
            "spring.datasource.url", "jdbc:mysql://user:pass@db.local:3306/app"
        ),
        Map.of(
            "app.timeout", origin("class path resource [application.yml] - 5:12"),
            "spring.datasource.password", origin("class path resource [application.yml] - 8:15"),
            "spring.datasource.url", origin("class path resource [application.yml] - 7:10")
        )
    ));
    environment.getPropertySources().addFirst(new OriginAwareMapPropertySource(
        "application-local.yml",
        Map.of(
            "app.timeout", "1000",
            "spring.datasource.password", "local-secret"
        ),
        Map.of(
            "app.timeout", origin("class path resource [application-local.yml] - 3:12"),
            "spring.datasource.password", origin("class path resource [application-local.yml] - 6:15")
        )
    ));

    Map<String, Object> timeoutResult = toolService.explainPropertyOrigin("app.timeout");
    assertThat(timeoutResult.get("found")).isEqualTo(true);
    assertThat(timeoutResult.get("effectiveValue")).isEqualTo("1000");
    assertThat(timeoutResult.get("effectiveSource")).isEqualTo("application-local.yml");
    assertThat(timeoutResult.get("effectiveOrigin"))
        .isEqualTo("class path resource [application-local.yml] - 3:12");

    List<Map<String, Object>> candidates = (List<Map<String, Object>>) timeoutResult.get("candidates");
    assertThat(candidates).hasSize(2);
    assertThat(candidates.get(0).get("active")).isEqualTo(true);
    assertThat(candidates.get(0).get("value")).isEqualTo("1000");
    assertThat(candidates.get(1).get("active")).isEqualTo(false);
    assertThat(candidates.get(1).get("value")).isEqualTo("3000");

    Map<String, Object> passwordResult = toolService.explainPropertyOrigin("spring.datasource.password");
    assertThat(passwordResult.get("masked")).isEqualTo(true);
    String effectivePw = (String) passwordResult.get("effectiveValue");
    assertThat(effectivePw).matches("\\*\\*\\*\\*\\*\\* \\(len=12, sha256:[0-9a-f]{8}\\)");
    assertThat(effectivePw).doesNotContain("local-secret");

    List<Map<String, Object>> pwCandidates = (List<Map<String, Object>>) passwordResult.get("candidates");
    assertThat(pwCandidates).hasSize(2);
    assertThat((String) pwCandidates.get(0).get("value"))
        .isEqualTo(effectivePw)
        .doesNotContain("local-secret");
    assertThat((String) pwCandidates.get(1).get("value"))
        .matches("\\*\\*\\*\\*\\*\\* \\(len=11, sha256:[0-9a-f]{8}\\)")
        .doesNotContain("base-secret")
        .isNotEqualTo(effectivePw);

    Map<String, Object> urlResult = toolService.explainPropertyOrigin("spring.datasource.url");
    assertThat(urlResult.get("effectiveValue")).isEqualTo("jdbc:mysql://******/app");
  }

  /**
   * - clearTraces 호출 시 저장소의 모든 기록이 비워지는지 검증
   */
  @Test
  void clearTracesEmptiesBuffer() {
    buffer.add(sampleTrace("trace-1", "/api/orders", true));

    Map<String, Object> cleared = toolService.clearTraces();
    assertThat(cleared.get("cleared")).isEqualTo(true);
    assertThat(toolService.getRecentApiTraces(10, false).get("count")).isEqualTo(0);
  }

  private CompletedTrace sampleTrace(String traceId, String uri, boolean suspected) {
    List<CapturedSql> queries = List.of(
        new CapturedSql("select * from orders", "OrderService.java:20", true, true, 1000L),
        new CapturedSql("select * from item where order_id = ?", "OrderController.java:35", false, false, 1005L)
    );
    List<SuspectedNPlusOne> suspectedList = suspected
        ? List.of(new SuspectedNPlusOne("select * from item where order_id = ?", "OrderController.java:35", 5))
        : List.of();
    return new CompletedTrace(
        traceId, "GET", uri, 200, 42L, queries.size(), false, queries, suspectedList, 2000L
    );
  }

  private Origin origin(String text) {
    return new Origin() {
      @Override
      public String toString() {
        return text;
      }
    };
  }

  private static class OriginAwareMapPropertySource extends MapPropertySource
      implements OriginLookup<String> {

    private final Map<String, Origin> origins;

    OriginAwareMapPropertySource(String name, Map<String, Object> source, Map<String, Origin> origins) {
      super(name, source);
      this.origins = origins;
    }

    @Override
    public Origin getOrigin(String key) {
      return origins.get(key);
    }
  }
}
