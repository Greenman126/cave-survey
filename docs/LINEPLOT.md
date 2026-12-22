# Lineplot

The **Lineplot** button on the shot list opens a plan, an extended profile, a projected profile
and a 3D view of the survey. The screen only reads the shots already in memory. It never writes
to the survey folder.

## On the screen

- **Plan / Profile / Projected / 3D** switch views. **Splays** and **Labels** show or hide them.
- Pinch or drag to move around. **+**, **−** and double-tap zoom in steps, which is easier
  with gloves. **Fit** brings the whole survey back.
- Tap a station to see how far it is east, north and above or below the first station.
- The first station has a green ring. The scale bar sits top left; the plan has a north arrow.
- A loop that doesn't close is reported under the plot with its miss (in the survey's unit, feet or metres) and percent.
  In the profile, the leg that closes a loop is drawn dashed from one end.

## Projected profile

The survey seen from the side, looking along one compass bearing, as Survex and Therion draw an
elevation. Nothing is unrolled, so loops stay closed and every station has one place, but a
passage running towards you or away is drawn shorter.

- The bearing is picked under the toolbar: drag round the compass dial (the amber arrow is the
  way you look, the eye is where you stand) or tap it, step **−15° −5° +5° +15°**, or press
  **Best**, which looks square to the line the stations spread along most, with the first
  station on the left.
- While the bearing is being picked the plot tips forward by 18° and swivels round, so the
  cave is seen turning in three dimensions, legs behind drawn fainter. A moment after the last
  touch it settles level: the projected profile at that bearing. The zoom stays the same at
  every bearing, so the cave turns in place.
- It opens at the bearing the projected sketch uses (`sketches/projected-facing.txt`), or at
  Best. Picking another bearing here is only a look; the sketch keeps its own.
- Small compass axes at the top right show which way north, east and up lie.

## 3D

The whole survey turned in the hand, drawn without perspective so lengths across the screen
stay true. One finger turns it: across spins it round, up and down tips it. Two fingers move
and zoom. **Top** looks straight down, north up (the plan); **Level** looks level (a projected
profile); **Spin** turns it slowly until touched. Legs behind the middle of the cave are drawn
fainter, and the compass axes show the turn. Tap a station to see where it is.

`cavesurvey.core.plot.Turn(facing, tilt)` does the turning for both: facing is the bearing you
look along, tilt how far you look down (0 level, 90 straight down).
`ProjectedProfile.project(layout, facing)` gives a `Profile` like the extended profile's, so
the sketch draws on it the same way.

## How positions are worked out (for now)

`cavesurvey.core.plot.SimpleTraverse` walks the legs out from the first station:

- deleted and excluded shots are left out; duplicate and surface legs still place stations
  (surface legs are drawn blue)
- several shots between the same two stations are averaged
- length units, grads and declination follow `survey.txt`, as in `survey.svx`
- loops are **not** adjusted: the miss is reported and the closing leg drawn to where the
  station already is
- stations not joined to the first one are drawn as a separate piece 10 m to the east

The extended profile (`ExtendedProfile.unfold`) lays each leg flat by its horizontal length.
The first leg runs right. A shot's `extend` (`left`, `right` or `vertical`, seen walking from
the shot's from-station to its to-station) sets its leg's way; a leg with none carries on the
way the passage before it went.

## Extended profile direction on the shot list

The **EXT** column on the shot list shows each leg's arrow: → right, ← left, ↕ vertical, seen
from the shot's from-station. A grey arrow follows the passage; a white bold one was set.
Tap the arrow for **Right**, **Left**, **Vertical** or **Follow the passage**. The choice goes
to every shot of that leg (a BRIC4 leg is three shots; a shot taken from the other end gets
the opposite), as an `edit ... extend=left` line in `shots.log`. Splays have no arrow: they
follow their station.

The lineplot's profile and the profile sketch use the same directions. When a leg is turned
round, sketch strokes tied to it flip over sideways with it, so the roof stays on top
(`LegFrame.mirrored`).

Exports: the CSV has an **Extend** column, and the Survex file ends with the set directions
as comments in the spec file form of Survex's `extend` program (`; *eleft survey.1 survey.2`).
Cavern has no command for them, and Walls and Compass files have no place for them.

## Swapping in Survex

Station placing sits behind one interface, so cavern can replace the traverse without
touching the screen:

```kotlin
fun interface SurveyLayout {
    fun layout(info: SurveyInfo, shots: List<Shot>): Layout
}
```

`Layout` holds stations (`name`, `at: Xyz` in metres, x east, y north, z up), legs (with the
shot ids they came from and surface/duplicate marks), splays, the start station, loop misses,
plain-language notes and a short `method` label shown on screen. Station names are the names
as typed in the app, not the cleaned names written to `survey.svx`, so a cavern-backed layout
maps them back. `PlotScreen(model, method = …)` takes any `SurveyLayout`; it defaults to
`SimpleTraverse`. `ExtendedProfile` works from any `Layout`.
