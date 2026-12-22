# Designing for the Galaxy Tab Active2

Most of the cavers this app is for use a Samsung Galaxy Tab Active, most often the Active2.
The app is built to its limits and must keep working on newer Tab Actives.

## The Tab Active2 (SM-T390 Wi-Fi, SM-T395 LTE, SM-T397U US carriers)

| | | What it means for the app |
|---|---|---|
| Android | Shipped with 7.1; updated to 8.1, then 9 (One UI 1.0), its last major version | `minSdk 26` (Android 8.0). A tablet still on 7.1 needs Samsung's free update first. |
| Screen | 8.0 inch TFT, 1280 x 800, about 189 ppi, 480 nits | Laid out for about 960 x 600 dp sideways (unconfirmed; see below), and still works at 1280 x 800 dp or 600 dp wide upright. |
| Touch | Glove Touch and Wet Touch modes | Every control at least 64 dp tall, nothing everyday needs a long press (only the optional remote buttons, behind a long press on the instrument button, and archiving a survey, by a long press on it in the survey list). |
| Pen | IP68 S Pen (Wacom), no Bluetooth | Not used yet; sketching (phase 4 and 5) reads it as a stylus with pressure. |
| Chip and memory | Exynos 7870, 3 GB (some listings say 2 GB) | Small app, no heavy libraries, files read in one pass (20,000 shots read in about 0.25 s on a desktop). |
| Storage | 16 GB plus microSD | Warns below 200 MB free. A second backup copy on the SD card comes later. |
| Bluetooth | 4.2 with Low Energy | Enough for the BRIC4 (phase 2) and DistoX X310 (phase 3). |
| Battery | 4,450 mAh, swappable | Survey can be killed at any moment by a battery swap; the safety layer covers that. |
| Build | IP68, MIL-STD-810G | Dark theme with high contrast for headlamp use. |

Sources: Samsung's Galaxy Tab Active2 data sheet (May 2018), GSMArena's spec page, and
SamMobile's report of the Android 9 update (June 2019).

## Storage across Android versions

- Android 8 to 10 (the Active2): surveys are written straight to `Documents/CaveSurvey`
  after the user allows storage once.
- Android 11 and later (Active3 onwards): the app creates its own files there with no
  permission. After a reinstall, Android may not let the new install read the old files;
  they stay safe on the tablet. A "reopen a survey folder" button using Android's folder
  picker is planned for phase 1.

## Newer Tab Actives

Active3 (8 inch, 1920 x 1200, Android 10 to 13), Active4 Pro (10.1 inch), Active5 (8 inch,
Android 14 and later). The layout switches to two panes from 720 dp wide, handles
edge-to-edge screens, and targets Android 15 (API 35).

## Still to try on a real Tab Active2

- Screen density: how many dp wide the screen really is sideways and upright.
- Typing shots with gloves in Glove Touch mode, and whether the number keyboard has a minus
  key (the app has its own up/down button either way).
- The storage permission prompt and that surveys appear in `Documents/CaveSurvey` in My Files.
- Speed of the shot list on the Exynos 7870 with a few thousand shots.
- Pulling the battery while saving, then checking the recovery screen.

## Screen pictures

Drawn by Robolectric on Android 9 at the sizes the Tab Active2 may report (CI redraws them
on every run). They show the layout, not how it feels with gloves.

| Sideways, 960 dp | Sideways, 853 dp | Upright, 600 dp |
|---|---|---|
| ![](screens/shot-list-sideways-960dp.png) | ![](screens/shot-list-sideways-853dp.png) | ![](screens/shot-list-upright-600dp.png) |

Recovery screen after a crash with one damaged line:

![](screens/recovery-sideways-960dp.png)
