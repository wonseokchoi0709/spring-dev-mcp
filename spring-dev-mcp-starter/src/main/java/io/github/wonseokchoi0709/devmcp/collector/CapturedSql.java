package io.github.wonseokchoi0709.devmcp.collector;

import static io.github.wonseokchoi0709.devmcp.analyzer.NPlusOneDetector.normalize;

public record CapturedSql(
    String sql, // 원본 SQL
    String normalizedSql, // 공백, 개행 등을 정규화한 SQL
    String callerLocation, // 호출한 자바 파일명과 줄 번호
    boolean transactionActive, // 트랜잭션 활성 여부
    boolean readOnly, // 읽기 전용 여부
    long timestamp // 실행 시각 (밀리초)
) {


  public CapturedSql(String sql,
      String callerLocation,
      boolean transactionActive,
      boolean readOnly,
      long timestamp) {
    this(sql, normalize(sql), callerLocation, transactionActive, readOnly, timestamp);
  }

  public String groupingKey() {
    return normalizedSql + "@" + callerLocation;
  }
}
