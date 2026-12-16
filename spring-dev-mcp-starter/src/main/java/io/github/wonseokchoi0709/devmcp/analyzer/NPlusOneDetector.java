package io.github.wonseokchoi0709.devmcp.analyzer;

import io.github.wonseokchoi0709.devmcp.collector.CapturedSql;
import java.util.List;
import java.util.stream.Collectors;

public class NPlusOneDetector {

  public record SuspectedNPlusOne(
      String normalizedSql, // 정규화된 SQL
      String callerLocation, // 호출한 자바 파일명과 줄 번호
      int executionCount // 실행 횟수
  ) {

  }

  /**
   * . 그룹화 키를 단순 SQL 문자열이 아니라 normalizedSql + '@' + callerLocation 으로 잡아 서로 다른 메서드에서 같은 쿼리를 호출한 경우와 루프 내 N+1을 구분한다
   *  실행횟수가 threshold 3 이상인 항목만 executionCount 내림차순으로 정렬해서 반환한다.
   */
  public static List<SuspectedNPlusOne> detect(List<CapturedSql> queries, int threshold) {
    if (queries == null || queries.isEmpty()) {
      return List.of();
    }
    return queries.stream()
        .collect(Collectors.groupingBy(
            CapturedSql::groupingKey,
            Collectors.counting()
        ))
        .entrySet().stream()
        .filter(e -> e.getValue() >= threshold)
        .sorted((e1, e2) -> Long.compare(e2.getValue(), e1.getValue()))
        .map(e -> {
          String key = e.getKey();
          int sep = key.lastIndexOf('@');
          String normalizedSql = key.substring(0, sep);
          String callerLocation = key.substring(sep + 1);
          return new SuspectedNPlusOne(normalizedSql, callerLocation, e.getValue().intValue());
        })
        .toList();
  }

  /**
   * . SQL 정규화 유틸리티 메서드
   */
  public static String normalize(String sql) {
    if (sql == null) {
      return "";
    }
    return sql.replaceAll("\\s+", " ").trim();
  }
}