# Smoot

A unit converter for Android that works like [GNU units](https://www.gnu.org/software/units/):
the same unit database, expression syntax and results, behind a Material 3 "You have / You want"
screen. Named for the smoot (5 ft 7 in), the unit of length created in a 1958 MIT fraternity
prank, which GNU units includes too.

App ID: `us.stiffler.smoot`.

<p>
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1_conversion.png" width="24%" alt="Main screen: 1500 W * 3 hours is 4.5 kWh">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2_finding_units.png" width="24%" alt="List of the units that fit 2 cup, everyday ones first">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3_unit_details.png" width="24%" alt="Units screen: the definition of the smoot, and a note on its origin">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4_history.png" width="24%" alt="History of past conversions with their results">
</p>

## The app

`app/` is Jetpack Compose with Material 3 components (dynamic color on Android 12+):

- "You have" and "You want" fields. Tapping one opens it as a full page, so the list of units has all
  the space above the keyboard. Errors show under the field as you type; the main screen
  shows the result, or the error in its place.
- Blank "You want" shows the definition. Function names (`tempC`) and unit lists (`ft;in`) work
  too.
- **History** records the query when you return to the main screen from a field's page, with Enter
  or Back. With "You want" empty that is a definition; filling in "You want" next replaces it with
  the conversion. Changing the query on the main screen records it too: Swap, clearing "You want",
  or tapping an example in the help.
  Nothing is recorded while you type, nor a query with an error. The newest
  recorded query's result is `_`. The History button (between the fields)
  opens the full list: tap a query to use it again, swipe to delete (with Undo), Clear all. Deleting the
  newest query takes `_` back to the one before. Kept across
  restarts (up to 1000 queries per unit system).
- **Variables** (bookmark button between the fields) have a panel of their own, apart from queries and
  results. Add a run-time variable (`_name`) with a name and a value, tap one to edit its value, swipe
  to delete (with Undo), Clear all. The value is kept as text and evaluated again on each use, so variables that
  refer to others follow them, and one that uses `_` follows the latest result, unless "Keep the current
  value" is on when saving. A value that leads back to the variable itself is refused.
  Kept across restarts.
- **Each unit system** has its own history, `_` and variables, since the same expression can mean
  something else in another system. Changing the system switches to that system's; none are lost.
- **Inserting variables**: while typing, variables whose name starts with the word at the cursor, with or
  without the underscore, are listed above the units. Between words, one scrolling line of chips has
  `_` (with the value it holds: the previous *result*, e.g. `0.9144 m` after `3 ft` → `cm` or
  `23.888889` after `tempF(75)` → `tempC`) and then the variables, most recently used first. Tap a chip
  to insert its name at the cursor; hold it to see its value.
- **Swap** is the large button between the fields. **Clear both fields**, at the end of the same
  row, appears when both have text.
- **Finding units** while typing: the list holds the names starting with the word at the cursor,
  commoner units first, then those containing it, then prefixed units (`kilosec` → `kilosecond`). Picking one replaces only that word and
  clears the list. No space is added until another name follows: after picking `foot`, typing `^2` gives
  `foot^2` and typing `p` gives `foot p`. The page stays open until Enter or Back.
  Every field for an expression or a unit, also in the forms for variables and your own units, opens this
  same page.
- **Units** (book icon): the whole database, to search by name or by what its notes say, and to filter by
  kind (units, prefixes, unit lists, functions, tables). An entry shows its definition, whose names are links
  to their own entries, its value in base units, and the comments about it in the data files: its own
  ("Note") and those about the units around it ("About this group"). "Use in You have" and "Use in You want"
  put it in a field. Holding a suggestion while typing opens the same page.
- **Your own units** ("+" on the Units screen): units, prefixes, unit lists, functions and tables, each with
  its own form that checks what is typed and previews what it does. A name that is already built in
  brings a warning, and the new definition replaces the built-in one, also where other units use it, until
  it is deleted. Deleting or renaming one that others of your own use brings a warning. They are marked "custom" wherever units are listed, and all unit systems share them,
  so they can't refer to variables. A formula's `domain=` and `range=` have no fields of their own.
- **Compatible units**: an empty "You want" lists every unit conformable with "You
  have", your own and everyday ones first, and while typing those come before the others (except inside an
  expression such as `m/s`, whose parts need not fit).
