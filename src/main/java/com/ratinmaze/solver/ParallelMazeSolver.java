package com.ratinmaze.solver;

import com.ratinmaze.model.Cell;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

public final class ParallelMazeSolver {

    private final boolean[][] grid;
    private final int size;
    private final int workerLimit;
    private final Consumer<SearchEvent> eventConsumer;
    private final Consumer<SolverResult> completionConsumer;
    private final ExecutorService executor;
    private final AtomicIntegerArray claimed;
    private final AtomicInteger activeWorkers = new AtomicInteger(0);
    private final AtomicInteger peakWorkers = new AtomicInteger(0);
    private final AtomicInteger workerSequence = new AtomicInteger(0);
    private final AtomicLong visitedCount = new AtomicLong(0);
    private final AtomicBoolean started = new AtomicBoolean(false);
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private final AtomicBoolean completionSent = new AtomicBoolean(false);
    private final AtomicReference<List<Cell>> solution = new AtomicReference<>(null);
    private final PauseGate pauseGate = new PauseGate();
    private volatile long startedAtNanos;

    public ParallelMazeSolver(
            boolean[][] grid,
            int requestedWorkers,
            Consumer<SearchEvent> eventConsumer,
            Consumer<SolverResult> completionConsumer
    ) {
        Objects.requireNonNull(grid, "grid");
        this.eventConsumer = Objects.requireNonNull(eventConsumer, "eventConsumer");
        this.completionConsumer = Objects.requireNonNull(completionConsumer, "completionConsumer");

        if (grid.length == 0) {
            throw new IllegalArgumentException("Maze cannot be empty.");
        }

        this.size = grid.length;
        this.grid = new boolean[size][size];

        for (int row = 0; row < size; row++) {
            if (grid[row] == null || grid[row].length != size) {
                throw new IllegalArgumentException("Maze must be a square matrix.");
            }
            System.arraycopy(grid[row], 0, this.grid[row], 0, size);
        }

        int processors = Runtime.getRuntime().availableProcessors();
        this.workerLimit = Math.max(1, Math.min(Math.max(1, requestedWorkers), processors));
        this.claimed = new AtomicIntegerArray(size * size);
        this.executor = Executors.newFixedThreadPool(workerLimit, runnable -> {
            Thread thread = new Thread(runnable, "Maze-Worker");
            thread.setDaemon(true);
            return thread;
        });
    }

    public void start() {
        if (!started.compareAndSet(false, true)) {
            throw new IllegalStateException("This solver can only be started once.");
        }

        startedAtNanos = System.nanoTime();

        if (!isOpen(0, 0) || !isOpen(size - 1, size - 1)) {
            executor.shutdown();
            finish();
            return;
        }

        claim(0, 0);
        activeWorkers.set(1);
        peakWorkers.set(1);

        try {
            executor.execute(new Worker(List.of(new Cell(0, 0))));
        } catch (RejectedExecutionException exception) {
            activeWorkers.set(0);
            finish();
        }
    }

    public void pause() {
        pauseGate.pause();
    }

    public void resume() {
        pauseGate.resume();
    }

    public void stop() {
        cancelled.set(true);
        pauseGate.resume();
        executor.shutdown();
    }

    private boolean isOpen(int row, int col) {
        return row >= 0 && col >= 0 && row < size && col < size && grid[row][col];
    }

    private boolean claim(int row, int col) {
        if (!isOpen(row, col)) {
            return false;
        }
        return claimed.compareAndSet(row * size + col, 0, 1);
    }

    private boolean reserveWorkerSlot() {
        while (true) {
            int current = activeWorkers.get();
            if (current >= workerLimit) {
                return false;
            }
            if (activeWorkers.compareAndSet(current, current + 1)) {
                peakWorkers.accumulateAndGet(current + 1, Math::max);
                return true;
            }
        }
    }

    private void emit(SearchEvent.Type type, Cell cell, int workerId, int activeCount, long visited) {
        eventConsumer.accept(new SearchEvent(type, cell, workerId, activeCount, visited));
    }

    private List<Cell> copyWithNext(List<Cell> path, Cell next) {
        List<Cell> result = new ArrayList<>(path.size() + 1);
        result.addAll(path);
        result.add(next);
        return result;
    }

