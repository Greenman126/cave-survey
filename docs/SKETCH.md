# Sketching

The sketch screen draws over the plan, the extended profile or the projected profile, with cave map
symbols, line styles, weights, presets and toolbar slots. It opens from the **Sketch** button on the
shot list.

## Symbols and drawing

All of it is the app's own code and drawings. Symbol names and meanings follow the usual cave map
symbols and Therion's names for them; the shapes and decorations are drawn for this app.

| Part | Where |
|---|---|
| Symbols (68 points to draw with and one retired, 27 lines, 4 areas, plus label and station) | `lib/sketch/.../sketch/SymbolCatalog.kt` |
| Symbol kinds, line bases, repeated shapes, slope-fan swell, area patterns | `lib/sketch/.../sketch/Symbols.kt` |
| Drawing lines, areas and points | `SketchRenderer` in `lib/sketch/.../sketch/Render.kt` |
| Line styles Fine, Smooth, Simplified, Straight, Snap 22.5/45/90, hook trimming | `Strokes.kt` |
| Presets Fine, Smooth, Straight, Snap; weights Thin 1, Standard 2, Thick 5 | `Preset.DEFAULTS`, `WeightSlot.DEFAULTS` |
| Toolbar rows A and B and the quick row | `Toolbar.DEFAULT` |

A drawn item stores its symbol's Therion name (`pit`, `u:slope-fan`, `stalactite`), never its
shape, so symbols can be redrawn and every saved sketch still opens with the new drawings. A
name the app doesn't know is drawn as a plain line or a small ring and kept as it is.

How a line is drawn: its base (solid, dashed, dotted, none, or two rails for meanders), then
shapes repeated along it at a set spacing (pit and chimney ticks, slope hachures, fault teeth,
flowstone bumps), then an arrowhead for the arrow lines. Sizes are in line widths, so they grow
with the weight. Shapes stand on the left of the direction the line was drawn; **Reverse**
puts them on the other side. A slope's hachures swell from their plain length at the ends
to twice as long in the middle, a slope fan's to three times (Shorter and Longer change that per line). Areas get a tint, a
pattern cut to the outline (water: lines, sump: crosshatch, clay: dashes, bedrock: bricks) and a
border.

The detail line (saved as `u:user`, called User line before) is drawn half as thick as the
chosen weight, in an off-white (bone, `#ded3bb`) ink on the screen that prints black like the walls. Wall and detail look
alike on the buttons, so their pictures carry a **w** and a **d**.

Ceiling height (`u:ceiling-height`, a circle) and ledge drop (`u:ledge-drop`, a square) ask for
a number when placed (a number keyboard; a comma counts as a decimal point). The number sits in
the middle and the circle or square grows to fit it, on the screen, in the SVG and in the PDF.

Sand is a stipple of fine dots. The round breakdown symbol (`boulder`) is retired: it is no
longer in the picker, search or a toolbar slot (an older toolbar file loses it and gains ceiling
height and ledge drop at the end of row B), but a sketch that used it still draws it as before.

Smooth lines: the stroke is cut at its sharp corners, then each piece is covered by as few
cubic curves as stay within 5 cm of the pen's points. Every style first drops a pen hook: up to
four points at either end that turn sharply (more than 60°) away from the stroke, but only
within 3 dp on the screen of the end, so a line always starts where the pen went down and ends
where it lifted, whatever spacing the preset keeps between pen points.

Sizes: one weight unit is 0.2 mm on paper at the drawing scale, so standard lines (weight 2)
are 0.4 mm and point symbols about 3 mm across.

## What is simpler

- No experience levels: every tool is on the screen.
- One properties panel (Select mode, tap an item) instead of a dialog per item type:
  symbol, weight, reverse, close, size, turn, text, delete.
- Cross-section viewports, reference images and the title block come later.

## Using it

The screen keeps its controls to thin rows of icons, so the drawing gets the room: the tools
at the top, symbol picking and how new lines look at the bottom. Holding any icon shows its name; a tap always does
the job, so nothing needs a long press with gloves.

