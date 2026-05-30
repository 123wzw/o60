package com.diagnostic.agent.leak;

import java.util.Collections;
import java.util.List;

public class LeakPredictionResult {
    private final List<LeakPrediction> predictions;
    private final int snapshotCount;
    private final long timestamp;

    public LeakPredictionResult(List<LeakPrediction> predictions, int snapshotCount) {
        this.predictions = predictions;
        this.snapshotCount = snapshotCount;
        this.timestamp = System.currentTimeMillis();
    }

    public List<LeakPrediction> getPredictions() {
        return Collections.unmodifiableList(predictions);
    }

    public int getSnapshotCount() {
        return snapshotCount;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public boolean hasLeaks() {
        return !predictions.isEmpty();
    }

    public boolean hasCriticalLeaks() {
        for (LeakPrediction p : predictions) {
            if (p.getSeverity() == LeakPrediction.LeakSeverity.CRITICAL) {
                return true;
            }
        }
        return false;
    }

    public boolean hasHighSeverityLeaks() {
        for (LeakPrediction p : predictions) {
            if (p.getSeverity().ordinal() >= LeakPrediction.LeakSeverity.HIGH.ordinal()) {
                return true;
            }
        }
        return false;
    }

    public int getLeakClassCount() {
        return predictions.size();
    }

    public LeakPrediction getMostCriticalPrediction() {
        if (predictions.isEmpty()) {
            return null;
        }
        return predictions.get(0);
    }

    @Override
    public String toString() {
        return String.format("LeakPredictionResult{leaks=%d, snapshots=%d, hasCritical=%b}",
                predictions.size(), snapshotCount, hasCriticalLeaks());
    }
}
