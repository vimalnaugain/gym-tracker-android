package app.gymtracker;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

final class Store extends SQLiteOpenHelper {
    static final class Set {
        long exercise;
        String name, weight = "", reps = "";
        Set(long exercise, String name) { this.exercise = exercise; this.name = name; }
        long grams() { return new java.math.BigDecimal(weight.replace(',', '.')).movePointRight(3).longValueExact(); }
        int repetitions() { return Integer.parseInt(reps); }
    }
    static final class Workout {
        long id;
        LocalDate date = LocalDate.now();
        String title = "";
        final List<Set> sets = new ArrayList<>();
    }
    static final class Entry {
        long id, grams;
        int reps;
        LocalDate date;
        Entry(long id, LocalDate date, long grams, int reps) {
            this.id = id; this.date = date; this.grams = grams; this.reps = reps;
        }
    }
    Store(Context context) { super(context, "gym.db", null, 1); }
    @Override public void onConfigure(SQLiteDatabase db) { db.setForeignKeyConstraintsEnabled(true); }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE exercise (id INTEGER PRIMARY KEY, name TEXT NOT NULL COLLATE NOCASE UNIQUE)");
        db.execSQL("CREATE TABLE workout (id INTEGER PRIMARY KEY, day TEXT NOT NULL, title TEXT NOT NULL)");
        db.execSQL("CREATE TABLE lift (id INTEGER PRIMARY KEY, workout INTEGER NOT NULL REFERENCES workout ON DELETE CASCADE, exercise INTEGER NOT NULL REFERENCES exercise, grams INTEGER NOT NULL, reps INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX lift_exercise ON lift(exercise, workout)");
        for (String name : ("Bench press|Bicep curl|Cable flyes|Cable row|Calf raise|Chest press|Deadlift|Dumbbell row|Front squat|Goblet squat|Hammer curl|Hip thrust|Incline bench press|Lat pulldown|Lateral raise|Leg curl|Leg extension|Leg press|Lunge|Overhead press|Pull-up|Push-up|Romanian deadlift|Shrug|Squat|Triceps pushdown").split("\\|")) {
            ContentValues values = new ContentValues();
            values.put("name", name);
            db.insertOrThrow("exercise", null, values);
        }
    }
    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        throw new IllegalStateException("Unsupported database upgrade");
    }
    List<Set> exercises() {
        List<Set> result = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id,name FROM exercise ORDER BY name COLLATE NOCASE", null)) {
            while (c.moveToNext()) result.add(new Set(c.getLong(0), c.getString(1)));
        }
        return result;
    }
    Set addExercise(String name) {
        SQLiteDatabase db = getWritableDatabase();
        for (Set existing : exercises()) if (existing.name.equalsIgnoreCase(name)) return existing;
        ContentValues value = new ContentValues();
        value.put("name", name);
        return new Set(db.insertOrThrow("exercise", null, value), name);
    }
    List<Workout> workouts() {
        List<Workout> result = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id,day,title FROM workout ORDER BY day DESC,id DESC", null)) {
            while (c.moveToNext()) result.add(readWorkout(c));
        }
        return result;
    }
    private Workout readWorkout(Cursor c) {
        Workout workout = new Workout();
        workout.id = c.getLong(0);
        workout.date = LocalDate.parse(c.getString(1));
        workout.title = c.getString(2);
        return workout;
    }
    Workout workout(long id) {
        Workout w;
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id,day,title FROM workout WHERE id=?", args(id))) {
            if (!c.moveToFirst()) return null;
            w = readWorkout(c);
        }
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT e.id,e.name,l.grams,l.reps FROM lift l JOIN exercise e ON e.id=l.exercise WHERE l.workout=? ORDER BY l.id", args(id))) {
            while (c.moveToNext()) {
                Set set = new Set(c.getLong(0), c.getString(1));
                set.weight = kg(c.getLong(2));
                set.reps = c.getString(3);
                w.sets.add(set);
            }
        }
        return w;
    }
    void save(Workout w) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        long id = w.id;
        try {
            ContentValues values = new ContentValues();
            values.put("day", w.date.toString());
            values.put("title", w.title.trim());
            if (id == 0) id = db.insertOrThrow("workout", null, values);
            else db.update("workout", values, "id=?", args(id));
            db.delete("lift", "workout=?", args(id));
            for (Set set : w.sets) {
                values.clear();
                values.put("workout", id);
                values.put("exercise", set.exercise);
                values.put("grams", set.grams());
                values.put("reps", set.repetitions());
                db.insertOrThrow("lift", null, values);
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
        w.id = id;
    }
    void delete(long id) { getWritableDatabase().delete("workout", "id=?", args(id)); }
    List<Entry> entries(long exercise) {
        List<Entry> result = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT w.id,w.day,l.grams,l.reps FROM lift l JOIN workout w ON w.id=l.workout WHERE l.exercise=? ORDER BY w.day,w.id,l.id", args(exercise))) {
            while (c.moveToNext()) result.add(new Entry(c.getLong(0), LocalDate.parse(c.getString(1)), c.getLong(2), c.getInt(3)));
        }
        return result;
    }
    org.json.JSONObject backup() throws org.json.JSONException {
        org.json.JSONArray exercises = new org.json.JSONArray();
        for (Set set : exercises()) exercises.put(new org.json.JSONArray().put(set.exercise).put(set.name));
        org.json.JSONArray workouts = new org.json.JSONArray();
        for (Workout summary : workouts()) workouts.put(WorkoutFiles.encode(workout(summary.id)));
        return new org.json.JSONObject().put("format", 1).put("exercises", exercises).put("workouts", workouts);
    }

    void restore(org.json.JSONObject backup) throws org.json.JSONException {
        if (backup.getInt("format") != 1) throw new org.json.JSONException("Unknown backup format");
        org.json.JSONArray exercises = backup.getJSONArray("exercises");
        org.json.JSONArray workouts = backup.getJSONArray("workouts");
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("workout", null, null);
            db.delete("exercise", null, null);
            java.util.Map<Long, String> names = new java.util.HashMap<>();
            for (int index = 0; index < exercises.length(); index++) {
                org.json.JSONArray row = exercises.getJSONArray(index);
                long id = row.getLong(0);
                String name = row.getString(1);
                if (id <= 0 || name.trim().isEmpty() || name.length() > 60) throw new org.json.JSONException("Invalid exercise");
                ContentValues values = new ContentValues();
                values.put("id", id);
                values.put("name", name);
                db.insertOrThrow("exercise", null, values);
                names.put(id, name);
            }
            if (names.isEmpty()) throw new org.json.JSONException("Missing exercise library");
            // The backup lists newest first. Insert oldest first to preserve same-day order.
            for (int index = workouts.length() - 1; index >= 0; index--) {
                Workout workout = WorkoutFiles.decode(workouts.getJSONObject(index), false);
                for (Set set : workout.sets) if (!set.name.equals(names.get(set.exercise))) {
                    throw new org.json.JSONException("Unknown exercise");
                }
                workout.id = 0;
                save(workout);
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    static Entry heavier(Entry first, Entry second) {
        return first == null || second.grams > first.grams ||
            (second.grams == first.grams && second.reps > first.reps) ? second : first;
    }
    static String kg(long grams) { return java.math.BigDecimal.valueOf(grams, 3).stripTrailingZeros().toPlainString(); }
    private static String[] args(long id) { return new String[]{Long.toString(id)}; }
}
