# Gym Tracker

A native Android workout log for Android 8.0 and later. Train offline, record sets in kilograms, and see exercise history, a progress chart, and a calendar of your lifts. Workouts and drafts live on the device. There is no account, sync or analytics.

[Download the latest signed APK](https://github.com/vimalnaugain/gym-tracker-android/releases/latest)

- **Daily log** opens on today. Choose an exercise, enter kilograms and reps with the number fields or plus and minus buttons, and save each set immediately. Tap a saved set to revise it. Use the calendar to log another date.
- **Workout details** lets you edit a saved workout or repeat it as a draft.
- **Progress** shows the heaviest set per workout and the heaviest set on each training day.
- **Settings** exports and restores local backups and checks GitHub Releases when you request an update.

Open the project in Android Studio with Android SDK 34 and JDK 17, or build it with Gradle 8.7 and `gradle :app:assembleDebug`.

The release APK keeps the same application ID, `app.gymtracker`. Each release must increase `versionCode`, use a matching version name and release tag (such as `1.1` and `v1.1`), and include `GymTracker.apk` and `GymTracker.apk.sha256`. Releases must use the original signing key to update existing installations. The debug build has its own key unless configured otherwise.
