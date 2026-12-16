package io.github.wonseokchoi0709.devmcp.collector;

import java.lang.StackWalker.StackFrame;
import java.util.List;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import java.util.Set;
import org.springframework.transaction.support.TransactionSynchronizationManager;

public class SqlCaptureInspector implements StatementInspector {

  private static final String STARTER_PACKAGE_PREFIX = "io.github.wonseokchoi0709.devmcp.";
  private static final Set<String> FRAMEWORK_PREFIXES = Set.of(
      "java.", "javax.", "jakarta.", "sun.", "jdk.",
      "org.hibernate.", "org.springframework.", "org.junit.",
      "com.zaxxer.", "org.h2.", "com.mysql.", "org.postgresql.", "oracle.jdbc."
  );
  private static final StackWalker STACK_WALKER = StackWalker.getInstance();

  private final String basePackage; // 추적 기준 사용자 기본 패키지 (예: "com.example.demo.")
  private final StatementInspector delegate; // 기존 등록된 StatementInspector (없으면 null)

  public SqlCaptureInspector(String basePackage, StatementInspector delegate) {
    this.basePackage = normalizeBasePackage(basePackage);
    this.delegate = delegate;
  }

  /**
   * - delegate 가 있으면 delegate.inspect(sql) 을 먼저 실행해 반환된 SQL 을 사용한다.
   * - SQL 이 비어 있거나 RequestTraceContext.current() 가 null 이면 기록하지 않고 반환한다.
   * - StackWalker 로 호출 코드 위치(파일명:줄번호)를 찾고 트랜잭션 활성/읽기전용 상태를 조회해
   *   CapturedSql 을 생성한 뒤 RequestTraceContext.recordSql() 로 적재한다.
   */
  @Override
  public String inspect(String sql) {
    String effectiveSql = (delegate != null) ? delegate.inspect(sql) : sql;
    RequestTraceContext context = RequestTraceContext.current();
    if (effectiveSql == null || effectiveSql.isBlank() || context == null) {
      return effectiveSql;
    }
    String callerLocation = resolveCallerLocation();
    boolean transactionActive = TransactionSynchronizationManager.isActualTransactionActive();
    boolean readOnly = transactionActive && TransactionSynchronizationManager.isCurrentTransactionReadOnly();
    context.recordSql(
        new CapturedSql(effectiveSql, callerLocation, transactionActive, readOnly, System.currentTimeMillis())
    );
    return effectiveSql;
  }

  /**
   * - 현재 호출 스택에서 라이브러리 내부 코드와 스프링 프록시 클래스를 제외하고 순회한다.
   * - basePackage 가 지정되어 있으면 해당 패키지에서 가장 먼저 만나는 코드 위치(파일명:줄번호)를 반환한다.
   * - 지정되지 않았거나 못 찾으면 자바·스프링·하이버네이트 등을 제외한 첫 사용자 코드 위치를 반환한다.
   */
  private String resolveCallerLocation() {
    return STACK_WALKER.walk(frames -> {
      List<StackFrame> candidates = frames
          .filter(frame -> !isExcludedFrame(frame.getClassName()))
          .toList();
      if (!basePackage.isEmpty()) {
        for (StackWalker.StackFrame frame : candidates) {
          if (frame.getClassName().startsWith(basePackage) && frame.getLineNumber() > 0) {
            return formatLocation(frame);
          }
        }
      }

      for (StackWalker.StackFrame frame : candidates) {
        if (!isFrameworkClass(frame.getClassName()) && frame.getLineNumber() > 0) {
          return formatLocation(frame);
        }
      }
      return "unknown";
    });
  }

  private boolean isExcludedFrame(String className) {
    return className.startsWith(STARTER_PACKAGE_PREFIX)
        || className.contains("$$SpringCGLIB$$")
        || className.contains("$$EnhancerBySpringCGLIB$$")
        || className.contains("$Proxy");
  }

  private boolean isFrameworkClass(String className) {
    for (String prefix : FRAMEWORK_PREFIXES) {
      if (className.startsWith(prefix)) {
        return true;
      }
    }
    return false;
  }

  private String formatLocation(StackWalker.StackFrame frame) {
    String fileName = frame.getFileName();
    if (fileName == null || fileName.isBlank()) {
      String className = frame.getClassName();
      int lastDot = className.lastIndexOf('.');
      String simpleName = (lastDot >= 0) ? className.substring(lastDot + 1) : className;
      fileName = simpleName + ".java";
    }
    return fileName + ":" + frame.getLineNumber();
  }

  private static String normalizeBasePackage(String raw) {
    if (raw == null || raw.isBlank()) {
      return "";
    }
    String trimmed = raw.trim();
    return trimmed.endsWith(".") ? trimmed : trimmed + ".";
  }
}