- **Top bar**: back, the survey name with Saved or what is not saved yet, the five modes
  (pencil Draw, eraser Erase, curve with points Edit, pointer Select, four arrows Move), the
  line joining switch (orange when a new line of this symbol joins the end of one before), the
  view (plan, extended profile, projected profile; on a phone one icon with a menu), the scrap
  (a stack of sheets with the scrap number), the projected profile's facing (a compass), the
  drawing settings (sliders), Undo and Redo. Sideways it is one row; upright the five modes
  get a second row under the name. A red warning icon appears when changes could not be
  saved; tapping it saves again. The settings panel drops down over the drawing with
  **Drawing scale** and **Pen only**.
- **Bottom bar**: symbol picking, then how new lines look. A letter button steps through rows
  A, B and Quick, the row's symbols follow, one tap each (picking one switches to Draw), and the
  arrow opens **All symbols** and **Change slots**. After a thin divider at the right end: the
  smooth curves switch (orange S curve: Smooth, the default every time the sketch opens; grey:
  Fine, kept as drawn), the preset menu (Fine, Smooth, Straight, Snap) and the weight menu
  (Thin, Standard, Thick). A tap anywhere on the drawing closes a panel.
- The chosen item's panel (Select or Edit with an item tapped) shows above the bar on a phone
  and at the side on a tablet, only while an item is chosen.
- Zoom in, zoom out, **Fit** (four corners) and **Paper** (a page) sit at the bottom right.

- **Draw**: one finger or the pen draws with the chosen tool. Two fingers move and zoom.
  Holding the S Pen's side button, or using its eraser end, erases.
- **Erase**: while Erase is picked, every point of every line, area and symbol in the scrap
  shows as a blue dot, and a ring follows the pen while it is down (14 dp across the radius).
  Only the points the ring passes over are taken: they turn red, and the line is drawn as it
  will be left, with the old line faint behind. A line crossed between its points is left
  alone. When the pen lifts, an open line is shortened or cut in two (a piece of one point
  goes); a closed line opens where points went; an area keeps its outline through the points
  left and goes with fewer than three; a symbol goes when its point is taken. One stroke is
  one undo step. See `PointEraser` in lib/sketch.
- **Select**: tap an item to open its panel. Drag one of its blue points to move that point,
  or drag the item to move it all. In Select and Edit a press that shakes by less than the
  phone's touch slop (about 8 dp) is still a tap, so a finger picks items as reliably as a pen.
- **Move**: one finger moves the view, for gloves.
- **Pen only**: only the pen draws and erases; a finger moves the view. A finger still picks
  and moves items in Select and Edit.
- **Drawing scale**: each survey's sketches are drawn for a paper scale, chosen under
  **Drawing scale**: 20 or 40 ft to the inch for feet surveys (20 is the default), 1:200 or
  1:500 for metres surveys. Line weights, symbols and lettering are sized on that paper like
  pen work on a hand-drawn page (a standard wall 0.4 mm, a breakdown block about 5 mm,
  lettering 3.5 mm), so at 40 ft to the inch they cover twice as much cave. Changing the scale
  moves nothing. It is kept in `sketches/drawing-scale.txt`, shared by plan and profile.
- **Grid and scale**: the grid is graph paper at the drawing scale: 10 squares to the inch,
  bold every inch (2 ft and 20 ft at 20 ft to the inch), or millimetres with bold
  centimetres for metres surveys. Finer lines fade in as you zoom in and step up by ten as
  you zoom out, so the grid never jumps. The scale bar at the bottom left is a round length
  with its length under it. **Paper** zooms to true paper size on the
  screen. The grid is only on the screen; the SVG file does not have it.
- **Projected profile**: the third view, an elevation seen facing one compass bearing
  (see `docs/LINEPLOT.md`). On a phone the three views share one button with a menu. The first
  time it opens it faces broadside to the cave and saves that bearing in
  `sketches/projected-facing.txt`, so it never turns by itself as shots are added. The bearing
  button beside the scrap button (say **045°**) opens a picker where the line plot swivels round
  as the bearing changes; **Use** turns the view. What is drawn follows its legs, like a Survex
  loop closure: a big change is shown first, to **Reshape** or **Keep as drawn**. A leg seen
  end on has no length on the page, so strokes near it tie to the legs around it. Water closes
  level here too.
