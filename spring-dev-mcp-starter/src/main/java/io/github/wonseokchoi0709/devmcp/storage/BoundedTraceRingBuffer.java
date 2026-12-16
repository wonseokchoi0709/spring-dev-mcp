package io.github.wonseokchoi0709.devmcp.storage;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

public class BoundedTraceRingBuffer {

  private final int capacity;
  private final Deque<CompletedTrace> buffer;
  private final ReadWriteLock lock = new ReentrantReadWriteLock();


  public BoundedTraceRingBuffer() {
    this(50);
  }

  public BoundedTraceRingBuffer(int capacity) {
    if (capacity <= 0) {
      throw new IllegalArgumentException("capacity must be positive");
    }
    this.capacity = capacity;
    this.buffer = new ArrayDeque<>(capacity);
  }

  /**
   * . writeLock 획득 후 buffer.size() >= capacity 면 buffer.removeFirst() 로 가장 오래된 기록을 버리고
   *   buffer.addLast(trace) 로 새로운 기록을 추가한다.
   */
  public void add(CompletedTrace trace) {
    Objects.requireNonNull(trace, "trace must not be null");
    lock.writeLock().lock();
    try {
      if (buffer.size() >= capacity) {
        buffer.removeFirst();
      }
      buffer.addLast(trace);
    } finally {
      lock.writeLock().unlock();
    }
  }

  /**
   * . readLock 획득 후 buffer.descendingIterator() 로 최신순 순회하며 onlySuspected 조건 필터링 후 limit개 만큼 리스트 반환
   */
  public List<CompletedTrace> getRecent(int limit, boolean onlySuspected) {
    if (limit <= 0) {
      return List.of();
    }
    lock.readLock().lock();
    try {
      List<CompletedTrace> result = new ArrayList<>(Math.min(limit, buffer.size()));
      Iterator<CompletedTrace> it = buffer.descendingIterator();
      while(it.hasNext() && result.size() < limit) {
        CompletedTrace trace = it.next();
        if (!onlySuspected || !trace.suspectedNPlusOnes().isEmpty()) {
          result.add(trace);
        }
      }
      return List.copyOf(result);
    } finally {
      lock.readLock().unlock();
    }
  }

  public Optional<CompletedTrace> findById(String traceId) {
    if (traceId == null) {
      return Optional.empty();
    }
    lock.readLock().lock();
    try {
      for (CompletedTrace trace : buffer) {
        if (traceId.equals(trace.traceId())) {
          return Optional.of(trace);
        }
      }
      return Optional.empty();
    } finally {
      lock.readLock().unlock();
    }
  }

  public void clear() {
    lock.writeLock().lock();
    try {
      buffer.clear();
    } finally {
      lock.writeLock().unlock();
    }
  }
}