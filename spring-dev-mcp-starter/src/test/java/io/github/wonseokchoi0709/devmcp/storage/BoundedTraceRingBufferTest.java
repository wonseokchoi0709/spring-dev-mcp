package io.github.wonseokchoi0709.devmcp.storage;

import io.github.wonseokchoi0709.devmcp.analyzer.NPlusOneDetector;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class BoundedTraceRingBufferTest {

  @Test
  @DisplayName("20개 스레드가 동시에 500건을 추가해도 버퍼 크기는 50개로 유지된다")
  void maintainsCapacityUnderConcurrentWrites() throws InterruptedException {
    BoundedTraceRingBuffer buffer = new BoundedTraceRingBuffer(50);
    int threadCount = 20;
    int totalRequests = 500;

    ExecutorService executor = Executors.newFixedThreadPool(threadCount);
    CountDownLatch readyLatch = new CountDownLatch(threadCount);
    CountDownLatch startLatch = new CountDownLatch(1);
    CountDownLatch doneLatch = new CountDownLatch(totalRequests);
    AtomicInteger sequence = new AtomicInteger(0);

    for (int i = 0; i < totalRequests; i++) {
      executor.submit(() -> {
        readyLatch.countDown();
        try {
          startLatch.await(); // 모든 워커 스레드가 준비될 때까지 대기 후 동시 출발
          int seq = sequence.incrementAndGet();
          buffer.add(trace("trace-" + seq, false));
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        } finally {
          doneLatch.countDown();
        }
      });
    }

    readyLatch.await(5, TimeUnit.SECONDS);
    startLatch.countDown(); // 동시 실행 시작
    boolean completed = doneLatch.await(10, TimeUnit.SECONDS);
    executor.shutdown();

    assertThat(completed).isTrue();
    List<CompletedTrace> recent = buffer.getRecent(100, false);
    assertThat(recent).hasSize(50);
    assertThat(recent)
        .extracting(CompletedTrace::traceId)
        .doesNotHaveDuplicates();
  }

  @Test
  @DisplayName("용량(50개)을 초과하면 가장 오래된 기록부터 제거되고 최신순으로 조회된다")
  void evictsOldestTracesAndReturnsNewestFirst() {
    BoundedTraceRingBuffer buffer = new BoundedTraceRingBuffer(50);

    for (int i = 1; i <= 60; i++) {
      buffer.add(trace("trace-" + i, i % 10 == 0)); // 10, 20, 30, 40, 50, 60만 N+1 의심
    }

    // 전체 조회: 1~10번은 밀려나고 60번부터 최신순으로 50개 존재
    List<CompletedTrace> allRecent = buffer.getRecent(50, false);
    assertThat(allRecent).hasSize(50);
    assertThat(allRecent.get(0).traceId()).isEqualTo("trace-60");
    assertThat(allRecent.get(49).traceId()).isEqualTo("trace-11");
    assertThat(buffer.findById("trace-10")).isEmpty();

    // onlySuspected = true 필터링: 10번은 이미 밀려났으므로 60, 50, 40만 반환
    List<CompletedTrace> suspectedOnly = buffer.getRecent(3, true);
    assertThat(suspectedOnly)
        .extracting(CompletedTrace::traceId)
        .containsExactly("trace-60", "trace-50", "trace-40");
  }

  private CompletedTrace trace(String traceId, boolean hasNPlusOne) {
    List<NPlusOneDetector.SuspectedNPlusOne> suspected = hasNPlusOne
        ? List.of(new NPlusOneDetector.SuspectedNPlusOne("select 1", "OrderService.java:42", 3))
        : List.of();

    return new CompletedTrace(
        traceId,
        "GET",
        "/api/orders",
        200,
        15L,
        hasNPlusOne ? 4 : 1,
        false,
        List.of(),
        suspected,
        System.currentTimeMillis()
    );
  }
}