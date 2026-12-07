package app.gymtracker;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.provider.Settings;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;

import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

public final class MainActivity extends Activity {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy");
    private Store store;
    private Store.Workout draft;
    private final Map<LocalDate, List<Store.Set>> sheetRows = new LinkedHashMap<>();
    private long expandedExercise;
    private LocalDate diaryDay = LocalDate.now();
    private LinearLayout shell, content;
    private ScrollView scroll;
    private long exercise;
    private YearMonth month;
    private LocalDate selectedDate;
    private static final String RELEASE_REPO = "vimalnaugain/gym-tracker-android";
    private static final int EXPORT_BACKUP = 101, RESTORE_BACKUP = 102, ALLOW_INSTALL = 103;
    private boolean showingProgress, showingSettings, checkingUpdate;
    private final java.util.concurrent.ExecutorService updateWorker =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private android.content.SharedPreferences preferences;
    private int background, surface, ink, muted, blue, onBlue, line, gold, field, green;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        background = dark ? 0xff111113 : 0xfff4f4f6;
        surface = dark ? 0xff202023 : 0xffffffff;
        ink = dark ? 0xfff6f6fc : 0xff1c1c24;
        muted = dark ? 0xffb9b9c8 : 0xff565666;
        blue = dark ? 0xff9dc8ff : 0xff0058b8;
        onBlue = dark ? 0xff102033 : 0xffffffff;
        line = dark ? 0xff42424d : 0xffdedee7;
        gold = dark ? 0xffffd174 : 0xff815400;
        field = dark ? 0xff2d2d32 : 0xfff0f2f5;
        green = dark ? 0xff8bd6a5 : 0xff23683c;
        if (dark) setTheme(android.R.style.Theme_Material_NoActionBar);
        getWindow().setStatusBarColor(background);
        getWindow().setNavigationBarColor(background);
        getWindow().getDecorView().setSystemUiVisibility(dark ? 0 :
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        store = new Store(this);
        preferences = getSharedPreferences("local", MODE_PRIVATE);
        if (state != null && state.containsKey("diaryDay")) diaryDay = LocalDate.parse(state.getString("diaryDay"));
        if (state != null) {
            expandedExercise = state.getLong("expandedExercise");
            ArrayList<String> sheets = state.getStringArrayList("sheetRows");
            if (sheets != null) for (String sheet : sheets) {
                try {
                    Store.Workout restored = WorkoutFiles.decode(new org.json.JSONObject(sheet), true);
                    sheetRows.put(restored.date, restored.sets);
                } catch (org.json.JSONException | RuntimeException invalid) {
                    // Skip an invalid saved screen state.
                }
            }
        }
        if (state != null && state.getBoolean("settings")) settings();
        else if (state != null && state.getBoolean("editor") && storedDraft() != null) {
            draft = storedDraft();
            editor();
        } else history();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        persistDraft();
        state.putBoolean("editor", draft != null);
        state.putBoolean("settings", showingSettings);
        state.putString("diaryDay", diaryDay.toString());
        state.putLong("expandedExercise", expandedExercise);
        ArrayList<String> sheets = new ArrayList<>();
        for (Map.Entry<LocalDate, List<Store.Set>> entry : sheetRows.entrySet()) {
            if (entry.getValue().isEmpty()) continue;
            Store.Workout sheet = new Store.Workout();
            sheet.date = entry.getKey();
            sheet.sets.addAll(entry.getValue());
            try { sheets.add(WorkoutFiles.encode(sheet).toString()); }
            catch (org.json.JSONException invalid) { message("Could not keep unlogged rows."); }
        }
        state.putStringArrayList("sheetRows", sheets);
    }

