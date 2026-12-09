package com.ratinmaze.ui;

import com.ratinmaze.model.Cell;
import com.ratinmaze.model.Maze;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.HashMap;
import java.util.Map;

public final class MazeCanvas extends Canvas {

    private static final Color CANVAS_BACKGROUND = Color.web("#C9CEC5");
    private static final Color OPEN_CELL = Color.web("#E7E9E1");
    private static final Color WALL_CELL = Color.web("#5D6963");
    private static final Color GRID_LINE = Color.web("#A9B1A8");
    private static final Color START_CELL = Color.web("#48765D");
    private static final Color GOAL_CELL = Color.web("#B66F52");
    private static final Color BACKTRACKED_CELL = Color.web("#C58C78");
    private static final Color SOLUTION_CELL = Color.web("#D5B35F");
    private static final Color MARKER_CENTER = Color.web("#F8F6EE");

    private static final Color[] WORKER_PALETTE = {
            Color.web("#4F8278"),
            Color.web("#C17855"),
            Color.web("#527A9B"),
            Color.web("#92769A"),
            Color.web("#B18B43"),
            Color.web("#3F8A86"),
            Color.web("#AD6976"),
            Color.web("#7A8551")
    };

    private final Maze maze;
    private final Runnable onMazeEdited;
    private final boolean[][] visited;
    private final boolean[][] backtracked;
    private final boolean[][] solution;
    private final int[][] workerAt;
    private final Map<Integer, Cell> activeWorkers = new HashMap<>();
    private boolean editingEnabled = true;

    public MazeCanvas(Maze maze, Runnable onMazeEdited) {
        super(1, 1);
        this.maze = maze;
        this.onMazeEdited = onMazeEdited;

        int size = maze.size();
        this.visited = new boolean[size][size];
        this.backtracked = new boolean[size][size];
        this.solution = new boolean[size][size];
        this.workerAt = new int[size][size];

        widthProperty().addListener((obs, oldValue, newValue) -> draw());
        heightProperty().addListener((obs, oldValue, newValue) -> draw());

        setOnMouseClicked(event -> {
            if (!editingEnabled || getWidth() <= 0 || getHeight() <= 0) {
                return;
            }
            int col = (int) (event.getX() / (getWidth() / maze.size()));
            int row = (int) (event.getY() / (getHeight() / maze.size()));
            if (maze.toggleWall(row, col)) {
                clearOverlay();
                if (this.onMazeEdited != null) {
                    this.onMazeEdited.run();
                }
            }
        });

        draw();
    }

    public void setEditingEnabled(boolean enabled) {
        editingEnabled = enabled;
    }

    public void clearOverlay() {
        for (int row = 0; row < maze.size(); row++) {
            for (int col = 0; col < maze.size(); col++) {
                visited[row][col] = false;
                backtracked[row][col] = false;
                solution[row][col] = false;
                workerAt[row][col] = 0;
            }
        }
        activeWorkers.clear();
        draw();
    }

    public void visit(int row, int col, int workerId) {
        if (!maze.inBounds(row, col)) {
            return;
        }
        visited[row][col] = true;
        backtracked[row][col] = false;
        workerAt[row][col] = workerId;
        activeWorkers.put(workerId, new Cell(row, col));
    }

    public void backtrack(int row, int col, int workerId) {
        if (!maze.inBounds(row, col)) {
            return;
        }
        if (!solution[row][col] && !maze.isStartOrEnd(row, col)) {
            backtracked[row][col] = true;
        }
        activeWorkers.remove(workerId);
    }

    public void markSolution(int row, int col) {
        if (!maze.inBounds(row, col)) {
            return;
        }
        solution[row][col] = true;
        backtracked[row][col] = false;
    }

    public void workerDone(int workerId) {
        activeWorkers.remove(workerId);
    }

    public void clearWorkerMarkers() {
        if (!activeWorkers.isEmpty()) {
            activeWorkers.clear();
            draw();
        }
    }