- **Settings** (gear icon), all saved:
  - **Unit system**: SI, Gaussian, ESU, EMU, Heaviside-Lorentz, natural, Planck or Hartree. A banner above
    the fields names a non-SI system.
  - **US or British units**: by default as in the phone's region. History and variables are shared.
  - **Result style**: Full, optionally without the inverse, or Number only, where copy gives just the number.
  - **Reciprocal conversions**: whether to convert between units that are each other's inverse, such as
    `20 mph` → `sec/mile`.
  - **Numbers**: float, fixed decimals, scientific or engineering (exponents in steps of three), with a
    precision of 1 to 15 significant digits, or 0 to 15 decimal places for fixed.
  - **Unit lists and fractions**: rounding the last unit of a list, and writing several of a fraction as
    `3 * 1|2 cup` instead of `3|2 cup`.
  - **Online data**: see below.
- **About**, opened by tapping the app's name on the main screen: the version, copyright, license and source code.
  A build that isn't a release shows its commit instead of a version; tap it to see the commit on GitHub.
- **Online data**: four items, updated together by "Update all" in Settings. Each shows the date of its
  data and the result of the last update, and fails on its own. The bundled files stay as the fallback.
  - **Currency exchange rates** from exchangerate-api.com's open endpoint (`currency.units`), fetched at
    most daily, the server's schedule.
  - **Cryptocurrency prices** from CoinGecko (`crypto.units`) and **precious metal prices** from
    Packetizer (`metal_prices.units`). A price that can't be fetched keeps its previous value.
  - **Inflation**, the US consumer price index behind `USdollars_in` and `USinflation_since`, from the
    BLS public API (`cpi.units`), fetched monthly after BLS publishes.
- **Help** (question mark icon): one page from the basic workflow through temperatures, compound units,
  unit lists, variables, your own units and history to number formats, unit systems and online data. Tap an
  example to try it.
- Errors name the field and character position. Results can be copied.

## How it is built

**units-core** is a pure Kotlin library (no Android dependency), a port of the GNU units 2.27
engine instead of an FFI/NDK wrapper around the C code:

- **The database is GNU's own.** `definitions.units`, `elements.units`, `currency.units`,
  `crypto.units`, `metal_prices.units` and `cpi.units` ship unmodified in
  `units-core/src/main/resources/us/stiffler/smoot/data/`.
- **Parser:** `Evaluator.kt` is a recursive-descent port of `parse.y` (lexer rules, precedence
  of space/`*`/`/`/`|`/`^`, `per`, unit exponents like `cm3`, `_`, built-in functions,
  functions with several arguments such as `hypot(3 m, 4 m)`).
- **Semantics:** `Quantity.kt` and `Database.kt` port `struct unittype`, lookup with plurals
  and prefixes, `reduceproduct`/`completereduce`, `unitpower`, `rootunit` and `evalfunc`
  (nonlinear units, domains and ranges, piecewise linear tables). The data structures and
  operation order match the C code, so factors round identically.
- **Output:** `Units.kt` ports `showanswer`, `showdefinition`, `showfunc`, `showunitlist`,
  conformability errors and `%.8g`, `%e` and `%f` formatting at verbosity 0 (`-c`), 1 and 2 (`-v`), plus
  `-1` (one line), `-s` (strict), `-d` (digits), `-r` (round unit lists) and `-S` (show factor).
- **Personal units:** `CustomUnits.kt` checks definitions like those in GNU units' `~/.units` while they are entered,
  and `Database.addCustom` puts them before the built-in ones, which come back when they are removed.
