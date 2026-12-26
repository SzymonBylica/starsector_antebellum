# Starsector: Antebellum

Prequel for Starsector - new start date and new alternate history possibilities!

A new game starts in **February, cycle 188** (2.188). The Second AI War starts at the beginning of March, cycle 189. This is a proof of concept:

- **The Antebellum map.** In Yma, Hanan Pacha is a living garden world and Killa a domed mining city (both independent), and Qaras is a Hegemony world with a patrol HQ. Epiphany has an independent civilian government, and Kanni is an independent corporate concession guarded by underpaid mercenaries. In Corvus, **Garnir** is independent (family miners, not a pirate free port); in Hybrasil, **Donn** is an independent mercenary recruiting ground. These worlds get new descriptions where noted, and the objectives in Yma, Al Gebbar and Kumari Kandam change owner to match. Askonia is a placeholder: the **Chartery of Opis** owns its markets instead of the Sindrian Diktat.
- **Second AI War event templates.** Two event intels modeled on vanilla's civil war: a **balance** meter (Hegemony vs Tri-Tachyon, with close-to-victory and victory stages) and a **devastation** meter (0 to 600). The devastation bar has interest points at 50, 100, 150, 200, 250, 300, 350, 400, 500, 550, and 600. Each of those stages posts a generic update and a temporary debug line. About 370 is noted as roughly where vanilla is supposed to end with a white peace; that note is not a separate event. Garnir still flips to pirates at 100. Donn flips to pirates at 150. At 200 a battle is sent to Hanan Pacha even if one is already there. The destruction sequence starts when both battle fleets are at Hanan Pacha and engage, or after a 25-day failsafe if that fight never forms. 18 days after the sequence starts the destruction bombardment runs for 10 days, and Hanan Pacha switches to the ruined state after 6 days of that animation, and Killa's bombardment and ruined state happen four days earlier. At 250, Qaras gets the recent-unrest icon and a -4 stability penalty, and stays under its current owner. Kanni flips to pirates at 350. The other interest points are presentation only. After the Hanan Pacha destruction window is closed, a temporary ceasefire starts: Hegemony and Tri-Tachyon become inhospitable rather than hostile, new combat missions pause, and supply fleets continue. After 7 days the ceasefire ends, hostilities resume, and an important intel notice is posted. The crisis itself stays active. While the war runs, vanilla random hostility starts and ends are suppressed. The war starts on its own at the beginning of March, cycle 189. Debug can still start it earlier.
- **Debug tools** to start and end the war event and to push either meter, from a market dialog or from the console.

## Install

