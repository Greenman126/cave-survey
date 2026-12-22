# Lineplot

The **Lineplot** button on the shot list opens a plan and an extended profile of the survey.
The screen only reads the shots already in memory. It never writes to the survey folder.

## On the screen

- **Plan / Profile** switch views. **Splays** and **Labels** show or hide them.
- Pinch or drag to move around. **+**, **−** and double-tap zoom in steps, which is easier
  with gloves. **Fit** brings the whole survey back.
- Tap a station to see how far it is east, north and above or below the first station.
- The first station has a green ring. The scale bar sits top left; the plan has a north arrow.
- A loop that doesn't close is reported under the plot with its miss (in the survey's unit, feet or metres) and percent.
  In the profile, the leg that closes a loop is drawn dashed from one end.

## How positions are worked out (for now)

`cavesurvey.core.plot.SimpleTraverse` walks the legs out from the first station:

- deleted and excluded shots are left out; duplicate and surface legs still place stations
  (surface legs are drawn blue)
- several shots between the same two stations are averaged
- length units, grads and declination follow `survey.txt`, as in `survey.svx`
- loops are **not** adjusted: the miss is reported and the closing leg drawn to where the
  station already is
- stations not joined to the first one are drawn as a separate piece 10 m to the east

The extended profile (`ExtendedProfile.unfold`) lays each leg flat by its horizontal length,
running right unless a shot's `extend` says `left`, `right` or `vertical`.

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
