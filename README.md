# Tremolo

Tremolo measures arm and hand tremor with a smartwatch, so that people with a deep brain
stimulation (DBS) implant can compare their programs and settings with numbers instead of
impressions.

It is an Android phone app with a companion Wear OS app. The watch takes short recordings of
wrist movement at random moments the wearer cannot predict. The phone analyses them and shows,
once a trial is over, how much tremor there was with each setting.

**Want to use it?** [Download Tremolo](https://github.com/franssenm/tremolo/releases) and follow
the [step-by-step install guide](docs/INSTALL.md). No computer and no programming needed. It is
free, and available in eleven languages.

> **Tremolo is not a medical device.** The method has not been clinically validated. Change
> stimulation only as your clinician allows, and discuss any results with them.

## Screenshots

The phone pictures show the example data built into the app (Settings → Show an example), not a real person's results.

<p>
  <img src="docs/screenshots/home.png" width="19%" alt="Home screen with a running trial">
  <img src="docs/screenshots/progress.png" width="19%" alt="Progress of a running trial, without results">
  <img src="docs/screenshots/report.png" width="19%" alt="Report of a finished trial">
  <img src="docs/screenshots/report-by-hour.png" width="19%" alt="Tremor by hour of the day">
  <img src="docs/screenshots/compare.png" width="19%" alt="Comparison of two settings">
</p>

On the watch: the status with the buttons for logging an event from the wrist, and further down the guided tests.

<p>
  <img src="docs/screenshots/watch-home.png" width="19%" alt="Watch app: status and the first log button">
  <img src="docs/screenshots/watch-log.png" width="19%" alt="Watch app: more log buttons and the guided tests">
</p>

## Why

Someone with DBS for dystonia, essential tremor or Parkinson's disease often has several
programs to choose from. Judging which one works best is hard: tremor varies through the day,
and knowing which program is active colours how you feel about it. Tremolo tries to remove
both problems:

- **Hidden, random measuring.** During a trial the watch gives no sign of when it measures.
- **Blinded results.** While a trial runs the phone shows only how much has been collected,
  never what was found. Results appear when the trial ends.
- **Like-for-like comparison.** Recordings made while walking, in large movement or asleep are
  left out, and the app warns when two settings were measured under different circumstances:
  another time of day, another activity, or another kind of day.

## What it does

**Trials and plans**
- A trial measures one DBS setting for a number of hours or days.
- A plan runs several settings in a random order, with repeats and a settling-in period after
  each switch. Setting names can be hidden behind letters until the plan is finished.
- A progress screen shows what a running trial has collected, day by day, without results.
- The phone notifies you when the watch has stopped sending measurements.
- A finished trial can be deleted from its report.
- A trial keeps a copy of the setting it was measured on. Changing or deleting a setting
  afterwards does not alter finished results.
- When you switch program while a trial is running, you can record the switch. Measurements
  from that moment on count for the new setting.
- DBS settings can be added or changed at any time, also while a trial is running. Values are
  typed by side of the body, as a patient's remote shows them; the app names the brain side
  next to it, and the report for the DBS programmer lists both.
- A setting can carry a photo of the programmer screen, which can be enlarged and zoomed. The
  app can read amplitude, pulse width, frequency and contacts from the photo and propose them
  for you to check. This happens on the phone and has been tried on one programmer layout.
- The same program at another amplitude can be saved as a setting of its own, so each
  amplitude gets its own results.
- Optionally the watch keeps measuring when no trial is running. Those measurements appear
  only in the timeline and never count towards a trial.

**Results**
- Time with tremor, tremor strength and tremor frequency, each with a confidence interval.
- Breakdown by hour of the day, by day, by rest versus activity, and by kind of day.
- A data-quality verdict for every trial.
- Comparison of settings, or of single trials of the same setting, with a check on whether
  the comparison is fair.
- The same comparison per part of the day: morning, afternoon, early evening and late evening.
  Tremor follows the clock, so a setting measured mostly in the evening looks better over the
  whole day than it is. A part of the day gets a verdict only when both settings have at least
  three days of measurements in it.
- A plain-language summary for a clinician and a technical report for a DBS programmer, as
  PDF, plus the raw numbers as CSV.
- An export of all finished trials in one zip file: per trial the measurements, ratings and
  events as CSV, and a description of the setting and the circumstances as JSON.

**What you can add yourself**
- A daily rating of tremor, side effects and mood. On the day of a switch the rating counts
  for the trial that covered most of the daytime.
- Up to four symptoms of your own, such as a neck pull, scored with the daily rating and
  averaged per setting.
- The kind of day: working at home, working away from home, or a day off, also for earlier
  days. Tremor can differ more between these than between two settings.
- Events such as medication, caffeine, stress or poor sleep, from the phone, a home-screen
  widget, or the watch (app, tile and complication). Side effects of stimulation have quick
  picks, so the time they happened is on record for the DBS programmer.
- Medication reminders.
- Guided tests: rest and posture tests on the watch; tapping, spiral drawing and speech on the
  phone.
- Sleep times from Health Connect, used to leave out measurements taken while asleep. Without
  them, sleep is estimated from long stretches in which the arm stayed still.

**Making it fit you**
- An example with made-up trials, to see what the results look like before collecting your own.
- Calibration with labelled recordings teaches the analysis your own tremor frequency.
- A guided session: a series of everyday tasks, such as holding the arms out, pouring, writing
  and brushing teeth. The watch records each one and you score the tremor from 0 (none) to 4
  (severe). These scored recordings show how well the detection agrees with your own judgement.
- The hand you write with. A watch on that hand sees more everyday movement, which makes
  tremor harder to measure; the report mentions it.
- Time zones: after a journey, older results keep the time of day of the place where they were
  measured. The app notes every change of zone, and an earlier one can be added in the settings.
- Three measuring paces, from about 4 to about 15 checks an hour.
- English, Dutch, French, German, Spanish, Italian, Portuguese, Japanese, Korean, Chinese
  (Simplified) and Arabic. Only English and Dutch were written by a speaker of the language;
  the others are unchecked translations.

## Privacy

Everything stays on your phone. There is no account, no server and no analytics, and the app
has no permission to use the internet. Data leaves the phone only when you share a report or
save a backup yourself. See the [privacy policy](docs/privacy.md).

## How the measuring works

1. The watch records 20 seconds of gyroscope and accelerometer data at 50 Hz.
2. The phone computes a power spectrum and looks for a sustained rhythm in the 3–12 Hz band
   (or your own calibrated range).
3. Each recording is labelled as rest, activity, walking or large movement. Only rest and
   activity count towards the results. A recording counts for the trial that was running when
   it was made, whatever the watch believed at that moment.
4. Trials are summarised with bootstrap confidence intervals that resample whole days first
   and recordings within them second, because recordings of one day are not independent. Two
   settings are compared only when each has at least 30 usable recordings.

The watch only records and sends. All analysis happens on the phone, so recordings can be
re-analysed when the method improves.

## How well it works

The detection is a set of hand-made rules, and it has been checked in three ways. None of
them is a clinical validation.

- **An open dataset.** On PADS, the Parkinson's Disease Smartwatch dataset published on
  PhysioNet, the rules report tremor in about 7% of the recordings of healthy people at rest or holding a
  posture, and they tell people with essential tremor apart from healthy people almost always.
- **Artificial tremor.** Known tremor mixed into real recordings is found nearly completely
  when the arm is still, and only about half of the time when the arm is in use.
- **Scored recordings of one wearer.** With the arm still, the detection agrees well with the
  wearer's own scores. With the hand in use it is less reliable: rhythmic hand work, such as
  brushing teeth, can be reported as tremor, and slight tremor during movement can be missed.

What follows from this:

- The figure for the arm at rest is the most trustworthy one.
- A comparison of two settings stays meaningful when the watch is on the same wrist and the
  days are alike, because the errors are then the same on both sides.
- Tremor strength is wrist rotation speed, not a clinical severity score.

## Requirements

- An Android phone with Android 8.0 or newer.
- A Wear OS watch with Wear OS 3 or newer, with a gyroscope. Development and testing happen on
  a Pixel Watch.
- On the watch, Tremolo must be allowed to set alarms (Settings → Apps → Special app access →
  Alarms & reminders). Without it a dozing watch makes far fewer checks than planned. The
  watch app asks for this when it is missing.

## Installing without building

Ready-made files for the phone and the watch are on the
[releases page](https://github.com/franssenm/tremolo/releases). The phone app installs by
opening the file. The watch app has to be sent to the watch; [docs/INSTALL.md](docs/INSTALL.md)
explains how to do that from the phone, without a computer, step by step.

## Building

The project is a standard Gradle build with four modules:

| Module    | What it is                                                          |
|-----------|---------------------------------------------------------------------|
| `:shared` | Plain Kotlin: signal processing, phone–watch protocol, statistics, translations |
| `:wear`   | The Wear OS app                                                     |
| `:app`    | The phone app                                                       |
| `:bench`  | A command-line bench that replays recordings through the analysis   |

You need JDK 17 or newer (the one bundled with Android Studio works) and the Android SDK with
platform 36.

```sh
./gradlew :shared:test                              # unit tests
./gradlew :app:assembleDebug :wear:assembleDebug    # both apps
```

Install `app/build/outputs/apk/debug/app-debug.apk` on the phone and
`wear/build/outputs/apk/debug/wear-debug.apk` on the watch. Both apps share one application
id and must be signed with the same key, or the phone and watch cannot talk to each other.

Release builds (`:app:bundleRelease :wear:bundleRelease`) are signed with the upload key
described in a `keystore.properties` file in the project root, with the entries `storeFile`,
`storePassword`, `keyAlias` and `keyPassword`. That file is never checked in. Without it,
release builds fall back to the debug key, which is fine for testing but not for the Play
Store. The watch build's version code is the phone's plus a million, because both share one
application id.

Translations live in `shared/src/main/resources/i18n/`, one tab-separated file per language,
keyed by the English text.

## The bench

The bench runs the same analysis code as the app over recordings on a computer. It is how a
change to the detection is judged before it reaches the phone. It needs a folder that holds a
copy of the phone's recordings (`raw/`) and the lists that `tools/export_windows.py` writes
from a copy of the app's database. With the `prefs.xml` from the same backup next to the
database, times of day follow the time zones the wearer was in. Keep that folder outside the
repository: it is personal data.

```sh
python tools/export_windows.py <copy of tremolo.db> <data folder>
./gradlew :bench:run --args="<data folder>"              # the audit
./gradlew :bench:run --args="<command> <data folder>"    # everything else
```

| Command    | What it reports                                                            |
|------------|----------------------------------------------------------------------------|
| (none)     | The audit: signal quality, recovery of artificial tremor, false alarms, repeatability |
| `settings` | Finished settings side by side, per part of the day                        |
| `labels`   | Guided-session scores against the current and candidate rules              |
| `pads`     | The analysis over the open PADS dataset: `pads <PADS folder> <data folder>` |
| `compare`  | A candidate rule against the current rules: `compare <data folder> <PADS folder>` |

The other commands (`trace`, `steady`, `hours`, `posture`, `explore`, `agree`) answer narrower
questions; see `bench/src/main/kotlin/app/tremolo/bench/Main.kt`. Every command writes a
Markdown report into the data folder. The comparison of settings leaves out a trial that is
still running, so that it does not break the blinding.

## Status

Tremolo is an early, personal project (version 0.1.0), built by someone with DBS for their own
use and in the hope that it helps others. It works end to end, but it has been tested by one
person on one phone and one watch. Expect rough edges, and treat the numbers as an aid to a
conversation with your clinician, not as a diagnosis.

## Licence

Copyright (C) 2026 Marc Franssen

Tremolo is free software: you can redistribute it and/or modify it under the terms of the
GNU General Public License, version 3 or (at your option) any later version, as published by
the Free Software Foundation. The full text is in [LICENSE](LICENSE).

In short: anyone may use, change and share Tremolo free of charge, and a changed version that
is passed on must stay open under the same terms.

Tremolo is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without
even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. It has
not been certified as a medical device and has not been clinically validated.