    private Color colorForWorker(int workerId) {
        if (workerId <= 0) {
            return WORKER_PALETTE[0];
        }
        return WORKER_PALETTE[Math.floorMod(workerId - 1, WORKER_PALETTE.length)];
    }

    public void draw() {
        GraphicsContext g = getGraphicsContext2D();
        double width = getWidth();
        double height = getHeight();
        if (width <= 1 || height <= 1) {
            return;
        }

        int size = maze.size();
        double cellWidth = width / size;
        double cellHeight = height / size;
        double cellSize = Math.min(cellWidth, cellHeight);
        double gap = Math.max(1.0, cellSize * 0.055);
        double radius = Math.max(2.5, cellSize * 0.08);

        g.setFill(CANVAS_BACKGROUND);
        g.fillRect(0, 0, width, height);

        double strokeWidth = Math.max(0.65, cellSize * 0.018);

        for (int row = 0; row < size; row++) {
            for (int col = 0; col < size; col++) {
                double x = col * cellWidth + gap;
                double y = row * cellHeight + gap;
                double tileWidth = Math.max(1, cellWidth - gap * 2);
                double tileHeight = Math.max(1, cellHeight - gap * 2);

                Color fill = resolveCellColor(row, col, size);
                g.setFill(fill);
                g.fillRoundRect(x, y, tileWidth, tileHeight, radius, radius);

                g.setStroke(GRID_LINE);
                g.setLineWidth(strokeWidth);
                g.strokeRoundRect(x, y, tileWidth, tileHeight, radius, radius);

                if (maze.isStartOrEnd(row, col)) {
                    drawEndpoint(g, x, y, tileWidth, tileHeight, cellSize, row == 0 ? "S" : "E");
                }
            }
        }

        drawWorkerMarkers(g, cellWidth, cellHeight, cellSize);
    }

    private Color resolveCellColor(int row, int col, int size) {
        if (row == 0 && col == 0) {
            return START_CELL;
        }
        if (row == size - 1 && col == size - 1) {
            return GOAL_CELL;
        }
        if (solution[row][col]) {
            return SOLUTION_CELL;
        }
        if (!maze.isOpen(row, col)) {
            return WALL_CELL;
        }
        if (backtracked[row][col]) {
            return BACKTRACKED_CELL;
        }
        if (visited[row][col]) {
            return colorForWorker(workerAt[row][col]);
        }
        return OPEN_CELL;
    }

    private void drawEndpoint(
            GraphicsContext g,
            double x,
            double y,
            double tileWidth,
            double tileHeight,
            double cellSize,
            String marker
    ) {
        double fontSize = Math.max(8, cellSize * 0.31);
        g.setFill(Color.WHITE);
        g.setFont(Font.font("Segoe UI", FontWeight.BOLD, fontSize));
        g.fillText(
                marker,
                x + (tileWidth - fontSize * 0.58) / 2,
                y + (tileHeight + fontSize * 0.34) / 2
        );
    }

    private void drawWorkerMarkers(GraphicsContext g, double cellWidth, double cellHeight, double cellSize) {
        double radius = Math.max(3.0, cellSize * 0.17);
        double strokeWidth = Math.max(0.9, cellSize * 0.035);

        for (Map.Entry<Integer, Cell> entry : activeWorkers.entrySet()) {
            Cell cell = entry.getValue();
            double centerX = (cell.col() + 0.5) * cellWidth;
            double centerY = (cell.row() + 0.5) * cellHeight;
            Color color = colorForWorker(entry.getKey());

            g.setFill(color.deriveColor(0, 0.8, 1.0, 0.35));
            g.fillOval(centerX - radius * 1.75, centerY - radius * 1.75, radius * 3.5, radius * 3.5);

            g.setFill(MARKER_CENTER);
            g.fillOval(centerX - radius * 0.75, centerY - radius * 0.75, radius * 1.5, radius * 1.5);

            g.setStroke(color.darker());
            g.setLineWidth(strokeWidth);
            g.strokeOval(centerX - radius * 0.75, centerY - radius * 0.75, radius * 1.5, radius * 1.5);
        }
    }
}
