package io.github.wonseokchoi0709.devmcp.collector;

import io.github.wonseokchoi0709.devmcp.analyzer.NPlusOneDetector;
import io.github.wonseokchoi0709.devmcp.storage.BoundedTraceRingBuffer;
import io.github.wonseokchoi0709.devmcp.storage.CompletedTrace;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Locale;
import java.util.UUID;
import org.jspecify.annotations.NonNull;
import org.springframework.web.filter.OncePerRequestFilter;
import java.util.List;
import java.util.Set;

public class RequestTraceFilter extends OncePerRequestFilter {

  private static final List<String> EXCLUDED_PREFIXES = List.of(
      "/dev-mcp", "/actuator", "/webjars", "/swagger-ui", "/v3/api-docs"
  );
  private static final Set<String> EXCLUDED_EXACT_PATHS = Set.of(
      "/favicon.ico", "/error"
  );
  private static final Set<String> EXCLUDED_EXTENSIONS = Set.of(
      ".js", ".css", ".png", ".jpg", ".jpeg", ".gif", ".svg",
      ".ico", ".woff", ".woff2", ".ttf", ".map"
  );

  private final BoundedTraceRingBuffer ringBuffer; // 완료된 트레이스 보관 저장소
  private final int maxSqlPerRequest; // 단일 요청당 최대 SQL 수집 개수
  private final int nPlusOneThreshold; // N+1 의심 판별 반복 임계치

  public RequestTraceFilter(BoundedTraceRingBuffer ringBuffer, int maxSqlPerRequest,
      int nPlusOneThreshold) {
    this.ringBuffer = ringBuffer;
    this.maxSqlPerRequest = maxSqlPerRequest;
    this.nPlusOneThreshold = nPlusOneThreshold;
  }


  /**
   * - contextPath 를 제외한 경로가 EXCLUDED_EXACT_PATHS, EXCLUDED_PREFIXES, EXCLUDED_EXTENSIONS 에 해당하면 true 반환
   */
  @Override
  protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
    String path = extractApplicationPath(request);
    if (EXCLUDED_EXACT_PATHS.contains(path)) {
      return true;
    }

    for (String prefix : EXCLUDED_PREFIXES) {
      if (path.equals(prefix) || path.startsWith(prefix + "/")) {
        return true;
      }
    }

    String lowerPath = path.toLowerCase(Locale.ROOT);
    int lastDot = lowerPath.lastIndexOf('.');
    if (lastDot >= 0) {
      String ext = lowerPath.substring(lastDot);
      return EXCLUDED_EXTENSIONS.contains(ext);
    }
    return false;
  }

  /**
   * - 요청 진입 시 RequestTraceContext.start() 로 현재 스레드 컨텍스트를 초기화한다.
   * - filterChain.doFilter() 완료 후 NPlusOneDetector.detect() 로 N+1 의심 목록을 산출하고
   *   CompletedTrace 를 생성해 ringBuffer.add() 로 저장한다.
   * - 내부 finally 블록에서 RequestTraceContext.clear() 를 호출해 ThreadLocal 을 정리한다.
   */
  @Override
  protected void doFilterInternal(@NonNull HttpServletRequest request,
      @NonNull HttpServletResponse response,
      @NonNull FilterChain filterChain) throws ServletException, IOException {
    String method = request.getMethod();
    String uri = request.getRequestURI();
    long startedAt = System.currentTimeMillis();
    RequestTraceContext.start(method, uri, maxSqlPerRequest);
    try {
      filterChain.doFilter(request, response);
    } finally {
      try {
        RequestTraceContext context = RequestTraceContext.current();
        if (context != null) {
          long finishedAt = System.currentTimeMillis();
          long durationMs = Math.max(0L, finishedAt - startedAt);
          List<CapturedSql> queries = context.getQueries();
          List<NPlusOneDetector.SuspectedNPlusOne> suspected = NPlusOneDetector.detect(queries,
              nPlusOneThreshold);
          CompletedTrace trace = new CompletedTrace(
              UUID.randomUUID().toString().substring(0, 8),
              method,
              uri,
              response.getStatus(),
              durationMs,
              context.getTotalQueryCount(),
              context.isTruncated(),
              queries,
              suspected,
              finishedAt
          );
          ringBuffer.add(trace);
        }
      } finally {
        RequestTraceContext.clear();
      }
    }
  }

  private String extractApplicationPath(HttpServletRequest request) {
    String uri = request.getRequestURI();
    String contextPath = request.getContextPath();
    if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
      return uri.substring(contextPath.length());
    }
    return uri;
  }
}