- **Comments:** `UnitCatalog.kt` lists everything the database defines, and `DatabaseComments.kt` matches
  the data files' comments to it by their layout. Where the layout can't tell, such as a sentence that goes on
  beside the next definition, it has lists of names, found by reading the files. Check them after updating
  the data files.
- **Data file directives:** `!locale`, `!var`/`!varnot`, `!set`, `!include`, `!utf8`,
  `!unitlist`, `!message`, `!prompt`. `UNITS_ENGLISH` picks US or British definitions
  (`GB` gives the imperial gallon).

Why not FFI? `units.c` is a CLI: global state, stdio output, `exit()` on errors and a yacc
parser. Wrapping it in JNI would mean patching it into a library anyway. A port of about 2,000
lines of Kotlin, checked against the real binary, was simpler and runs anywhere the JVM does.

## Fidelity testing

`units-core/src/test/resources/golden.txt` holds the output of the GNU units 2.27 binary for
24,298 queries:

- a hand-written corpus (`tools/corpus.txt`) at default and `-v` verbosity, covering operators,
  sums, functions, temperatures, tables, unit lists and error cases
- the same corpus again with `-d 1`, `-d 4` and `-d 15` (significant digits), `-1` (one line)
  and `-t` (terse), and with `-r` (round unit lists) except where GNU units crashes because
  everything rounds to zero
- and in scientific notation (`-e`) and with fixed decimals (`-o %.3f`), at several precisions, with and
  without `-t` and `-r`
- and with `-s` (no reciprocal conversions) and `--compact -1` (terse, but with them)
- and with `-S` (show the factor before a fraction), alone and with `-t`, `-r` and the number formats
- electromagnetic and fundamental units in each unit system (`-u gaussian`, `natural`, …)
- units that differ between the US and Britain, with `UNITS_ENGLISH=GB`
- the definition of every unit, prefix and function name in the data files

`CurrencyUpdaterTest` and `CpiUpdaterTest` check that the generated `currency.units`,
`crypto.units`, `metal_prices.units` and `cpi.units` are byte-identical to what `units_cur` writes
for the same server replies (exchange rates, CoinGecko's cryptocurrency prices, Packetizer's metal
prices and BLS's consumer price index).

`GoldenTest` requires this port to print identical text for every case, and it currently does.
To regenerate the data after changing the corpus or data files:

```bash
python3 tools/make_golden.py /path/to/gnu/units units-core/src/main/resources/us/stiffler/smoot/data units-core/src/test/resources/golden.txt
```

## App tests and screenshots

`app/src/test` drives the real screen under Robolectric and saves screenshots with Roborazzi
(`app/screenshots/`).

The screenshots at the top of this page are taken by `StoreScreenshotsTest`. After changing how the app
looks, retake them with:

```bash
./gradlew :app:testDebugUnitTest --tests '*StoreScreenshotsTest' -PstoreScreenshots
```

They are in `fastlane/metadata/android/en-US/images/phoneScreenshots/`, where F-Droid looks for them, and
have the size and format that Google Play asks for (1080 x 1920, 24-bit PNG).

## Building

```bash
./gradlew :units-core:test                 # engine + golden tests
./gradlew :app:assembleDebug               # APK in app/build/outputs/apk/debug/
./gradlew :app:testDebugUnitTest           # UI test + screenshots
./gradlew -PcoreOnly :units-core:test      # engine only; no Android SDK needed
```

The app needs the Android SDK (platform 36). Set `sdk.dir` in `local.properties` or `ANDROID_HOME`.

To release a version, raise `versionCode` and `versionName` in `app/build.gradle.kts`, then tag that commit with
the version name, such as `v1.0.0`. The build looks for that tag in git, so it needs no flag: About shows the
version for a build of the tagged commit, and the commit's short hash for any other build.

## License

GNU units and its data files are GPL-3.0-or-later, and this app bundles those files and ports
the code, so the whole project is GPL-3.0-or-later (see `LICENSE`).