- **Scraps**: each view can be drawn in several scraps, one passage or one trip each. The
  **Scrap** button in the top bar (a stack of sheets) shows which scrap is on the screen and opens a strip with every
  scrap (and how many items it has), **+ New scrap**, and **Behind**. A new scrap is a clean
  page with the centreline and stations; the walls of the other scraps show faintly behind it
  so the new passage lines up with them. **Behind** steps through Walls (the default), All and
  None. Only the scrap on the screen can be drawn on, erased or picked in Select. Undo and Redo
  work on the scrap on the screen; each scrap has its own list. **Fit** shows every scrap.
  The sketch opens on the scrap last drawn in, or on the last scrap. A new scrap that is
  never drawn in leaves no files and is gone when the sketch closes.
- **Name, join, delete**: **Name, join, delete…** on the scrap strip works on the scrap on the
  screen. A name (up to 40 characters) shows on the strip, the top bar, the SVG's title and the
  exported layer; a blank name goes back to "Scrap 2". **Join into** another scrap moves every
  item there as drawn, ties to the legs and all, and the joined scrap goes. **Delete scrap…**
  asks first. Straight after a join or a delete, the strip shows what happened with an
  **Undo**, and the top bar's Undo does the same, putting both scraps back exactly; drawing
  anything after that ends it, so Undo never takes away lines drawn over a join. The only
  scrap can't be deleted (erase it instead). **Deleted (n)** on the strip lists deleted scraps
  and brings one back from its files. One that was joined comes back as its own scrap; its
  copy in the other scrap stays.
- **Change slots**: tap a slot, then choose a symbol for it. The toolbar is kept in
  `Documents/CaveSurvey/sketch-toolbar.txt`.

## Files

Each survey folder gets a `sketches/` folder:

| File | Holds | Written |
|---|---|---|
| `plan-1.log`, `profile-1.log` | Every stroke and edit of scrap 1, one line each with a checksum | Appended and synced before the stroke counts |
| `plan-1.svg`, `profile-1.svg` | The whole of scrap 1 | Replaced atomically every 50 changes and when the screen closes; the last 20 copies are in `backups/` |
| `plan-2.log`, `plan-2.svg`, … | Scrap 2 and on, the same way | The same |
| `projected-1.log`, `projected-1.svg`, … | The projected profile's scraps, the same way | The same |
| `projected-facing.txt` | The bearing the projected profile faces | Replaced atomically when it changes |
| `scraps.txt` | Scrap names, and which scraps are deleted (and what each was joined into) | Replaced whole, atomically, on each rename, delete, join, undo or bring-back |

Each scrap is a sketch of its own: its own log, SVG, backups, item numbers and undo list, so a
crash or a damaged file in one scrap touches no other.

Deleting a scrap only marks it in `scraps.txt`: its log and SVG stay, so there is no moment in
a delete when a crash can lose anything, and an SD card backup copies the mark along with the
files (a card restore shows the same scraps). A deleted scrap's number is never given to a new
scrap, so its files and backups are never mixed up with another's. A join first adds the
copies to the other scrap's log, synced, and only then marks the joined scrap deleted, so a
crash between the two leaves both scraps whole (the drawing twice), never neither. Undoing a
join brings the joined scrap back first, then takes the copies out, in the same spirit. Scrap 1 is the sketch a survey had
before scraps came, so older surveys open with their drawing as scrap 1 and nothing changes on
disk. When the sketch screen closes, the scrap on the screen is written, and any other scrap
that changed (a reshape, say).

The SVG opens in any browser or Inkscape. Each item is one `<g>` element: its `cs:item`
attribute is the app's record (symbol, weight, points and the legs they are tied to), and
inside are the shapes as drawn, pit ticks and patterns included, so other programs
show them. White ink is written black for paper. The page is in metres at 1:100.

