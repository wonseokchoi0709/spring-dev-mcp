package io.github.wonseokchoi0709.devmcp.storage;

import io.github.wonseokchoi0709.devmcp.analyzer.NPlusOneDetector;
import io.github.wonseokchoi0709.devmcp.collector.CapturedSql;
import java.util.List;

public record CompletedTrace(
    String traceId, // 요청 아이디 (UUID.randonUUID().toString().substring(0, 8))
    String method, // HTTP 메서드 (GET, POST 등)
    String uri, // 요청 URI
    int status, // HTTP 응답 상태 코드 (200, 404 등)
    long durationMs, // 요청 처리 시간 (밀리초)
    int totalQueryCount, // 총 SQL 쿼리 실행 횟수
    boolean truncated, // SQL 쿼리 실행 횟수가 잘렸는지 여부
    List<CapturedSql> queries, // 수집된 쿼리 목록 (최대 200개)
    List<NPlusOneDetector.SuspectedNPlusOne> suspectedNPlusOnes, // 판별된 N+1 쿼리 목록
    long recordedAt // 기록된 시각 (밀리초)
) {
}