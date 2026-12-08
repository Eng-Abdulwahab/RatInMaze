package com.ratinmaze.solver;

import com.ratinmaze.model.Cell;

public record SearchEvent(
        Type type,
        Cell cell,
        int threadId,
        int activeThreads,
        long visitedCount) {
    public enum Type {
        VISIT,
        BACKTRACK,
        SOLUTION_CELL,
        WORKER_DONE
    }
}
