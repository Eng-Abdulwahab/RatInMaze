package com.ratinmaze.solver;

import com.ratinmaze.model.Cell;
import java.util.List;

public record SolverResult(
        boolean solved,
        List<Cell> path,
        long visitedCount,
        long elapsedMillis,
        int peakThreads) {
}
