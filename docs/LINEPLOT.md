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

## Passage size (LRUD) at a station

Tap a station on the plan or profile and its left, right, up and down show under its position,
in the survey's unit. Type a size into any box; it is saved to `shots.log` when the keyboard's
Done is pressed, another box is picked, or another station (or none) is tapped. A side never
typed shows the estimate from the station's splays in grey, or nothing when no splay points
that way. Clearing a box goes back to the estimate.

The estimate: the passage runs along the bisector of the leg in (from the station reached
first) and the leg out (the one that goes on most nearly straight); a station with one leg uses
that leg. Left and right are level and square to that, up and down are vertical. A splay counts
for a side when it points within 45° of it, and gives its distance along that side, so splays to
a flat wall agree whatever their angle. The splay nearest square decides; when three or more lie
within 20°, their middle value does, so one splay into a hole or onto a boulder doesn't throw it
off. A splay within 15° of any leg at the station points down a passage (a side branch, the pitch
below) rather than at a wall, so it counts for no side. Legs steeper than 75° don't decide which
way the passage runs. A side with no splay that fits stays blank.

The survey sheet, Walls and Compass use the same sizes: typed sides as typed, the rest as
estimated. Walls gets each station's size on its own line with the way the passage faces there.
Compass gets it on the leg leaving each station, and a station no leg leaves (the end of a
passage) gets a zero-length shot to itself to carry it.
