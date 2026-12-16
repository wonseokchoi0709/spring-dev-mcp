package io.github.wonseokchoi0709.devmcp.analyzer;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.wonseokchoi0709.devmcp.collector.CapturedSql;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class NPlusOneDetectorTest {

  private final NPlusOneDetector detector = new NPlusOneDetector();

  @Test
  @DisplayName("같은 SQL과 같은 호출 위치가 3회 이상 반복되면 N+1로 탐지한다")
  void detectNPlusOne() {
    List<CapturedSql> queries = List.of(
        sql("select * from orders", "OrderController.java:20"),
        sql("select * from item where order_id = ?", "OrderService.java:42"),
        sql("select * from   item\n where order_id = ?", "OrderService.java:42"), // 공백·개행이 달라도 정규화 후 동일 취급
        sql("select * from item where order_id = ?", "OrderService.java:42")
    );
    List<NPlusOneDetector.SuspectedNPlusOne> result = detector.detect(queries, 3);

    assertThat(result).hasSize(1);
    assertThat(result.get(0).callerLocation()).isEqualTo("OrderService.java:42");
    assertThat(result.get(0).executionCount()).isEqualTo(3);
    assertThat(result.get(0).normalizedSql()).isEqualTo("select * from item where order_id = ?");
  }

  @Test
  @DisplayName("같은 SQL이라도 호출 줄 번호가 달라 각각 3회 미만이면 N+1로 오탐하지 않는다")
  void doesNotFalsePositiveWhenSameSqlCalledFromDifferentLocations() {
    List<CapturedSql> queries = List.of(
        sql("select * from member where id = ?", "OrderService.java:15"),
        sql("select * from member where id = ?", "OrderService.java:15"),
        sql("select * from member where id = ?", "OrderService.java:40"),
        sql("select * from member where id = ?", "OrderService.java:40")
    );

    List<NPlusOneDetector.SuspectedNPlusOne> result = detector.detect(queries, 3);

    assertThat(result).isEmpty();
  }

  private CapturedSql sql(String rawSql, String location) {
    return new CapturedSql(
        rawSql,
        NPlusOneDetector.normalize(rawSql),
        location,
        true,
        true,
        System.currentTimeMillis()
    );
  }
}