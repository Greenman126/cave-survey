# Survex's cavern, for Cave Survey

This folder holds the parts of [Survex](https://survex.com) that make up `cavern`, the
program that processes survey data and closes loops, so the app can run it on the phone.

- **Version:** Survex 1.4.24 plus later fixes, commit `d785a293` (19 December 2026) from
  https://github.com/ojwb/survex. Licence GPL-2.0-or-later; see the headers in `src/`.
- **`src/`** cavern's C sources and headers, unchanged, plus three files Survex's build
  makes: `z_getopt.c` (from `getopt.c` by `gettexttomsg.pl`), `thgeomagdata.h` (from
  `igrf14coeffs.txt` by `igrf2c.py`).
- **`assets/survex/en.msg`** Survex's English messages, made from `lib/survex.pot` by
  `lib/po-to-msg.pl`. The app copies it out at first use and points cavern at it with
  `SURVEXLIB`.
- **`config.h`** written by hand in place of the one Survex's `configure` makes.
- **`stub/`** a stand-in for the PROJ library. Every PROJ call fails cleanly, so a `*cs`
  command gives a normal Survex error ("coordinate systems are not supported in Cave
  Survey's cavern yet") and nothing else changes. Swap in real PROJ when surveys need
  real-world coordinates.
- **`build.sh`** builds cavern: `host` for this computer (used by the tests), or Android
  ABIs with the NDK. The app's Gradle build runs it for `armeabi-v7a`, `arm64-v8a` and
  `x86_64` before every build.

## Why a separate program

Cavern stops the whole process with `exit()` on a fatal error and was written to run once
per survey. Run inside the app, one bad survey line or a bug could close the app. Run as its
own program, the worst it can do is fail; the app reads its exit code and output and carries
on. Android only lets an app run programs installed with it in its library folder, so the
build names the program `libcavern.so` and the app is packaged with `useLegacyPackaging`, which
puts it there as a real file.

## Updating Survex

1. Check out the new Survex version next to this repository.
2. Copy over the files in `src/` from Survex's `src/`, keeping the list in `build.sh`.
3. Remake the generated files, from Survex's `src/` and `lib/` folders:

       cd survex-checkout/src
       perl gettexttomsg.pl getopt.c > .../survex/src/z_getopt.c
       python3 igrf2c.py igrf14coeffs.txt && mv ../thgeomagdata.h .../survex/src/
       cd ../lib && perl ./po-to-msg.pl && cp en.msg .../survex/assets/survex/   # needs Locale::PO

4. Update `VERSION` in `config.h`, the commit above, and run `./gradlew libraryTests`.