    @Override protected void onPause() { persistDraft(); super.onPause(); }
    @Override protected void onDestroy() {
        updateWorker.shutdownNow();
        store.close();
        super.onDestroy();
    }
    private Store.Workout storedDraft() {
        try {
            String raw = preferences.getString("draft", "");
            return raw.isEmpty() ? null : WorkoutFiles.decode(new org.json.JSONObject(raw), true);
        } catch (org.json.JSONException | RuntimeException invalid) { return null; }
    }
    private void persistDraft() {
        if (draft == null) return;
        try {
            preferences.edit().putString("draft", WorkoutFiles.encode(draft).toString()).apply();
        } catch (org.json.JSONException invalid) { message("Could not save this draft."); }
    }
    private void clearDraft() { preferences.edit().remove("draft").apply(); }

    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }
    private LinearLayout column() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }
    private LinearLayout row() {
        LinearLayout view = new LinearLayout(this);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }
    private TextView text(String label, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }
    private void add(LinearLayout parent, View view) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(10);
        parent.addView(view, params);
    }
    private void share(LinearLayout parent, View view) {
        parent.addView(view, new LinearLayout.LayoutParams(0, -2, 1));
    }
    private Button button(String label, boolean primary, Runnable action) {
        Button view = new Button(this);
        view.setText(label);
        view.setTextSize(14);
        view.setAllCaps(false);
        view.setTextColor(primary ? onBlue : blue);
        view.setMinHeight(dp(48));
        view.setMinimumHeight(dp(48));
        view.setMinWidth(0);
        view.setMinimumWidth(0);
        view.setPadding(dp(5), dp(8), dp(5), dp(8));
        view.setStateListAnimator(null);
        view.setBackground(rounded(primary ? blue : surface, 14));
        view.setOnClickListener(v -> action.run());
        return view;
    }
    private Button plainButton(String label, Runnable action) {
        Button view = button(label, false, action);
        view.setBackground(new android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(field), null, rounded(0xffffffff, 10)));
        return view;
    }
    private LinearLayout card() {
        LinearLayout view = column();
        view.setPadding(dp(14), dp(9), dp(14), dp(8));
        view.setBackground(rounded(surface, 20));
        return view;
    }
    private void screen(String heading) {
        shell = column();
        shell.setBackgroundColor(background);
        shell.setFocusableInTouchMode(true);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        content = column();
        content.setPadding(dp(20), dp(22), dp(20), dp(14));
        scroll.addView(content);
        shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(shell);
        TextView title = text(heading, 34, ink, true);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        title.setLetterSpacing(-0.035f);
        add(content, title);
        shell.requestFocus();
    }
    private void nav() {
        LinearLayout tabs = row();
        tabs.setPadding(dp(12), dp(5), dp(12), dp(6));
        tabs.setBackgroundColor(surface);
        share(tabs, tab("Sheet", !showingProgress && !showingSettings, this::history));
        share(tabs, tab("Progress", showingProgress, this::progress));
        share(tabs, tab("Settings", showingSettings, this::settings));
        shell.addView(tabs);
    }
    private Button tab(String label, boolean selected, Runnable action) {
        Button tab = plainButton(label, action);
        tab.setTextColor(selected ? blue : muted);
        tab.setSelected(selected);
        return tab;
    }

    private void history() {
        draft = null;
        showingProgress = false;
        showingSettings = false;
        boolean today = diaryDay.equals(LocalDate.now());
        screen(today ? "Today’s sheet" : "Workout sheet");
        LinearLayout dateBar = row();
        TextView date = text(diaryDay.format(DATE), 15, muted, false);
        share(dateBar, date);
        dateBar.addView(plainButton("Calendar", this::pickDiaryDay));
        if (!today) dateBar.addView(plainButton("Today", () -> openDay(LocalDate.now())));
        add(content, dateBar);

        List<Store.Workout> sessions = store.workouts();
        Store.Workout current = new Store.Workout();
        current.date = diaryDay;
        for (Store.Workout item : sessions) {
            if (item.date.equals(diaryDay)) { current = store.workout(item.id); break; }
        }
        final Store.Workout workout = current;
        Map<Long, List<Store.Set>> logged = groupSets(workout);
        List<Store.Set> pending = sheetRows.computeIfAbsent(diaryDay, day -> new ArrayList<>());
        Map<Long, List<Store.Set>> unlogged = new LinkedHashMap<>();
        for (Store.Set set : pending) unlogged.computeIfAbsent(set.exercise, id -> new ArrayList<>()).add(set);
        java.util.Set<Long> exercises = new java.util.LinkedHashSet<>(logged.keySet());
        exercises.addAll(unlogged.keySet());
        Store.Workout unfinished = storedDraft();
        boolean editing = unfinished != null && workout.id != 0 && unfinished.id == workout.id;

        if (exercises.isEmpty()) {
            LinearLayout empty = card();
            add(empty, text("No sets logged", 20, ink, true));
            add(empty, text("Choose the exercises you’re doing today.", 15, muted, false));
            add(content, empty);
        } else {
            if (!workout.sets.isEmpty()) add(content, text(workout.sets.size()
                    + (workout.sets.size() == 1 ? " set" : " sets") + " saved on this device", 13, muted, false));
            for (long id : exercises) {
                List<Store.Set> saved = logged.getOrDefault(id, java.util.Collections.emptyList());
                List<Store.Set> waiting = unlogged.getOrDefault(id, java.util.Collections.emptyList());
                String name = saved.isEmpty() ? waiting.get(0).name : saved.get(0).name;
                sheetExercise(workout, id, name, saved, waiting, pending, editing);
            }
        }
        add(content, button("+ Add exercises", true, () -> openSheetPicker(exercises, selected -> {
            pending.addAll(selected);
            expandedExercise = selected.get(0).exercise;
            history();
        })));
        if (unfinished != null) add(content, plainButton("Resume unfinished workout", this::resumeDraft));
        if (workout.id != 0) add(content, plainButton("Workout details", () -> details(workout.id)));
        for (Store.Workout item : sessions) {
            if (item.date.equals(diaryDay) && item.id != workout.id) {
                String label = item.title.isEmpty() ? "Earlier workout that day" : item.title;
                add(content, plainButton(label, () -> details(item.id)));
            }
        }
        java.util.Set<LocalDate> recent = new java.util.LinkedHashSet<>();
        for (Store.Workout item : sessions) {
            if (item.date.equals(diaryDay) || !recent.add(item.date)) continue;
            if (recent.size() == 1) add(content, text("Recent training days", 16, ink, true));
            add(content, plainButton(item.date.format(DATE), () -> openDay(item.date)));
            if (recent.size() == 3) break;
        }
        nav();
    }

    private void sheetExercise(Store.Workout workout, long id, String name, List<Store.Set> saved,
            List<Store.Set> waiting, List<Store.Set> pending, boolean editing) {
        LinearLayout group = card();
        LinearLayout heading = row();
        Button title = plainButton(name + (expandedExercise == id ? "  ⌃" : "  ⌄"), () -> {
            expandedExercise = expandedExercise == id ? 0 : id;
            refreshSheet();
        });
        title.setTextColor(ink);
        title.setTextSize(19);
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        share(heading, title);
        heading.addView(text(saved.size() + " logged", 12, muted, false));
        add(group, heading);
        if (expandedExercise != id) {
            if (!saved.isEmpty()) {
                Store.Set last = saved.get(saved.size() - 1);
                add(group, text(last.weight + " kg × " + last.reps, 14, muted, false));
            }
            add(content, group);
            return;
        }

        List<Store.Entry> previous = new ArrayList<>();
        long best = -1;
        for (Store.Entry entry : store.entries(id)) {
            if (!earlierWorkout(entry, workout)) continue;
            best = Math.max(best, entry.grams);
            if (!previous.isEmpty() && previous.get(0).id != entry.id) previous.clear();
            previous.add(entry);
        }
        LinearLayout labels = row();
        for (String label : new String[]{"Set", "Last", "kg", "Reps", "Log"}) {
            sheetCell(labels, text(label, 12, muted, true), label.equals("Last") ? 1.5f : 1f);
        }
        group.addView(labels);
        boolean hasPrevious = best >= 0;
        int number = 0;
        for (Store.Set set : saved) {
            LinearLayout line = row();
            boolean record = RecordRules.isRecord(hasPrevious, best, set.grams());
            best = Math.max(best, set.grams());
            int index = number++;
            sheetCell(line, text(Integer.toString(number), 13, muted, false), 1f);
            sheetCell(line, priorSet(previous, index), 1.5f);
            sheetCell(line, text(set.weight, 15, ink, true), 1f);
            sheetCell(line, text(set.reps, 15, ink, true), 1f);
            TextView status = text(record ? "🏆" : "✓", 17, record ? gold : green, true);
            status.setContentDescription(record ? "Saved, personal record" : "Saved");
            sheetCell(line, status, 1f);
            line.setMinimumHeight(dp(44));
            group.addView(line);
        }
        for (Store.Set set : waiting) {
            LinearLayout line = row();
            int index = number++;
            sheetCell(line, text(Integer.toString(number), 13, muted, false), 1f);
            sheetCell(line, priorSet(previous, index), 1.5f);
            EditText weight = sheetInput(set.weight, "Weight in kg for set " + number, true, value -> set.weight = value);
            EditText reps = sheetInput(set.reps, "Reps for set " + number, false, value -> set.reps = value);
            sheetCell(line, weight, 1f);
            sheetCell(line, reps, 1f);
            Button check = plainButton("□", () -> logSheetSet(workout, set, pending, editing));
            check.setTextSize(23);
            check.setContentDescription("Log " + name + " set " + number);
            sheetCell(line, check, 1f);
            group.addView(line);
        }
        LinearLayout actions = row();
        Button addSet = plainButton("+ Set", () -> {
            pending.add(new Store.Set(id, name));
            refreshSheet();
        });
        share(actions, addSet);
        share(actions, plainButton("History", () -> { selectExercise(id); progress(); }));
        group.addView(actions);
        add(content, group);
    }

    private TextView priorSet(List<Store.Entry> previous, int index) {
        String label = "—";
        if (index < previous.size()) {
            Store.Entry entry = previous.get(index);
            label = Store.kg(entry.grams) + "×" + entry.reps;
        }
        return text(label, 12, muted, false);
    }

    private void sheetCell(LinearLayout row, TextView view, float weight) {
        view.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, -2, weight);
        cell.setMargins(dp(2), dp(2), dp(2), dp(2));
        row.addView(view, cell);
    }

    private EditText sheetInput(String value, String label, boolean decimal, Consumer<String> changed) {
        int type = InputType.TYPE_CLASS_NUMBER | (decimal ? InputType.TYPE_NUMBER_FLAG_DECIMAL : 0);
        EditText valueField = input(value, "—", type, decimal ? 9 : 5, changed);
        valueField.setContentDescription(label);
        valueField.setPadding(dp(3), dp(8), dp(3), dp(8));
        valueField.setTextSize(16);
        valueField.setMinHeight(dp(48));
        valueField.setBackground(rounded(field, 9));
        valueField.setBackgroundTintList(null);
        return valueField;
    }

    private void logSheetSet(Store.Workout workout, Store.Set set, List<Store.Set> pending, boolean editing) {
        if (editing) { message("Finish the existing workout edit before logging more sets."); return; }
        long grams;
        int reps;
        try {
            grams = set.grams();
            reps = set.repetitions();
            if (grams < 0 || reps < 1) throw new NumberFormatException();
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            message("Enter a weight in kg and at least 1 rep.");
            return;
        }
        Store.Set completed = new Store.Set(set.exercise, set.name);
        completed.weight = Store.kg(grams);
        completed.reps = Integer.toString(reps);
        workout.sets.add(completed);
        try { store.save(workout); }
        catch (android.database.SQLException failure) {
            workout.sets.remove(completed);
            message("Could not save this set. Your entries are still here.");
            return;
        }
        pending.remove(set);
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(shell.getWindowToken(), 0);
        refreshSheet();
    }

    private void refreshSheet() {
        int offset = scroll.getScrollY();
        history();
        ScrollView target = scroll;
        target.post(() -> target.scrollTo(0, offset));
    }

    private void openDay(LocalDate date) {
        diaryDay = date;
        expandedExercise = 0;
        history();
    }

    private void pickDiaryDay() {
        DatePickerDialog picker = new DatePickerDialog(this,
                (view, year, monthIndex, day) -> openDay(LocalDate.of(year, monthIndex + 1, day)),
                diaryDay.getYear(), diaryDay.getMonthValue() - 1, diaryDay.getDayOfMonth());
        picker.getDatePicker().setMaxDate(System.currentTimeMillis());
        picker.show();
    }

    private Map<Long, List<Store.Set>> groupSets(Store.Workout workout) {
        Map<Long, List<Store.Set>> groups = new LinkedHashMap<>();
        for (Store.Set set : workout.sets) groups.computeIfAbsent(set.exercise, key -> new ArrayList<>()).add(set);
        return groups;
    }

    private void resumeDraft() {
        draft = storedDraft();
        if (draft != null) editor();
    }

    private void details(long id) {
        Store.Workout workout = store.workout(id);
        if (workout == null) { history(); return; }
        screen(workout.title.isEmpty() ? "Workout" : workout.title);
        shell.setTag("details");
        add(content, button("‹ Daily log", false, this::history));
        add(content, text(workout.date.format(DATE), 15, muted, false));
        Map<Long, List<Store.Set>> groups = new LinkedHashMap<>();
        for (Store.Set set : workout.sets) groups.computeIfAbsent(set.exercise, key -> new ArrayList<>()).add(set);
        for (List<Store.Set> sets : groups.values()) {
            LinearLayout group = card();
            add(group, text(sets.get(0).name, 19, ink, true));
            long best = -1;
            for (Store.Entry entry : store.entries(sets.get(0).exercise)) {
                if (earlierWorkout(entry, workout)) best = Math.max(best, entry.grams);
            }
            boolean previous = best >= 0;
            for (Store.Set set : sets) {
                long weight = set.grams();
                boolean record = RecordRules.isRecord(previous, best, weight);
                add(group, text(Store.kg(weight) + " kg × " + set.reps +
                        (record ? "   🏆 Personal record" : ""), 15, record ? gold : ink, record));
                best = Math.max(best, weight);
            }
            add(content, group);
        }
        add(content, button("Edit workout", false, () -> replaceDraft(() -> {
            draft = store.workout(id);
            editor();
        })));
        add(content, button("Repeat workout", true, () -> repeat(id)));
    }
    private void repeat(long id) {
        replaceDraft(() -> {
            draft = store.workout(id);
            if (draft == null) { history(); return; }
            draft.id = 0;
            draft.date = LocalDate.now();
            editor();
        });
    }
    private void replaceDraft(Runnable open) {
        if (storedDraft() == null) { open.run(); return; }
        new AlertDialog.Builder(this).setMessage("Replace the unfinished draft?")
            .setNegativeButton("Cancel", null).setPositiveButton("Replace", (dialog, which) -> {
                clearDraft();
                open.run();
            }).show();
    }
    private static boolean earlierWorkout(Store.Entry entry, Store.Workout workout) {
        return entry.id != workout.id && !entry.date.isAfter(workout.date)
            && (workout.id == 0 || !entry.date.equals(workout.date) || entry.id < workout.id);
    }

    private EditText input(String value, String label, int type, int max, Consumer<String> update) {
        EditText edit = new EditText(this);
        edit.setTextColor(ink);
        edit.setHintTextColor(muted);
        edit.setBackgroundTintList(ColorStateList.valueOf(blue));
        edit.setTextSize(16);
        edit.setSingleLine(true);
        edit.setInputType(type);
        edit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
        edit.setHint(label);
        edit.setContentDescription(label);
        edit.setText(value);
        edit.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { update.accept(s.toString()); }
            @Override public void afterTextChanged(Editable s) {}
        });
        return edit;
    }
    private void editor() {
        showingProgress = false;
        showingSettings = false;
        persistDraft();
        screen(draft.id == 0 ? "Log workout" : "Edit workout");
        LinearLayout top = row();
        share(top, button("‹ Workouts", false, this::confirmBack));
        share(top, button("Discard draft", false, () -> new AlertDialog.Builder(this)
            .setMessage("Discard these unsaved workout changes?")
            .setNegativeButton("Cancel", null).setPositiveButton("Discard", (dialog, which) -> {
                clearDraft();
                history();
            }).show()));
        add(content, top);
        add(content, input(draft.title, "Workout name (optional)", InputType.TYPE_CLASS_TEXT, 60, value -> { draft.title = value; persistDraft(); }));
        LocalDate date = draft.date;
        add(content, button(date.format(DATE), false, () -> {
            DatePickerDialog picker = new DatePickerDialog(this, (view, year, m, day) -> {
                draft.date = LocalDate.of(year, m + 1, day);
                editor();
            }, date.getYear(), date.getMonthValue() - 1, date.getDayOfMonth());
            picker.getDatePicker().setMaxDate(System.currentTimeMillis());
            picker.getDatePicker().setMinDate(java.sql.Date.valueOf("1900-01-01").getTime());
            picker.show();
        }));

        Store.Workout savedWorkout = draft.id == 0 ? null : store.workout(draft.id);
        Map<Long, List<Store.Set>> groups = new LinkedHashMap<>();
        for (Store.Set set : draft.sets) groups.computeIfAbsent(set.exercise, key -> new ArrayList<>()).add(set);
        for (List<Store.Set> sets : groups.values()) {
            Store.Set first = sets.get(0);
            LinearLayout group = card();
            LinearLayout exerciseHeader = row();
            share(exerciseHeader, text(first.name, 19, ink, true));
            Button exerciseHistory = button("History", false, () -> {
                selectExercise(first.exercise);
                progress();
            });
            exerciseHistory.setContentDescription(first.name + " history");
            exerciseHeader.addView(exerciseHistory, new LinearLayout.LayoutParams(dp(76), -2));
            add(group, exerciseHeader);
            List<Store.Entry> prior = store.entries(first.exercise);
            Store.Entry last = null;
            long best = -1;
            for (Store.Entry entry : prior) {
                if (!earlierWorkout(entry, draft)) continue;
                best = Math.max(best, entry.grams);
                last = last == null || entry.id != last.id ? entry : Store.heavier(last, entry);
            }
            if (last != null) add(group, text("Last workout · " + lift(last) + " · " + last.date.format(DATE), 13, muted, false));
            List<Store.Set> savedSets = new ArrayList<>();
            if (savedWorkout != null) for (Store.Set set : savedWorkout.sets) {
                if (set.exercise == first.exercise) savedSets.add(set);
            }
            boolean hasPreviousRecord = best >= 0;
            for (int index = 0; index < sets.size(); index++) {
                Store.Set set = sets.get(index);
                LinearLayout fields = row();
                TextView number = text(String.valueOf(index + 1), 14, muted, true);
                fields.addView(number, new LinearLayout.LayoutParams(dp(26), -2));
                share(fields, input(set.weight, "kg", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL, 9, value -> { set.weight = value; persistDraft(); }));
                share(fields, input(set.reps, "Reps", InputType.TYPE_CLASS_NUMBER, 5, value -> { set.reps = value; persistDraft(); }));
                Button remove = button("×", false, () -> { draft.sets.remove(set); redrawEditor(false); });
                remove.setContentDescription("Remove set " + (index + 1) + " of " + set.name);
                fields.addView(remove, new LinearLayout.LayoutParams(dp(48), -2));
                add(group, fields);
                if (index < savedSets.size() && savedWorkout.date.equals(date)) {
                    Store.Set savedSet = savedSets.get(index);
                    long weight = savedSet.grams();
                    if (RecordRules.isRecord(hasPreviousRecord, best, weight)
                            && set.weight.equals(savedSet.weight) && set.reps.equals(savedSet.reps)) {
                        TextView trophy = text("🏆  Personal record", 13, gold, true);
                        trophy.setContentDescription("Set " + (index + 1) + " personal record");
                        add(group, trophy);
                    }
                    best = Math.max(best, weight);
                }
            }
            LinearLayout setActions = row();
            share(setActions, button("+ Add set", false, () -> {
                Store.Set added = new Store.Set(first.exercise, first.name);
                Store.Set previousSet = sets.get(sets.size() - 1);
                added.weight = previousSet.weight;
                added.reps = previousSet.reps;
                draft.sets.add(added);
                redrawEditor(false);
            }));
            if (last != null) {
                long previousId = last.id;
                share(setActions, button("Use last sets", false, () -> {
                    Runnable use = () -> {
                        int position = draft.sets.indexOf(first);
                        draft.sets.removeAll(sets);
                        List<Store.Set> copies = new ArrayList<>();
                        for (Store.Set set : store.workout(previousId).sets) {
                            if (set.exercise == first.exercise) copies.add(set);
                        }
                        draft.sets.addAll(position, copies);
                        redrawEditor(false);
                    };
                    boolean hasValues = sets.stream().anyMatch(set -> !set.weight.isEmpty() || !set.reps.isEmpty());
                    if (!hasValues) use.run();
                    else new AlertDialog.Builder(this).setMessage("Replace these sets with the ones from your last workout?")
                        .setNegativeButton("Cancel", null).setPositiveButton("Replace sets", (dialog, which) -> use.run()).show();
                }));
            }
            add(group, setActions);
            add(content, group);
        }
        add(content, button("+ Add exercises", false, () -> chooseMultiple(java.util.Collections.emptySet(), selected -> {
            draft.sets.addAll(selected);
            redrawEditor(true);
        })));
        add(content, button("Save workout", true, this::save));
        if (draft.id != 0) add(content, button("Delete workout", false, () ->
                new AlertDialog.Builder(this).setMessage("Delete this workout and its sets?")
                    .setNegativeButton("Cancel", null).setPositiveButton("Delete", (dialog, which) -> {
                        store.delete(draft.id);
                        clearDraft();
                        history();
                    }).show()));
    }
    private void redrawEditor(boolean bottom) {
        int offset = scroll.getScrollY();
        editor();
        ScrollView target = scroll;
        target.post(() -> { if (bottom) target.fullScroll(View.FOCUS_DOWN); else target.scrollTo(0, offset); });
    }
    private void save() {
        if (draft.sets.isEmpty()) { message("Add at least one set."); return; }
        for (Store.Set set : draft.sets) {
            try {
                if (set.grams() < 0 || set.repetitions() < 1) throw new NumberFormatException();
            } catch (IllegalArgumentException | ArithmeticException invalid) {
                message("Enter a valid weight in kg and a positive rep count for " + set.name + ".");
                return;
            }
        }
        try { store.save(draft); }
        catch (android.database.SQLException failure) { message("Could not save this workout. Your entries are still here."); return; }
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(shell.getWindowToken(), 0);
        message("Workout saved");
        long savedId = draft.id;
        clearDraft();
        draft = null;
        details(savedId);
    }
    private void message(String label) { Toast.makeText(this, label, Toast.LENGTH_LONG).show(); }
    private void confirmBack() { persistDraft(); history(); }
    @Override public void onBackPressed() {
        if (draft != null && showingProgress) editor();
        else if (draft != null) confirmBack();
        else if (showingProgress || showingSettings || ("details".equals(shell.getTag()) || "sheetPicker".equals(shell.getTag()))) history();
        else super.onBackPressed();
    }

    private void openSheetPicker(java.util.Set<Long> excluded, Consumer<List<Store.Set>> picked) {
        screen("Add exercises");
        shell.setTag("sheetPicker");
        Button back = plainButton("‹ Today’s sheet", this::history);
        back.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        add(content, back);

        Map<Long, Store.Set> selected = new LinkedHashMap<>();
        LinearLayout rows = card();
        Button confirm = button("Add exercises", true, () -> {
            if (!selected.isEmpty()) picked.accept(new ArrayList<>(selected.values()));
        });
        confirm.setEnabled(false);
        Runnable updateCount = () -> {
            int count = selected.size();
            confirm.setEnabled(count > 0);
            confirm.setText(count == 0 ? "Add exercises" : "Add " + count + (count == 1 ? " exercise" : " exercises"));
            confirm.setAlpha(count == 0 ? 0.55f : 1f);
        };
        Consumer<String> filter = query -> {
            rows.removeAllViews();
            String needle = query.trim().toLowerCase(java.util.Locale.ROOT);
            for (Store.Set set : store.exercises()) {
                if (excluded.contains(set.exercise) || !set.name.toLowerCase(java.util.Locale.ROOT).contains(needle)) continue;
                android.widget.CheckBox choice = new android.widget.CheckBox(this);
                choice.setText(set.name);
                choice.setTextColor(ink);
                choice.setTextSize(16);
                choice.setMinHeight(dp(48));
                choice.setButtonTintList(ColorStateList.valueOf(blue));
                choice.setChecked(selected.containsKey(set.exercise));
                choice.setOnCheckedChangeListener((view, checked) -> {
                    if (checked) selected.put(set.exercise, set); else selected.remove(set.exercise);
                    updateCount.run();
                });
                rows.addView(choice);
            }
            if (rows.getChildCount() == 0) add(rows, text("No matching exercises", 15, muted, false));
        };
        EditText search = input("", "Search exercises", InputType.TYPE_CLASS_TEXT, 60, filter);
        search.setBackground(rounded(field, 11));
        search.setBackgroundTintList(null);
        search.setPadding(dp(14), dp(10), dp(14), dp(10));
        search.setMinHeight(dp(48));
        add(content, search);
        add(content, rows);
        add(content, plainButton("+ Create exercise", () -> createExercise(set -> {
            if (excluded.contains(set.exercise)) { message("This exercise is already on the sheet."); return; }
            selected.put(set.exercise, set);
            search.setText("");
            filter.accept("");
            updateCount.run();
        })));
        LinearLayout footer = column();
        footer.setPadding(dp(20), dp(8), dp(20), dp(5));
        footer.setBackgroundColor(surface);
        add(footer, confirm);
        shell.addView(footer);
        filter.accept("");
        updateCount.run();
    }

    private void chooseMultiple(java.util.Set<Long> excluded, Consumer<List<Store.Set>> picked) {
        LinearLayout wrapper = column();
        wrapper.setPadding(dp(16), 0, dp(16), 0);
        LinearLayout choices = column();
        ScrollView results = new ScrollView(this);
        results.addView(choices);
        List<Store.Set> all = store.exercises();
        Map<Long, Store.Set> selected = new LinkedHashMap<>();
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Add exercises").setView(wrapper)
                .setNegativeButton("Cancel", null).setNeutralButton("Create exercise", null)
                .setPositiveButton("Add selected", null).create();
        Consumer<String> filter = query -> {
            choices.removeAllViews();
            String needle = query.trim().toLowerCase(java.util.Locale.ROOT);
            for (Store.Set result : all) {
                if (excluded.contains(result.exercise) || !result.name.toLowerCase(java.util.Locale.ROOT).contains(needle)) continue;
                android.widget.CheckBox check = new android.widget.CheckBox(this);
                check.setText(result.name);
                check.setTextColor(ink);
                check.setButtonTintList(ColorStateList.valueOf(blue));
                check.setMinHeight(dp(46));
                check.setChecked(selected.containsKey(result.exercise));
                check.setOnCheckedChangeListener((view, checked) -> {
                    if (checked) selected.put(result.exercise, result); else selected.remove(result.exercise);
                    Button add = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
                    add.setEnabled(!selected.isEmpty());
                    add.setText("Add " + selected.size() + " selected");
                });
                choices.addView(check);
            }
            if (choices.getChildCount() == 0) add(choices, text("No matching exercises", 15, muted, false));
            results.scrollTo(0, 0);
        };
        wrapper.addView(input("", "Search exercises", InputType.TYPE_CLASS_TEXT, 60, filter));
        wrapper.addView(results, new LinearLayout.LayoutParams(-1,
                Math.min(dp(320), getResources().getDisplayMetrics().heightPixels / 3)));
        filter.accept("");
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            dialog.dismiss();
            picked.accept(new ArrayList<>(selected.values()));
        });
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view -> createExercise(set -> {
            if (excluded.contains(set.exercise)) { message("This exercise is already on the sheet."); return; }
            selected.put(set.exercise, set);
            all.clear();
            all.addAll(store.exercises());
            filter.accept("");
            Button add = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            add.setEnabled(true);
            add.setText("Add " + selected.size() + " selected");
        }));
    }

    private void chooseExercise(boolean allowCreate, Consumer<Store.Set> picked) {
        LinearLayout wrapper = column();
        wrapper.setPadding(dp(16), 0, dp(16), 0);
        ScrollView listScroll = new ScrollView(this);
        LinearLayout choices = column();
        listScroll.addView(choices);
        List<Store.Set> exercises = store.exercises();
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Choose exercise").setView(wrapper)
                .setNegativeButton("Cancel", null).create();
        if (allowCreate) dialog.setButton(AlertDialog.BUTTON_POSITIVE, "Create exercise",
                (ignored, which) -> createExercise(picked));
        Consumer<String> refresh = query -> {
            choices.removeAllViews();
            String filter = query.trim().toLowerCase(java.util.Locale.ROOT);
            for (Store.Set item : exercises) {
                if (!item.name.toLowerCase(java.util.Locale.ROOT).contains(filter)) continue;
                add(choices, button(item.name, false, () -> { dialog.dismiss(); picked.accept(item); }));
            }
            if (choices.getChildCount() == 0) add(choices, text("No matching exercises", 15, muted, false));
            listScroll.scrollTo(0, 0);
        };
        wrapper.addView(input("", "Search exercises", InputType.TYPE_CLASS_TEXT, 60, refresh));
        int listHeight = Math.min(dp(320), getResources().getDisplayMetrics().heightPixels / 3);
        wrapper.addView(listScroll, new LinearLayout.LayoutParams(-1, listHeight));
        refresh.accept("");
        dialog.show();
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    }
    private void createExercise(Consumer<Store.Set> picked) {
        LinearLayout wrapper = column();
        wrapper.setPadding(dp(18), 0, dp(18), 0);
        EditText name = input("", "Exercise name", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, 60, value -> {});
        wrapper.addView(name);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Create exercise").setView(wrapper)
                .setNegativeButton("Cancel", null).setPositiveButton("Add", null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String label = name.getText().toString().trim().replaceAll("\\s+", " ");
            if (label.isEmpty()) { name.setError("Enter an exercise name"); return; }
            Store.Set set = store.addExercise(label);
            dialog.dismiss();
            picked.accept(set);
        });
    }

    private static String lift(Store.Entry entry) {
        return Store.kg(entry.grams) + " kg × " + entry.reps;
    }
    private void progress() {
        showingProgress = true;
        showingSettings = false;
        screen("Progress");
        if (draft != null) add(content, button("‹ Back to workout", false, this::editor));
        List<Store.Set> exercises = store.exercises();
        if (exercise == 0) {
            Store.Set initial = exercises.get(0);
            for (Store.Set candidate : exercises) if (!store.entries(candidate.exercise).isEmpty()) {
                initial = candidate;
                break;
            }
            selectExercise(initial.exercise);
        }
        String name = "";
        for (Store.Set item : exercises) if (item.exercise == exercise) name = item.name;
        add(content, button(name + "  ▾", false, () -> chooseExercise(false, set -> {
            selectExercise(set.exercise);
            progress();
        })));

        List<Store.Entry> entries = store.entries(exercise);
        Map<Long, Store.Entry> workouts = new LinkedHashMap<>();
        Map<LocalDate, Store.Entry> days = new LinkedHashMap<>();
        for (Store.Entry entry : entries) {
            workouts.put(entry.id, Store.heavier(workouts.get(entry.id), entry));
            days.put(entry.date, Store.heavier(days.get(entry.date), entry));
        }
        List<Store.Entry> trend = new ArrayList<>(workouts.values());
        LinearLayout chart = card();
        add(chart, text("Heaviest set per workout", 17, ink, true));
        if (trend.isEmpty()) add(chart, text("Log a set to start tracking this exercise.", 14, muted, false));
        else {
            Store.Entry last = trend.get(trend.size() - 1);
            add(chart, text(lift(last), 25, ink, true));
            add(chart, text("Latest workout · " + last.date.format(DATE), 13, muted, false));
            Chart graph = new Chart(trend);
            chart.addView(graph, new LinearLayout.LayoutParams(-1, dp(154)));
        }
        add(content, chart);

        LinearLayout calendar = card();
        LinearLayout header = row();
        Button prev = button("‹", false, () -> changeMonth(-1));
        prev.setContentDescription("Previous month");
        Button next = button("›", false, () -> changeMonth(1));
        next.setContentDescription("Next month");
        TextView label = text(month.format(MONTH), 17, ink, true);
        label.setGravity(Gravity.CENTER);
        header.addView(prev, new LinearLayout.LayoutParams(dp(44), -2));
        share(header, label);
        header.addView(next, new LinearLayout.LayoutParams(dp(44), -2));
        add(calendar, header);
        LinearLayout weekdays = row();
        for (String nameOfDay : new String[]{"M", "T", "W", "T", "F", "S", "S"}) {
            TextView dayLabel = text(nameOfDay, 12, muted, true);
            dayLabel.setGravity(Gravity.CENTER);
            share(weekdays, dayLabel);
        }
        calendar.addView(weekdays);
        int start = month.atDay(1).getDayOfWeek().getValue() - 1;
        int cells = ((start + month.lengthOfMonth() + 6) / 7) * 7;
        for (int index = 0; index < cells; index += 7) {
            LinearLayout week = row();
            for (int weekday = 0; weekday < 7; weekday++) {
                int day = index + weekday - start + 1;
                if (day < 1 || day > month.lengthOfMonth()) {
                    share(week, new View(this));
                    continue;
                }
                LocalDate date = month.atDay(day);
                Store.Entry set = days.get(date);
                Button dateButton = button(day + (set == null ? "" : " •"), date.equals(selectedDate), () -> {
                    selectedDate = date;
                    refreshProgress();
                });
                if (!date.equals(selectedDate) && set == null) dateButton.setTextColor(muted);
                dateButton.setContentDescription(date.format(DATE) + (set == null ? ", no sets logged" : ", " + lift(set)));
                dateButton.setSelected(date.equals(selectedDate));
                share(week, dateButton);
            }
            calendar.addView(week);
        }
        add(calendar, text("• Workout logged", 12, muted, false));
        if (selectedDate != null) {
            Store.Entry set = days.get(selectedDate);
            add(calendar, text(selectedDate.format(DATE), 15, ink, true));
            add(calendar, text(set == null ? "No sets logged for this exercise." : "Heaviest set · " + lift(set), 14, muted, false));
        }
        Store.Entry previous = null;
        LocalDate today = LocalDate.now();
        for (Store.Entry entry : days.values()) if (entry.date.isBefore(today)) previous = entry;
        if (previous != null) {
            Store.Entry lastDate = previous;
            add(calendar, button("Last session before today\n" + previous.date.format(DATE) + " · " + lift(previous), false, () -> {
                selectedDate = lastDate.date;
                month = YearMonth.from(selectedDate);
                refreshProgress();
            }));
        }
        add(content, calendar);
        if (draft == null) nav();
    }
    private void selectExercise(long id) {
        exercise = id;
        selectedDate = null;
        for (Store.Entry entry : store.entries(id)) selectedDate = entry.date;
        month = selectedDate == null ? YearMonth.now() : YearMonth.from(selectedDate);
    }
    private void changeMonth(int offset) {
        YearMonth target = month.plusMonths(offset);
        if (target.getYear() < 1900 || target.isAfter(YearMonth.now())) return;
        month = target;
        selectedDate = null;
        refreshProgress();
    }
    private void refreshProgress() {
        int offset = scroll.getScrollY();
        progress();
        ScrollView target = scroll;
        target.post(() -> target.scrollTo(0, offset));
    }

    private void settings() {
        draft = null;
        showingSettings = true;
        showingProgress = false;
        screen("Settings");
        LinearLayout backup = card();
        add(backup, text("Workout data", 19, ink, true));
        add(backup, text("Stored on this device", 14, muted, false));
        add(backup, button("Export backup", false, () -> {
            Intent export = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);
            export.setType("application/json").putExtra(Intent.EXTRA_TITLE, "GymTracker-" + LocalDate.now() + ".json");
            startActivityForResult(export, EXPORT_BACKUP);
        }));
        add(backup, button("Restore backup", false, () -> {
            Intent restore = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);
            restore.setType("*/*");
            startActivityForResult(restore, RESTORE_BACKUP);
        }));
        add(content, backup);

        LinearLayout updates = card();
        add(updates, text("App updates", 19, ink, true));
        add(updates, text("Installed version " + installedVersion(), 14, muted, false));
        Button check = button(checkingUpdate ? "Checking for updates…" : "Check for updates", true, this::checkUpdates);
        check.setEnabled(!checkingUpdate);
        add(updates, check);
        add(updates, button("Open GitHub Releases ↗", false, () -> {
            Intent page = new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/" + RELEASE_REPO + "/releases"));
            try { startActivity(page); }
            catch (android.content.ActivityNotFoundException unavailable) { message("No browser available."); }
        }));
        add(content, updates);
        nav();
    }

    private String installedVersion() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (android.content.pm.PackageManager.NameNotFoundException impossible) { return "1.1"; }
    }
    private void checkUpdates() {
        if (checkingUpdate) return;
        checkingUpdate = true;
        settings();
        String version = installedVersion();
        updateWorker.execute(() -> {
            try {
                Updates.Release release = Updates.latest(RELEASE_REPO, version);
                runOnUiThread(() -> {
                    if (!finishUpdateCheck()) return;
                    if (release == null) { message("You’re using the latest version."); return; }
                    if (!showingSettings) return;
                    new AlertDialog.Builder(this).setTitle("Version " + release.version + " available")
                        .setMessage(release.notes.isEmpty() ? "Ready to download." : release.notes)
                        .setNegativeButton("Later", null)
                        .setPositiveButton("Download & install", (dialog, which) -> downloadUpdate(release)).show();
                });
            } catch (Exception failure) {
                runOnUiThread(() -> {
                    if (finishUpdateCheck()) message("Couldn’t check for updates. Check your connection or open GitHub Releases.");
                });
            }
        });
    }
    private boolean finishUpdateCheck() {
        if (isFinishing() || isDestroyed()) return false;
        checkingUpdate = false;
        if (showingSettings) settings();
        return true;
    }
    private void downloadUpdate(Updates.Release release) {
        checkingUpdate = true;
        settings();
        message("Downloading and verifying the update…");
        updateWorker.execute(() -> {
            try {
                Updates.download(getApplicationContext(), release);
                runOnUiThread(() -> {
                    if (finishUpdateCheck() && showingSettings) installUpdate();
                });
            } catch (Exception failure) {
                runOnUiThread(() -> {
                    if (finishUpdateCheck()) message("The update couldn’t be downloaded or verified.");
                });
            }
        });
    }
    private void installUpdate() {
        if (!getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(this).setTitle("Allow app updates")
                .setMessage("Android needs permission to install an update from Gym Tracker.")
                .setNegativeButton("Cancel", null).setPositiveButton("Open Android settings", (dialog, which) -> {
                    Intent permissions = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName()));
                    try { startActivityForResult(permissions, ALLOW_INSTALL); }
                    catch (android.content.ActivityNotFoundException unavailable) { message("Open GitHub Releases to install the update."); }
                }).show();
            return;
        }
        Intent install = new Intent(Intent.ACTION_VIEW)
            .setDataAndType(Uri.parse("content://" + getPackageName() + ".update" + UpdateFileProvider.PATH),
                    "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(install); }
        catch (android.content.ActivityNotFoundException unavailable) { message("Android’s package installer is unavailable."); }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == ALLOW_INSTALL) {
            if (getPackageManager().canRequestPackageInstalls()
                    && new java.io.File(getCacheDir(), Updates.APK).isFile()) installUpdate();
            return;
        }
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri file = data.getData();
        if (request == EXPORT_BACKUP) {
            try (java.io.OutputStream stream = getContentResolver().openOutputStream(file)) {
                if (stream == null) throw new java.io.IOException("Missing destination");
                stream.write(store.backup().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                message("Backup exported.");
            } catch (Exception failure) { message("Could not export the backup."); }
        } else if (request == RESTORE_BACKUP) {
            new AlertDialog.Builder(this).setTitle("Replace workout data?")
                .setMessage("Restoring replaces your current workouts, exercises, and unfinished draft with this backup.")
                .setNegativeButton("Cancel", null).setPositiveButton("Restore backup", (dialog, which) -> {
                    try (java.io.InputStream stream = getContentResolver().openInputStream(file)) {
                        store.restore(new org.json.JSONObject(WorkoutFiles.read(stream, 16 * 1024 * 1024)));
                        clearDraft();
                        sheetRows.clear();
                        expandedExercise = 0;
                        exercise = 0;
                        message("Backup restored.");
                        history();
                    } catch (Exception failure) { message("Could not restore this backup. Your data is unchanged."); }
                }).show();
        }
    }

    private final class Chart extends View {
        private final List<Store.Entry> points;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Chart(List<Store.Entry> points) {
            super(MainActivity.this);
            this.points = points;
            StringBuilder description = new StringBuilder("Heaviest set per workout. ");
            for (Store.Entry point : points) description.append(point.date.format(DATE)).append(", ").append(lift(point)).append(". ");
            setContentDescription(description.toString());
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        }
        @Override protected void onDraw(Canvas canvas) {
            paint.setTextSize(dp(11));
            paint.setStrokeWidth(dp(1));
            long low = Long.MAX_VALUE, high = 0;
            for (Store.Entry point : points) {
                low = Math.min(low, point.grams);
                high = Math.max(high, point.grams);
            }
            if (high == low) {
                low = Math.max(0, low - 1000);
                high += 1000;
            }
            float left = Math.max(paint.measureText(Store.kg(low)), paint.measureText(Store.kg(high))) + dp(11);
            float right = getWidth() - dp(8);
            float top = dp(16);
            float bottom = getHeight() - dp(25);
            if (right <= left || bottom <= top) return;
            paint.setColor(line);
            canvas.drawLine(left, top, right, top, paint);
            canvas.drawLine(left, bottom, right, bottom, paint);
            paint.setColor(muted);
            canvas.drawText(Store.kg(high), 0, top + dp(4), paint);
            canvas.drawText(Store.kg(low), 0, bottom + dp(4), paint);
            Store.Entry first = points.get(0), last = points.get(points.size() - 1);
            DateTimeFormatter shortDate = DateTimeFormatter.ofPattern("d MMM");
            canvas.drawText(first.date.format(shortDate), left, bottom + dp(17), paint);
            long days = last.date.toEpochDay() - first.date.toEpochDay();
            if (days > 0) {
                String end = last.date.format(shortDate);
                canvas.drawText(end, right - paint.measureText(end), bottom + dp(17), paint);
            }
            paint.setColor(blue);
            paint.setStrokeWidth(dp(2));
            float priorX = 0, priorY = 0;
            for (int index = 0; index < points.size(); index++) {
                Store.Entry point = points.get(index);
                float fraction = days == 0 ? (points.size() == 1 ? .5f : (float) index / (points.size() - 1))
                    : (float) (point.date.toEpochDay() - first.date.toEpochDay()) / days;
                float x = left + (right - left) * fraction;
                float y = bottom - (bottom - top) * (float) (point.grams - low) / (high - low);
                if (index > 0) canvas.drawLine(priorX, priorY, x, y, paint);
                canvas.drawCircle(x, y, dp(4), paint);
                priorX = x;
                priorY = y;
            }
        }
    }
}