    private void submitOrKeepLocally(Worker parent, List<Cell> branchPath) {
        if (cancelled.get() || solution.get() != null) {
            return;
        }

        if (!reserveWorkerSlot()) {
            parent.pendingPaths.push(branchPath);
            return;
        }

        try {
            executor.execute(new Worker(branchPath));
        } catch (RejectedExecutionException exception) {
            activeWorkers.decrementAndGet();
            if (!cancelled.get() && solution.get() == null) {
                parent.pendingPaths.push(branchPath);
            }
        }
    }

    private final class Worker implements Runnable {

        private final int workerId;
        private final Deque<List<Cell>> pendingPaths = new ArrayDeque<>();

        private Worker(List<Cell> firstPath) {
            this.workerId = workerSequence.incrementAndGet();
            this.pendingPaths.push(new ArrayList<>(firstPath));
        }

        @Override
        public void run() {
            Cell lastCell = new Cell(0, 0);

            try {
                while (!pendingPaths.isEmpty() && !cancelled.get() && solution.get() == null) {
                    List<Cell> path = pendingPaths.pop();

                    while (!cancelled.get() && solution.get() == null) {
                        pauseGate.await();

                        if (cancelled.get() || solution.get() != null) {
                            break;
                        }

                        Cell current = path.get(path.size() - 1);
                        lastCell = current;

                        long visited = visitedCount.incrementAndGet();
                        emit(SearchEvent.Type.VISIT, current, workerId, activeWorkers.get(), visited);

                        if (current.row() == size - 1 && current.col() == size - 1) {
                            List<Cell> foundPath = List.copyOf(path);
                            if (solution.compareAndSet(null, foundPath)) {
                                int active = activeWorkers.get();
                                long totalVisited = visitedCount.get();
                                for (Cell cell : foundPath) {
                                    emit(SearchEvent.Type.SOLUTION_CELL, cell, workerId, active, totalVisited);
                                }
                            }
                            break;
                        }

                        int row = current.row();
                        int col = current.col();
                        boolean rightAvailable = claim(row, col + 1);
                        boolean downAvailable = claim(row + 1, col);

                        if (rightAvailable && downAvailable) {
                            submitOrKeepLocally(this, copyWithNext(path, new Cell(row + 1, col)));
                            path.add(new Cell(row, col + 1));
                        } else if (rightAvailable) {
                            path.add(new Cell(row, col + 1));
                        } else if (downAvailable) {
                            path.add(new Cell(row + 1, col));
                        } else {
                            emit(SearchEvent.Type.BACKTRACK, current, workerId, activeWorkers.get(), visitedCount.get());
                            break;
                        }
                    }
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                cancelled.set(true);
                pauseGate.resume();
            } finally {
                int remaining = activeWorkers.decrementAndGet();
                emit(SearchEvent.Type.WORKER_DONE, lastCell, workerId, Math.max(0, remaining), visitedCount.get());
                if (remaining == 0) {
                    finish();
                }
            }
        }
    }

    private void finish() {
        if (!completionSent.compareAndSet(false, true)) {
            return;
        }

        executor.shutdown();

        long activeNanos = startedAtNanos == 0
                ? 0
                : Math.max(0, System.nanoTime() - startedAtNanos - pauseGate.totalPausedNanos());
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(activeNanos);
        List<Cell> foundPath = solution.get();

        completionConsumer.accept(new SolverResult(
                foundPath != null,
                foundPath == null ? List.of() : foundPath,
                visitedCount.get(),
                elapsedMillis,
                peakWorkers.get()
        ));
    }

    private static final class PauseGate {

        private boolean paused;
        private long pausedAtNanos;
        private long accumulatedPausedNanos;

        synchronized void pause() {
            if (!paused) {
                paused = true;
                pausedAtNanos = System.nanoTime();
            }
        }

        synchronized void resume() {
            if (paused) {
                accumulatedPausedNanos += System.nanoTime() - pausedAtNanos;
                paused = false;
                notifyAll();
            }
        }

        synchronized long totalPausedNanos() {
            return accumulatedPausedNanos + (paused ? System.nanoTime() - pausedAtNanos : 0);
        }

        synchronized void await() throws InterruptedException {
            while (paused) {
                wait();
            }
        }
    }
}
