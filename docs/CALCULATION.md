# Meeqat calculation parameters and sources

## Fajr (الفجر الصادق) - custom, mandatory
FAJR = local sunrise (rounded to the minute) minus the interval from `FajrSchedule` (month, period 1-10 / 11-20 / 21-end).
The table is stored once as minutes in `domain/FajrSchedule.kt`, read through one function `intervalMinutes(month, day)`.
No twilight angle, no external API, no interpolation or rounding of the 36 values. Identical interval across Egypt.

## Other times (Egyptian General Authority of Survey convention)
| Item | Rule |
|---|---|
| Sunrise / Maghrib | centre of the sun 0.833 degrees below the horizon |
| Isha | sun 17.5 degrees below the horizon |
| Dhuhr | solar noon + 1 minute (ihtiyat) |
| Asr | shadow factor 1 (default); factor 2 optional (Hanafi) |

Sources checked on 2026-12-02: salaahdaily.com/methods/egyptian (Isha 17.5, Dhuhr +1 ihtiyat), quranonlineread.com/prayer-times/methods/egyptian
(Maghrib at sunset, Isha 17.5), praytimes.org/docs/calculation (formulae). The Fajr angle (19.5) of that convention is NOT used.
Note: whether these match every printed Egyptian timetable to the minute was not independently confirmed; the app does not claim official equivalence.

## Engine
Low-precision solar position (Astronomical Almanac style), evaluated at local solar noon for the coordinates; all times rounded to the nearest minute.
Time zone `Africa/Cairo` through `java.time` (Android tzdata); no hardcoded offsets.

## Validation done
Compared with the AlAdhan API (method 5, Cairo) for 21 Dec 2026 and 15 Jun 2026: all non-Fajr times within 2 minutes (Dhuhr compared after the +1 minute precaution).

## Locations
`data/EgyptLocations.kt`: 27 governorates, 154 cities/centres with approximate city-centre coordinates compiled for this app (not survey-grade).
Villages are not invented: use the nearest city, GPS, or manual coordinates.

## Adhan audio
No audio is bundled (licensing). The user picks a local audio file; it is played by a short-lived foreground service only during the Adhan.

## Dual Fajr (added)
- "الفجر": conventional Egyptian General Authority of Survey method, sun 19.5 degrees below the horizon (same convention as Isha 17.5). Verified within 2 minutes of AlAdhan (method 5) on sample dates.
- "الفجر الصادق": unchanged. Rounded local sunrise minus the 36-value table. No angle.
- Both rows are always shown. The "أذان الفجر" setting (Fajr only / both / Sadiq only) only chooses which of them raises an alert/adhan. It never changes times or hides rows. Default: both, since vc18 (the defaults_v18 migration moves a stored setting to «both» once); the earlier note here said Sadiq only, which is out of date.
- Alert delivery recomputes the plan at fire time, delivers all due events (including two at the same instant), and remembers delivered keys so nothing repeats. If two adhans are due together, only the later one plays audio; the other becomes a normal notification.
- Android limits: exact alarms can be denied by the user or delayed by battery optimisation on some vendors; a missing/deleted audio file falls back to a normal notification. No guarantee is claimed without real-device testing.