Opening a sketch reads the SVG and replays the log lines made after it. A damaged log line
is skipped; a damaged SVG is replaced by its newest good backup, and the log keeps the lines
since the snapshot before the newest, so nothing is lost. `SketchCrashTest` kills a
stand-in app at random moments while it draws and rewrites the SVG, and checks that no
saved stroke is lost; a second run draws in two scraps by turns and checks both.

## When Survex closes a loop

Every point of a line or area is tied to its nearest leg (by the leg's shot id): how far
along it is and how far to its side. Near a junction it is tied to up to three legs,
weighted by closeness, so lines bend smoothly. Symbols keep their size and turn with their
leg. Pit ticks and the like are redrawn from the moved line.

When new station positions arrive (Survex, or the quick traverse before Survex has run),
every scrap of the view is checked together, and one answer covers them all:

- Moves under 2 mm are ignored.
- Moves up to 5 cm are applied once the pen is lifted.
- Bigger moves show a banner with the old drawing faint behind the new one. It says how far
  stations moved and what each loop closed by (worst two), in the survey's unit, and asks:
  **Reshape** (the drawing follows the stations) or **Keep as drawn** (the banner closes and
  the drawing stays put, through later Survex runs too). While kept, a small **Reshape…**
  button at the top brings the banner back. The zoom buttons hide while the banner shows.
- Applying is one change in each scrap's log, so Undo brings the old shape back, one scrap at
  a time (Undo works on the scrap on the screen).
- An item whose leg was deleted is tied to the nearest remaining leg, kept where it is, and
  marked for a look. Nothing is deleted.

`RelayoutTest` checks a synthetic loop: no error moves nothing, strokes follow their legs,
and applying then undoing gives back the exact original.

## Export

**Export** on the shot list offers two sketch formats beside the survey data. Both draw
the plan and both profiles (whichever have something drawn) at the survey's drawing scale (20 or 40 ft to the inch, 1:200 or
1:500), with the centreline, splays and stations, on the survey's current station positions.
A small position change since the sketch was last open is applied, as the screen would; a
bigger one is exported as drawn, and the dialog says to open the sketch and choose Reshape.

- **Sketches (PDF)**, `<survey> <date> sketches.pdf`: 8.5 x 11 inch pages on graph paper
  (ten squares to the inch, bold every inch; millimetre squares for metres surveys), with a
  title strip, scale bar and, on the plan, a north arrow. Print at actual size.
  A drawing bigger than one page is cut into sheets along bold grid lines, so sheets trimmed
  at their border and laid edge to edge line up square for square. Each sheet is a whole
  number of inches (or centimetres): 7 x 9 in upright, 10 x 6 in sideways (19 x 24 cm,
  25 x 17 cm). Each view takes upright or sideways pages, whichever needs fewer sheets.
  Sheets with nothing on them are left out; the rest are named like a map grid (A1, B1, A2),
  each edge says which sheet carries on there, and an index page comes first.
- **Sketches (SVG)**, `<survey> <date> plan.svg`, `profile.svg` and `projected profile.svg`
  (titled with its bearing, "Projected profile facing 045° (NE)"): the whole drawing on
  one page at the drawing scale, one unit to a millimetre of paper, for finishing a map in
  Inkscape or Illustrator. Layers: Grid, Splays, Centreline, Stations, Sketch, Title and
  scale. Inside Sketch each scrap is a layer of its own (Scrap 1, Scrap 2…), so scraps can be
  shown, hidden or moved apart. Each drawn item is its own group named after its symbol.

Both take every scrap with something in it; the PDF draws them together as one map.

`SketchExportTest` checks that every scrap is exported, a layer each in the SVG with ids that
don't repeat, and the scale (20 ft is 72 points; the SVG scale bar is its true
length in millimetres), that sheets start and end on bold grid lines and cover every station.

## Not done yet

- Cross-sections, reference images, photos and audio points.
- Moving a scrap, or joining only part of one.
- PNG and Therion export, and a PNG written on close.
- Editing presets and weights on the device (the file can be edited).
- Joining a new stroke onto the end of an existing line.