1. Starsector **0.98.5a-RC10**. Put this folder in `Starsector/mods/` (cloning the repository there works) and enable *Starsector: Antebellum* in the launcher.
2. **Start a new game.** The map changes are made when a game is created, so existing saves are not converted. The Galatia tutorial start is hidden while Antebellum is enabled; other occupation starts remain.
3. Optional, for the console commands: [LazyLib](https://fractalsoftworks.com/forum/index.php?topic=5444.0) **3.0** and [Console Commands](https://fractalsoftworks.com/forum/index.php?topic=4106.0) **4.0.9** (Console Commands needs LazyLib). Both are built for 0.98a-RC5 and are the newest releases; the launcher may flag the version difference, but they work on 0.98.5a. Antebellum does not require them.

## Debug tools

**Market menu:** every market dialog shows *[Debug] Antebellum Second AI War tools* while `"antebellum_debugMenu": true` is set in `data/config/settings.json` (or when the game runs in dev mode). Set it to `false` to hide the option. The option label cannot contain a colon.

**Console** (campaign only):

| Command | Effect |
|---|---|
| `AnteWarStart` | Starts the event (both intels appear under the Story tab) |
| `AnteWarEnd` | Ends the event without a winner |
| `AnteWarStatus` | Prints both meters, their monthly change, and whether the ceasefire flag is set |
| `AnteWarCeasefire [start\|status]` | Prints the ceasefire flag, or `start` signs the temporary ceasefire. Empty or `status` shows whether the flag is set and how long remains. The war must be running to start it. |
| `AnteWarBalance <n>` | Moves the balance: positive toward a Hegemony victory, negative toward Tri-Tachyon |
| `AnteWarDevastation <n>` | Adds devastation (a negative value removes it) |
| `AnteCredits [amount]` | Adds credits (default 1,000,000) |
| `AnteDiplo friendly\|hostile\|normal` | Sets standing with every faction, or restores the snapshot taken before the first debug change |
| `AnteWarDisrupt [pair]` | Spawns a disrupt-planet raid. Pair: `1` Culann→Nachiketa, `2` Eochu Bres→Qaras, `3` Jangala→Tibicena, `4` Culann→Raesvelg, `5` Eochu Bres→Yama, `6` Chicomoztoc→Eochu Bres, `7` Ragnar Complex→Skathi, `8` Citadel Arcadia→Port Tse, a source name/id, or `random`. Empty lists the pairs. Requires the war to be running. |
| `AnteWarTactical [target]` | Spawns a tactical attack. Empty lists the targets. Requires the war to be running. |
| `AnteWarInvade [tibicena\|ragnar\|eochu\|chicomoztoc\|culann]` | Spawns a debug invasion. Empty or `tibicena`: three pirate fleets from Kanta's Den to Tibicena, 200 + 150 + 100 combat fleet points. `ragnar`: a Tri-Tachyon invasion from Culann to Ragnar Complex, two large fleets of 200, two medium fleets of 150, and two pickets of 100. Hegemony defenders muster at Ragnar Complex, Jangala, Raesvelg, and Chicomoztoc and move to Ragnar Complex. The force fights the station if one is present, bombards, then invades for 7 days. A destroyed station does not finish repairs while the invasion holds the planet. An uninterrupted invasion takes the planet, and the fleets stay there for 2 days before despawning. `eochu`: a Hegemony pacification from Chicomoztoc to Eochu Bres, same force sizes. Tri-Tachyon defenders muster at Eochu Bres and Culann and move to Eochu Bres. The force fights the station if one is present, bombards, then pacifies for 7 days. Success leaves Eochu Bres with Tri-Tachyon and sends the attackers home. `chicomoztoc`: a Tri-Tachyon strike from Culann to Chicomoztoc, five large fleets of 220, three medium fleets of 160, and two pickets of 110 (1800 combat fleet points, plus 12 Valkyries). Hegemony defenders muster at Chicomoztoc, Coatl, Jangala, and Eventide and move to Chicomoztoc. The force fights the station if one is present, bombards, then destroys Chicomoztoc with the vanilla Sindria explosion instead of invading. `culann`: a Hegemony strike from Chicomoztoc to Culann, the same force sizes as the Chicomoztoc strike. Tri-Tachyon defenders muster at Culann, Eochu Bres, Tibicena, and Skathi and move to Culann. The force fights the station if one is present, bombards, then destroys Culann with the vanilla Sindria explosion instead of invading. Every invasion gathers in hyperspace near the target for up to 8 days, then regroups at one jump point inside the system before traveling to the planet. A battle force of several fleets uses the same hyperspace gather and in-system regroup. There is no spawn cooldown. Requires the war to be running. |
| `AnteWarBattle [place] [sources]` | Spawns a battle at Glasnir, Ratatosk, Druj, Ogre, Killa, Hanan Pacha, Salamanca, Nidhogg, or Maxios. Hegemony sources are Jangala, Chicomoztoc, and Eventide. Empty lists the places and sources. `random` picks a free destination and both sources. Each destination can have one battle at a time. Glasir does not match and is not replaced. Maxios is the Magec planet, not Nova Maxios. Requires the war to be running. |
| `AnteWarCommerce [target] [source]` | Spawns a Tri-Tachyon commerce raid. A system target waits in hyperspace around Corvus, Aztlan, Valhalla, Yma, Naraka, or Arcadia. A system target patrols the hyperspace jump point. A jump-point target waits at Jangala Jump-point, Aztlan Inner or Outer Jump-point, Valkyrie Jump-point, Ragnar Jump-point, Viscacha Jump-point, Yma B Jump-point, Naraka Jump-point, or Syrinx Passage. The hunt lasts 2 months. Empty lists the choices. `random` picks a weighted target and a source. The command can be run again, including to the same target. Up to 10 raids can run at a time. Yma is the system, not Yama. Requires the war to be running. |
| `AnteWarMercenary [source] [faction] [system]` | Spawns a mercenary raider. The fleet is created with local hulls from a League or Church world, then set to the Hegemony or Tri-Tachyon. Empty lists the choices. `random` picks a source, a warring faction, and a system. The fleet fights whoever it wants for 60 days, then returns home. Requires the war to be running. |

The balance runs from 0 (Tri-Tachyon wins) to 500 (Hegemony wins) and starts at 250; at 80 the Hegemony is desperate and at 320 Tri-Tachyon is. Markers also sit at 100 (Tri-Tachyon is close to victory), 200 (Tri-Tachyon gains an advantage), 300 (Hegemony gains an advantage), and 400 (Hegemony is close to victory). A win ends both intels. Devastation runs from 0 to 600. Interest points sit at 50, 100, 150, 200, 250, 300, 350, 400, 500, 550, and 600. About 370 is noted as roughly the vanilla white-peace end, without a separate event. Raise the score with `AnteWarDevastation` or the market debug menu. Both meters drift each month by placeholder amounts.

## Building

```powershell
.\build.ps1                 # compile jars/antebellum.jar, then validate
.\build.ps1 -SkipValidate
```

The script uses the JDK bundled with Starsector and assumes the mod sits in `<game>/mods/`; otherwise pass `-GameDir` (or set `STARSECTOR_DIR`). Java sources are in `src/`. The validator (`tools/Validate.java`) checks the data files against the game's own data (ids, sprites, rule commands, options, econ files) and scans the jar for APIs the game's script sandbox forbids. The built jar is committed so the mod runs straight from a clone; rebuild and commit it with any change to `src/`.

## Known issues

- Story content still assumes the vanilla c206 setting. The Diktat questline and Andrada's people still exist, now on Chartery of Opis worlds; K-O Jove still appears on Qaras; Luddic pilgrims call Killa a ruin; and inside the Killa ossuary the vanilla Pilgrim's Path text still plays.
- The Chartery of Opis is a placeholder faction that borrows Tri-Tachyon's logo and crest.
