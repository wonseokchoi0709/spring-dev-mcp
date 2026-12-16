package io.github.wonseokchoi0709.devmcp.collector;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class RequestTraceContext {
  private static final ThreadLocal<RequestTraceContext> HOLDER = new ThreadLocal<>();
  private final String traceId;
  private final String method;
  private final String uri;
  private final long startTimeNano;
  private final int maxSqlCount;
  private final List<CapturedSql> queries = new ArrayList<>();
  private int totalQueryCount = 0;

  private RequestTraceContext(String method, String uri, int maxSqlCount) {
    this.traceId = UUID.randomUUID().toString().substring(0, 8);
    this.method = method;
    this.uri = uri;
    this.startTimeNano = System.nanoTime();
    this.maxSqlCount = maxSqlCount <= 0 ? 200 : maxSqlCount;
  }

  /**
   * . 새 인스턴스를 생성해 HOLDER.set() 후 반환
   */
  public static RequestTraceContext start(String method, String uri, int maxSqlCount) {
    RequestTraceContext context = new RequestTraceContext(method, uri, maxSqlCount);
    HOLDER.set(context);
    return context;
  }

  /**
   * . 현재 스레드의 RequestTraceContext를 반환
   */
  public static RequestTraceContext current() {
    return HOLDER.get();
  }

  /**
   * . 현재 스레드의 RequestTraceContext를 제거
   */
  public static void clear() {
    HOLDER.remove();
  }

  public void recordSql(CapturedSql sql) {
    totalQueryCount++;
    if (queries.size() < maxSqlCount) {
      queries.add(sql);
    }
  }

  public String getTraceId() { return traceId; }
  public String getMethod() { return method; }
  public String getUri() { return uri; }
  public long getStartTimeNano() { return startTimeNano; }
  public int getTotalQueryCount() { return totalQueryCount; }
  public boolean isTruncated() { return totalQueryCount > maxSqlCount; }
  public List<CapturedSql> getQueries() { return List.copyOf(queries); }
}