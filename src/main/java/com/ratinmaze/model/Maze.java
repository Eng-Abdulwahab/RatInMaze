package com.ratinmaze.model;

import java.util.Arrays;
import java.util.Random;

public final class Maze {

    private final int size;
    private final boolean[][] open;

    public Maze(int size) {
        if (size < 5 || size > 35) {
            throw new IllegalArgumentException("Maze size must be between 5 and 35.");
        }
        this.size = size;
        this.open = new boolean[size][size];
        clear();
    }

    public int size() {
        return size;
    }

    public boolean isOpen(int row, int col) {
        return inBounds(row, col) && open[row][col];
    }

    public boolean inBounds(int row, int col) {
        return row >= 0 && col >= 0 && row < size && col < size;
    }

    public boolean isStartOrEnd(int row, int col) {
        return (row == 0 && col == 0) || (row == size - 1 && col == size - 1);
    }

    public boolean toggleWall(int row, int col) {
        if (!inBounds(row, col) || isStartOrEnd(row, col)) {
            return false;
        }
        open[row][col] = !open[row][col];
        return true;
    }

    public void clear() {
        for (boolean[] row : open) {
            Arrays.fill(row, true);
        }
    }

    public void randomize(double wallProbability, long seed) {
        Random random = new Random(seed);
        for (int r = 0; r < size; r++) {
            for (int c = 0; c < size; c++) {
                open[r][c] = random.nextDouble() >= wallProbability;
            }
        }
        open[0][0] = true;
        open[size - 1][size - 1] = true;
    }

    public boolean[][] copyGrid() {
        boolean[][] copy = new boolean[size][size];
        for (int r = 0; r < size; r++) {
            System.arraycopy(open[r], 0, copy[r], 0, size);
        }
        return copy;
    }
}