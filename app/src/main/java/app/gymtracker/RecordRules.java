package app.gymtracker;

final class RecordRules {
    private RecordRules() {}

    static boolean isRecord(boolean hasPreviousWorkout, long previousBest, long weight) {
        return hasPreviousWorkout && weight > previousBest;
    }
}
