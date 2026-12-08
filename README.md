# Intake Manager

A personal Android app to log food, drinks and medicine in one timeline, turn it into
calories and nutrients, and compare the day against targets. Built for a Galaxy Z Fold7
and Galaxy Watch7. See the product spec for the full plan.

## Milestone 1 (this version)

- Kotlin + Jetpack Compose (Material 3), Room database, no server.
- **Indian food catalogue:** 1,014 cooked dishes from the Indian Nutrient Databank
  (INDB), bundled in `app/src/main/assets/seed/foods.json` and loaded on first launch.
  Search matches English and Hindi names ("machli", "dhuli moong").
- **Manual logging:** search or recents, quantity in katori / roti / glass / serving /
  grams, meal slot, time (back-dating allowed), delete with undo.
- **Quick add:** water (250 ml glass), chai, coffee.
- **Today dashboard:** calories front and centre, protein, fibre, sodium (2,000 mg cap,
  1,500 mg aim), water. Unknown nutrient values are shown as unknown (≈), never zero.
- **Medicines:** Thyronorm 8 AM (empty stomach), Telma 40 and multivitamin 10 AM (after
  food), with Taken / Skip / Undo and optional pill counts.
- **Spacing rule:** logging food or tea within 30 minutes after Thyronorm shows a warning.
  Water is fine.
- **Potassium guard:** because Telma 40 (telmisartan) can raise potassium, `PotassiumGuard`
  blocks potassium supplements and low-sodium salt substitutes from any future suggestion.
- **Fold7 layout:** two panes (timeline beside dashboard) at 600 dp and wider; single
  column on the cover screen.

Targets are provisional (1,980 kcal, 133 g protein, the spec's middle case) until the
targets engine reads body fat from the watch.

## Milestone 1.1

- **Edit entries:** tap any entry on Today to change its quantity, portion, time or meal.
- **Describe anything:** type a meal in the search box ("2 roti and 1 katori chicken curry",
  "1 plate restaurant biryani") and tap *Estimate with Claude*. Claude (`claude-opus-5-5`,
  structured output) splits it into items with calories and 12 nutrients; you check them and
  log. Each item is saved as your own food (marked "Claude estimate"), so it can be logged
  again from search without another call. Only the typed text is sent.
- **Settings:** paste a Claude API key (create one in the Claude Console, platform.claude.com).
  It is encrypted with an Android Keystore key and never leaves the phone. An optional proxy
  URL is supported for later.

## Milestone 1.2

- **Medicine reminders:** notifications at each scheduled time (Thyronorm 8 AM, Telma 40 and
  multivitamin 10 AM) with Taken, Snooze 10 min and Skip buttons. Exact alarms, restored after
  a reboot. A dose already marked in the app doesn't notify.
- **Breakfast nudge:** 30 minutes after Thyronorm is marked taken, "You can have breakfast
  now", unless breakfast is already logged.
- **Refill alert:** when a counted medicine is down to about 7 days (set pill counts on the
  Medicines tab).
- **Repeat meals:** on Today, "Same as yesterday" chips log yesterday's breakfast, lunch,
  snacks or dinner again in one tap. Looking at a past day, each meal has "Log this again today".

## Milestone 2: body data and real targets

- **Health Connect sync** (on app open, read only): weight, body fat, BMR, height, blood
  pressure, steps and exercise calories that Samsung Health shares from the Galaxy Watch7.
- **Manual readings** for cuff blood pressure, pulse, weight, body fat and skeletal muscle
  mass. Samsung Health doesn't share skeletal muscle with Health Connect.
- **Body tab:** 7-day averages, 4-week change, a 60-day weight trend, blood pressure beside
  today's sodium and potassium, and recent readings.
- **Targets from body data:** Katch-McArdle on lean mass from the 7-day average weight and
  body fat, light activity (×1.375), 500 kcal deficit, never below BMR or 1,500 kcal; protein
  2 g per kg lean mass; fibre 30 g per 2,000 kcal; water 35 ml/kg; sodium 2,000 mg cap,
  1,500 mg aim. Provisional numbers are used until body fat arrives.
- **Muscle-loss warning** when skeletal muscle falls more than 0.5 kg in 4 weeks while weight falls.

The Samsung Health Data SDK (for skeletal muscle straight from the watch) needs its AAR,
downloaded from developer.samsung.com, in `app/libs/`, and developer mode in Samsung Health.

## Milestone 3: ratings and suggestions

- **Ratings:** tap an entry to rate it (Loved, Liked, Okay, Meh, Disliked) and add tags such as
  "too salty" or "heavy". The timeline shows the rating. Each food gets a preference score,
  a recency-weighted average (a rating from 30 days ago counts half).
- **What should I eat?** on Today: finds the 2 to 3 biggest gaps among protein (weighted
  most), fibre, calcium and potassium, scores foods by how much of the gap one realistic
  portion closes, penalises sodium (also within the cap), calories, sugar and saturated fat
  going over, boosts liked and recently eaten foods, and leaves out dislikes, condiments and
  anything the potassium guard blocks. Each suggestion has a one-line reason and a Log button.

## Milestone 4: plate photos and the nutrient grid

- **Photo of plate** or **From gallery** on the log screen, with an optional note. The photo is
  shrunk to 1568 px, sent to Claude with the note only, and deleted from the app's cache.
- Claude lists each item with a portion; untick anything wrong and fix amounts with − and +.
  Entries are logged with the PHOTO input method and saved as your own foods.
- **All nutrients** on Today: every tracked nutrient as a % of its daily target, coloured
  under, on track, near limit or over. Micronutrients use ICMR-NIN 2020 RDAs for men; fat,
  saturated fat and sugar limits are shares of the energy target. Potassium is information
  only and never flagged low, because of telmisartan.

## Milestone 4.1: past days

- Tap the date on Today to jump to any past day. On a past day the log button reads
  "Log for Yesterday" (or the date), and new entries, quick adds and suggestions go on that day.
- Every entry's "When" row has **Date** and **Time**, so an entry can be moved to another day.

## Project layout

| Module | What it holds |
|---|---|
| `core` | Pure Kotlin, no Android: nutrients, portions, totals, meal slots, spacing rules, potassium guard, seed parser, food search. Unit tested. |
| `app` | Android app: Room entities and DAOs, seed loader, repository, Compose screens. |
| `tools/build_indb_seed.py` | Regenerates the food catalogue from INDB's `INDB.xlsx`. |

## Build and run

1. Open the folder in Android Studio (latest stable), let Gradle sync.
2. Enable developer options and USB or wireless debugging on the Fold7, then Run.

Command line: `./gradlew :core:test :app:assembleDebug`.
Core tests only: `./gradlew -PcoreOnly :core:test`.

Every push to `main` builds a debug APK in GitHub Actions (Actions tab, artifact "intake-0.4.N", where N is the build number shown in Settings).

## Data and attribution

Food data: Indian Nutrient Databank (INDB), Vignesh et al., *Current Developments in
Nutrition* (2024), built on ICMR-NIN IFCT 2017, from
https://github.com/lindsayjaacks/Indian-Nutrient-Databank-INDB-. INDB has no vitamin B12
or water values, so those show as unknown for dishes.

## Not medical advice

Targets are estimates. Medicine reminders record what is taken; they never replace a
doctor's instructions, and the app never suggests starting, stopping or changing a dose.
