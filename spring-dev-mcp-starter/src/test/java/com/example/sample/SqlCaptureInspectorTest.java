package com.example.sample;

import io.github.wonseokchoi0709.devmcp.collector.CapturedSql;
import io.github.wonseokchoi0709.devmcp.collector.RequestTraceContext;
import io.github.wonseokchoi0709.devmcp.collector.SqlCaptureInspector;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SqlCaptureInspectorTest {

  @AfterEach
  void tearDown() {
    RequestTraceContext.clear();
    TransactionSynchronizationManager.setActualTransactionActive(false);
    TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);
  }

  /**
   * - RequestTraceContext 가 없는 상태(배치, 서버 기동 등)에서 inspect() 호출 시 기록하지 않고 원본 SQL 만 반환하는지 검증
   */
  @Test
  void doesNotRecordWhenContextIsAbsent() {
    SqlCaptureInspector inspector = new SqlCaptureInspector("io.github.wonseokchoi0709.devmcp", null);

    String result = inspector.inspect("select 1");

    assertThat(result).isEqualTo("select 1");
    assertThat(RequestTraceContext.current()).isNull();
  }

  /**
   * - 요청 컨텍스트가 활성화된 상태에서 inspect() 호출 시 호출 파일명:줄번호와 트랜잭션 상태가 기록되는지 검증
   */
  @Test
  void recordsSqlWithCallerLocationAndTransactionState() {
    RequestTraceContext.start("GET", "/api/orders", 200);
    TransactionSynchronizationManager.setActualTransactionActive(true);
    TransactionSynchronizationManager.setCurrentTransactionReadOnly(true);

    // STARTER_PACKAGE_PREFIX("io.github.wonseokchoi0709.devmcp.")와 겹치지 않도록 테스트용 가상 패키지명 지정
    SqlCaptureInspector inspector = new SqlCaptureInspector("com.example.nonexistent", null);

    // 실제 호출 위치를 기록하기 위한 헬퍼 호출
    String sql = invokeInspectFromDummyCaller(inspector, "select * from orders where id = ?");

    assertThat(sql).isEqualTo("select * from orders where id = ?");

    List<CapturedSql> queries = RequestTraceContext.current().getQueries();
    assertThat(queries).hasSize(1);

    CapturedSql captured = queries.get(0);
    assertThat(captured.sql()).isEqualTo("select * from orders where id = ?");
    assertThat(captured.callerLocation()).startsWith("SqlCaptureInspectorTest.java:");
    assertThat(captured.transactionActive()).isTrue();
    assertThat(captured.readOnly()).isTrue();
  }

  /**
   * - 트랜잭션이 비활성 상태일 때 스레드에 readOnly 잔류값이 있어도 readOnly 가 false 로 기록되는지 검증
   */
  @Test
  void recordsReadOnlyFalseWhenTransactionIsInactive() {
    RequestTraceContext.start("GET", "/api/orders", 200);
    TransactionSynchronizationManager.setActualTransactionActive(false);
    TransactionSynchronizationManager.setCurrentTransactionReadOnly(true);

    SqlCaptureInspector inspector = new SqlCaptureInspector("", null);
    inspector.inspect("select 1");

    CapturedSql captured = RequestTraceContext.current().getQueries().get(0);
    assertThat(captured.transactionActive()).isFalse();
    assertThat(captured.readOnly()).isFalse();
  }

  /**
   * - 기존 등록된 delegate StatementInspector 가 SQL 을 변형할 경우 변형된 SQL 이 기록되는지 검증
   */
  @Test
  void delegatesToExistingInspectorFirstAndRecordsModifiedSql() {
    RequestTraceContext.start("GET", "/api/items", 200);
    StatementInspector delegate = sql -> sql + " /* trace_comment */";
    SqlCaptureInspector inspector = new SqlCaptureInspector("", delegate);

    String returned = inspector.inspect("select id from item");

    assertThat(returned).isEqualTo("select id from item /* trace_comment */");
    List<CapturedSql> queries = RequestTraceContext.current().getQueries();
    assertThat(queries).hasSize(1);
    assertThat(queries.get(0).sql()).isEqualTo("select id from item /* trace_comment */");
  }

  private String invokeInspectFromDummyCaller(SqlCaptureInspector inspector, String sql) {
    return inspector.inspect(sql);
  }
}