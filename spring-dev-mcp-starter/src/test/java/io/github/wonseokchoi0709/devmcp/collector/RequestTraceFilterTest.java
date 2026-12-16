package io.github.wonseokchoi0709.devmcp.collector;

import io.github.wonseokchoi0709.devmcp.storage.BoundedTraceRingBuffer;
import io.github.wonseokchoi0709.devmcp.storage.CompletedTrace;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequestTraceFilterTest {

  private BoundedTraceRingBuffer ringBuffer;
  private RequestTraceFilter filter;

  @BeforeEach
  void setUp() {
    ringBuffer = new BoundedTraceRingBuffer(50);
    filter = new RequestTraceFilter(ringBuffer, 200, 3);
  }

  @AfterEach
  void tearDown() {
    RequestTraceContext.clear();
  }

  /**
   * - /dev-mcp, /actuator, 정적 리소스 요청은 필터링되지 않고 링 버퍼에 저장되지 않는지 검증
   */
  @Test
  void skipsExcludedPathsAndStaticAssets() throws Exception {
    List<String> excludedUris = List.of(
        "/dev-mcp/mcp",
        "/actuator/health",
        "/favicon.ico",
        "/error",
        "/assets/app.js",
        "/styles/main.CSS"
    );

    for (String uri : excludedUris) {
      MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
      MockHttpServletResponse response = new MockHttpServletResponse();
      filter.doFilter(request, response, new MockFilterChain());
    }

    assertThat(ringBuffer.getRecent(10, false)).isEmpty();
  }

  /**
   * - 일반 API 요청 중 실행된 SQL 이 수집되고 N+1 의심 여부 판별 후 링 버퍼에 저장되며 ThreadLocal 이 비워지는지 검증
   */
  @Test
  void recordsCompletedTraceWithNPlusOneDetectionAndClearsContext() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/orders");
    MockHttpServletResponse response = new MockHttpServletResponse();
    response.setStatus(200);

    FilterChain chain = (req, res) -> {
      RequestTraceContext ctx = RequestTraceContext.current();
      assertThat(ctx).isNotNull();

      ctx.recordSql(new CapturedSql("select * from orders", "OrderService.java:20", true, true, 1000L));
      for (int i = 0; i < 3; i++) {
        ctx.recordSql(new CapturedSql("select * from item where order_id = ?", "OrderService.java:25", true, true, 1001L + i));
      }
    };

    filter.doFilter(request, response, chain);

    // 필터 종료 후 ThreadLocal 정리 확인
    assertThat(RequestTraceContext.current()).isNull();

    List<CompletedTrace> traces = ringBuffer.getRecent(10, false);
    assertThat(traces).hasSize(1);

    CompletedTrace trace = traces.get(0);
    assertThat(trace.method()).isEqualTo("GET");
    assertThat(trace.uri()).isEqualTo("/api/orders");
    assertThat(trace.status()).isEqualTo(200);
    assertThat(trace.totalQueryCount()).isEqualTo(4);
    assertThat(trace.suspectedNPlusOnes()).hasSize(1);
    assertThat(trace.suspectedNPlusOnes().get(0).executionCount()).isEqualTo(3);
  }

  /**
   * - 컨트롤러에서 예외가 발생해도 finally 블록에서 그때까지 실행된 쿼리 내역을 저장하고 ThreadLocal 을 비우는지 검증
   */
  @Test
  void savesTraceAndClearsContextEvenWhenControllerThrowsException() {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/orders");
    MockHttpServletResponse response = new MockHttpServletResponse();
    response.setStatus(500);

    FilterChain failingChain = (req, res) -> {
      RequestTraceContext.current().recordSql(
          new CapturedSql("insert into orders (id) values (?)", "OrderService.java:40", true, false, 2000L)
      );
      throw new IllegalStateException("DB constraint error");
    };

    assertThatThrownBy(() -> filter.doFilter(request, response, failingChain))
        .isInstanceOf(IllegalStateException.class);

    assertThat(RequestTraceContext.current()).isNull();

    List<CompletedTrace> traces = ringBuffer.getRecent(10, false);
    assertThat(traces).hasSize(1);
    assertThat(traces.get(0).totalQueryCount()).isEqualTo(1);
  }
}