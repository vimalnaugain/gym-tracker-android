package app.gymtracker;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class WorkoutFiles {
    private WorkoutFiles() {}

    static String read(InputStream input, int limit) throws IOException {
        if (input == null) throw new IOException("No file");
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (count > limit - data.size()) throw new IOException("File too large");
            data.write(buffer, 0, count);
        }
        return new String(data.toByteArray(), StandardCharsets.UTF_8);
    }

    static JSONObject encode(Store.Workout workout) throws JSONException {
        JSONObject json = new JSONObject();
        json.put("id", workout.id);
        json.put("title", workout.title);
        json.put("date", workout.date.toString());
        JSONArray sets = new JSONArray();
        for (Store.Set entry : workout.sets) {
            sets.put(new JSONArray().put(entry.exercise).put(entry.name).put(entry.weight).put(entry.reps));
        }
        return json.put("sets", sets);
    }

    static Store.Workout decode(JSONObject json, boolean draft) throws JSONException {
        Store.Workout workout = new Store.Workout();
        workout.id = json.getLong("id");
        workout.title = json.getString("title");
        workout.date = LocalDate.parse(json.getString("date"));
        if (workout.title.length() > 60 || workout.id < 0 || workout.date.getYear() < 1900
                || workout.date.getYear() > 9999) throw new JSONException("Invalid workout");
        JSONArray sets = json.getJSONArray("sets");
        for (int i = 0; i < sets.length(); i++) {
            JSONArray row = sets.getJSONArray(i);
            Store.Set set = new Store.Set(row.getLong(0), row.getString(1));
            set.weight = row.getString(2);
            set.reps = row.getString(3);
            if (set.exercise <= 0 || set.name.trim().isEmpty() || set.name.length() > 60) throw new JSONException("Invalid exercise");
            if (!draft && (set.grams() < 0 || set.repetitions() < 1)) throw new JSONException("Invalid set");
            workout.sets.add(set);
        }
        if (!draft && workout.sets.isEmpty()) throw new JSONException("Empty workout");
        return workout;
    }
}
