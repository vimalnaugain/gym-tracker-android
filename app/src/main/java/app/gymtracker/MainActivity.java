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
    private Store.Workout trainingWorkout;
    private Store.Set trainingSet, editTarget;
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
    private int background, surface, ink, muted, blue, onBlue, line, gold, field;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        background = dark ? 0xff181526 : 0xfff6f3ff;
        surface = dark ? 0xff251f36 : 0xffffffff;
        ink = dark ? 0xfff6f6fc : 0xff1c1c24;
        muted = dark ? 0xffb9b9c8 : 0xff565666;
        blue = dark ? 0xffcbb6ff : 0xff5935cf;
        onBlue = dark ? 0xff241746 : 0xffffffff;
        line = dark ? 0xff42424d : 0xffdedee7;
        gold = dark ? 0xffffd174 : 0xff815400;
        field = dark ? 0xff392e51 : 0xffeee7ff;
        if (dark) setTheme(android.R.style.Theme_Material_NoActionBar);
        getWindow().setStatusBarColor(background);
        getWindow().setNavigationBarColor(background);
        getWindow().getDecorView().setSystemUiVisibility(dark ? 0 :
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        store = new Store(this);
        preferences = getSharedPreferences("local", MODE_PRIVATE);
        if (state != null && state.containsKey("diaryDay")) diaryDay = LocalDate.parse(state.getString("diaryDay"));
        if (state != null && state.containsKey("trainingExercise")) {
            long id = state.getLong("trainingWorkout");
            trainingWorkout = id == 0 ? new Store.Workout() : store.workout(id);
            if (trainingWorkout != null) {
                trainingWorkout.date = diaryDay;
                trainingSet = new Store.Set(state.getLong("trainingExercise"), state.getString("trainingName"));
                trainingSet.weight = state.getString("trainingWeight", "");
                trainingSet.reps = state.getString("trainingReps", "");
                int editing = state.getInt("trainingEdit", -1);
                if (editing >= 0 && editing < trainingWorkout.sets.size()) editTarget = trainingWorkout.sets.get(editing);
                trainingPage(0);
                return;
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
        if (trainingWorkout != null) {
            state.putLong("trainingWorkout", trainingWorkout.id);
            state.putLong("trainingExercise", trainingSet.exercise);
            state.putString("trainingName", trainingSet.name);
            state.putString("trainingWeight", trainingSet.weight);
            state.putString("trainingReps", trainingSet.reps);
            state.putInt("trainingEdit", trainingWorkout.sets.indexOf(editTarget));
        }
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
        share(tabs, tab("Log", !showingProgress && !showingSettings, this::history));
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
        trainingWorkout = null;
        showingProgress = false;
        showingSettings = false;
        LocalDate today = LocalDate.now();
        boolean isToday = diaryDay.equals(today);
        screen(isToday ? "Today" : diaryDay.format(DATE));
        LinearLayout dates = row();
        dates.addView(plainButton("‹", () -> openDay(diaryDay.minusDays(1))));
        share(dates, plainButton(diaryDay.format(DATE) + "  ·  Calendar", this::pickDiaryDay));
        Button next = plainButton("›", () -> openDay(diaryDay.plusDays(1)));
        next.setEnabled(!isToday);
        dates.addView(next);
        dates.getChildAt(0).setContentDescription("Previous day");
        next.setContentDescription("Next day");
        add(content, dates);
        if (!isToday) add(content, plainButton("Go to today", () -> openDay(today)));

        List<Store.Workout> sessions = store.workouts();
        Store.Workout active = new Store.Workout();
        active.date = diaryDay;
        for (Store.Workout summary : sessions) {
            if (summary.date.equals(diaryDay)) { active = store.workout(summary.id); break; }
        }
        Store.Workout current = active;
        add(content, button("+ Add exercise", true, () -> chooseExercise(true, set -> beginTraining(current, set))));
        if (active.sets.isEmpty()) {
            LinearLayout empty = card();
            add(empty, text("No sets logged", 20, ink, true));
            add(empty, text("Choose an exercise to record your first set.", 15, muted, false));
            add(content, empty);
        }
        for (Store.Workout summary : sessions) {
            if (!summary.date.equals(diaryDay)) continue;
            Store.Workout workout = summary.id == current.id ? current : store.workout(summary.id);
            if (!workout.title.isEmpty()) add(content, text(workout.title, 17, ink, true));
            for (List<Store.Set> sets : groupSets(workout).values()) {
                Store.Set first = sets.get(0);
                LinearLayout group = card();
                Button open = plainButton(first.name + "  ›", () -> beginTraining(workout, first));
                open.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                open.setTextColor(ink);
                open.setTextSize(19);
                group.addView(open);
                long best = previousBest(workout, first.exercise);
                boolean hasPrevious = best >= 0;
                for (Store.Set set : sets) {
                    add(group, setSummary(set, RecordRules.isRecord(hasPrevious, best, set.grams())));
                    best = Math.max(best, set.grams());
                }
                add(content, group);
            }
            add(content, plainButton("Workout details", () -> details(workout.id)));
        }
        if (storedDraft() != null) add(content, plainButton("Resume unfinished edit", this::resumeDraft));
        else if (isToday) for (Store.Workout summary : sessions) {
            if (!summary.date.isBefore(today)) continue;
            add(content, plainButton("Repeat previous workout", () -> repeat(summary.id)));
            break;
        }
        nav();
    }

    private void beginTraining(Store.Workout workout, Store.Set selected) {
        Store.Workout pending = storedDraft();
        if (pending != null && workout.id != 0 && pending.id == workout.id) {
            new AlertDialog.Builder(this).setTitle("Unfinished edit")
                .setMessage("Finish the existing edit to keep its changes and your new sets together.")
                .setNegativeButton("Cancel", null).setPositiveButton("Resume edit", (dialog, which) -> resumeDraft()).show();
            return;
        }
        trainingWorkout = workout;
        trainingSet = new Store.Set(selected.exercise, selected.name);
        for (Store.Entry entry : store.entries(selected.exercise)) {
            if (entry.id == workout.id || earlierWorkout(entry, workout)) {
                trainingSet.weight = Store.kg(entry.grams);
                trainingSet.reps = Integer.toString(entry.reps);
            }
        }
        editTarget = null;
        trainingPage(0);
    }

    private void trainingPage(int page) {
        showingProgress = false;
        showingSettings = false;
        if (page == 2) { selectExercise(trainingSet.exercise); progress(); return; }
        screen(trainingSet.name);
        trainingHeader(page);
        if (page == 1) { showTrainingHistory(); return; }

        Store.Entry last = null;
        for (Store.Entry entry : store.entries(trainingSet.exercise)) {
            if (earlierWorkout(entry, trainingWorkout)) last = entry;
        }
        if (last != null) add(content, text("Last session · " + lift(last) + " · " + last.date.format(DATE), 14, muted, false));
        LinearLayout form = card();
        add(form, stepper(true));
        add(form, stepper(false));
        LinearLayout actions = row();
        share(actions, plainButton(editTarget == null ? "Clear" : "Cancel edit", () -> {
            editTarget = null;
            trainingSet.weight = "";
            trainingSet.reps = "";
            trainingPage(0);
        }));
        share(actions, button(editTarget == null ? "Save set" : "Update set", true, this::saveTrainingSet));
        add(form, actions);
        if (editTarget != null) add(form, plainButton("Delete set", this::confirmDeleteTrainingSet));
        add(content, form);

        List<Store.Set> saved = groupSets(trainingWorkout).getOrDefault(trainingSet.exercise, java.util.Collections.emptyList());
        if (!saved.isEmpty()) {
            LinearLayout sets = card();
            add(sets, text("Saved sets", 17, ink, true));
            long best = previousBest(trainingWorkout, trainingSet.exercise);
            boolean hasPrevious = best >= 0;
            for (Store.Set set : saved) {
                boolean record = RecordRules.isRecord(hasPrevious, best, set.grams());
                Button entry = plainButton(set.weight + " kg × " + set.reps + (record ? "   🏆" : "") + "   ›", () -> {
                    editTarget = set;
                    trainingSet.weight = set.weight;
                    trainingSet.reps = set.reps;
                    trainingPage(0);
                });
                entry.setTextColor(record ? gold : ink);
                entry.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                add(sets, entry);
                best = Math.max(best, set.grams());
            }
            add(content, sets);
        }
        add(content, plainButton("Rest timer", this::restTimer));
    }

    private void trainingHeader(int active) {
        LinearLayout toolbar = row();
        share(toolbar, plainButton("‹ Daily log", this::history));
        share(toolbar, plainButton("Switch exercise", () -> chooseExercise(true, set -> beginTraining(trainingWorkout, set))));
        add(content, toolbar);
        LinearLayout segments = row();
        segments.setBackground(rounded(field, 14));
        String[] names = {"Log set", "History", "Chart"};
        for (int index = 0; index < names.length; index++) {
            int page = index;
            Button segment = button(names[index], index == active, () -> trainingPage(page));
            segment.setSelected(index == active);
            share(segments, segment);
        }
        add(content, segments);
    }

    private LinearLayout stepper(boolean weight) {
        String title = weight ? "Weight (kg)" : "Reps";
        LinearLayout group = column();
        add(group, text(title, 13, muted, true));
        LinearLayout controls = row();
        EditText fieldView = input(weight ? trainingSet.weight : trainingSet.reps, title,
                InputType.TYPE_CLASS_NUMBER | (weight ? InputType.TYPE_NUMBER_FLAG_DECIMAL : 0),
                weight ? 9 : 5, value -> { if (weight) trainingSet.weight = value; else trainingSet.reps = value; });
        fieldView.setGravity(Gravity.CENTER);
        fieldView.setTextSize(24);
        Button minus = plainButton("−", () -> adjustSet(fieldView, weight, -1));
        minus.setContentDescription("Decrease " + title);
        controls.addView(minus, new LinearLayout.LayoutParams(dp(48), -2));
        share(controls, fieldView);
        Button plus = plainButton("+", () -> adjustSet(fieldView, weight, 1));
        plus.setContentDescription("Increase " + title);
        controls.addView(plus, new LinearLayout.LayoutParams(dp(48), -2));
        group.addView(controls);
        return group;
    }

    private void adjustSet(EditText fieldView, boolean weight, int direction) {
        long current;
        try { current = weight ? trainingSet.grams() : trainingSet.repetitions(); }
        catch (IllegalArgumentException | ArithmeticException invalid) { current = 0; }
        if (weight) {
            long grams = Math.max(0, Math.min(999999000L, current + direction * 2500L));
            fieldView.setText(Store.kg(grams));
        } else fieldView.setText(Long.toString(Math.max(1, Math.min(99999, current + direction))));
    }

    private void saveTrainingSet() {
        long grams;
        int reps;
        try {
            grams = trainingSet.grams();
            reps = trainingSet.repetitions();
            if (grams < 0 || reps < 1) throw new NumberFormatException();
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            message("Enter a weight in kg and at least 1 rep.");
            return;
        }
        Store.Set saved = new Store.Set(trainingSet.exercise, trainingSet.name);
        saved.weight = Store.kg(grams);
        saved.reps = Integer.toString(reps);
        int position = editTarget == null ? trainingWorkout.sets.size() : trainingWorkout.sets.indexOf(editTarget);
        if (editTarget == null) trainingWorkout.sets.add(saved);
        else trainingWorkout.sets.set(position, saved);
        try { store.save(trainingWorkout); }
        catch (android.database.SQLException failure) {
            if (editTarget == null) trainingWorkout.sets.remove(position);
            else trainingWorkout.sets.set(position, editTarget);
            message("Could not save this set. Your entries are still here.");
            return;
        }
        editTarget = null;
        trainingSet.weight = saved.weight;
        trainingSet.reps = saved.reps;
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(shell.getWindowToken(), 0);
        message("Set saved");
        trainingPage(0);
    }

    private void confirmDeleteTrainingSet() {
        new AlertDialog.Builder(this).setTitle("Delete this set?")
            .setMessage("This removes the selected set from your workout history.")
            .setNegativeButton("Cancel", null).setPositiveButton("Delete", (dialog, which) -> {
                int position = trainingWorkout.sets.indexOf(editTarget);
                if (position < 0) return;
                Store.Set removed = trainingWorkout.sets.remove(position);
                try {
                    if (trainingWorkout.sets.isEmpty()) {
                        store.delete(trainingWorkout.id);
                        trainingWorkout.id = 0;
                    } else store.save(trainingWorkout);
                } catch (android.database.SQLException failure) {
                    trainingWorkout.sets.add(position, removed);
                    message("Could not delete the set.");
                    return;
                }
                editTarget = null;
                trainingPage(0);
            }).show();
    }

    private void showTrainingHistory() {
        List<Store.Entry> entries = store.entries(trainingSet.exercise);
        LinearLayout session = null;
        long id = -1;
        for (int index = entries.size() - 1; index >= 0; index--) {
            Store.Entry entry = entries.get(index);
            if (!earlierWorkout(entry, trainingWorkout)) continue;
            if (entry.id != id) {
                session = card();
                add(session, text(entry.date.format(DATE), 16, ink, true));
                add(content, session);
                id = entry.id;
            }
            add(session, plainButton(lift(entry) + "  ·  Use values", () -> {
                editTarget = null;
                trainingSet.weight = Store.kg(entry.grams);
                trainingSet.reps = Integer.toString(entry.reps);
                trainingPage(0);
            }));
        }
        if (session == null) add(content, text("Previous sessions will appear here after you log this lift.", 15, muted, false));
    }

    private long previousBest(Store.Workout workout, long exerciseId) {
        long best = -1;
        for (Store.Entry entry : store.entries(exerciseId)) {
            if (earlierWorkout(entry, workout)) best = Math.max(best, entry.grams);
        }
        return best;
    }

    private LinearLayout setSummary(Store.Set set, boolean record) {
        LinearLayout line = row();
        share(line, text(set.weight + " kg", 15, ink, true));
        share(line, text(set.reps + " reps", 14, muted, false));
        if (record) line.addView(text("🏆", 17, gold, true));
        return line;
    }

    private void restTimer() {
        new AlertDialog.Builder(this).setTitle("Rest timer").setItems(
            new String[]{"60 seconds", "90 seconds", "120 seconds"}, (dialog, choice) -> {
                TextView time = text("", 28, ink, true);
                time.setGravity(Gravity.CENTER);
                AlertDialog countdown = new AlertDialog.Builder(this).setTitle("Rest timer")
                    .setView(time).setNegativeButton("Close", null).create();
                android.os.CountDownTimer timer = new android.os.CountDownTimer((60 + 30L * choice) * 1000, 250) {
                    @Override public void onTick(long remaining) {
                        long seconds = (remaining + 999) / 1000;
                        time.setText(String.format(java.util.Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60));
                    }
                    @Override public void onFinish() { time.setText("Rest complete"); }
                };
                countdown.setOnDismissListener(ignored -> timer.cancel());
                countdown.show();
                timer.start();
            }).show();
    }

    private void openDay(LocalDate date) {
        diaryDay = date;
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
        if (trainingWorkout != null && showingProgress) trainingPage(0);
        else if (trainingWorkout != null) history();
        else if (draft != null && showingProgress) editor();
        else if (draft != null) confirmBack();
        else if (showingProgress || showingSettings || "details".equals(shell.getTag())) history();
        else super.onBackPressed();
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
        screen(trainingWorkout == null ? "Progress" : trainingSet.name);
        if (trainingWorkout != null) trainingHeader(2);
        else if (draft != null) add(content, button("‹ Back to workout", false, this::editor));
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
        if (trainingWorkout == null) add(content, button(name + "  ▾", false, () -> chooseExercise(false, set -> {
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
        if (draft == null && trainingWorkout == null) nav();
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
