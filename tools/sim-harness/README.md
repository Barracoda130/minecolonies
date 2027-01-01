# Colony simulation harness

Test only. Runs a saved colony on a development build as fast as possible, with every source of
randomness seeded, and writes logs to analyse afterwards. Nothing here ends up in the mod jar.

1. In the checkout to test, write its launch command (repeat after every code change, since this also compiles it):
   `gradlew --no-daemon -I <this folder>/dump-run.init.gradle dumpServerRun`
2. Run it. The save folder holds `region/`, `minecolonies/colonies.dat` and
   `minecolonies/minecraft/overworld/colony1.dat`, taken from a `/mc colony export`:
   `python run_sim.py --checkout <checkout> --save <save> --eula <accepted eula.txt> --out <new folder> --seed 1 --ticks 24000`
3. Check two runs against each other: `python compare_runs.py <folder> <folder>`

Each run folder has `run.json`, `result.json` (statistics gained during the run), `samples.csv` (each citizen once per
second), `hashes.csv` (state fingerprint per tick), `status.txt` (progress) and `console.log`.

How it is made repeatable:
- A Java agent redirects unseeded randoms, the clock and background blueprint loading to `SimHooks`.
- Path searches run immediately on the server thread. `--threaded-paths` turns this off, and with it the repeatability.
- Chunks are loaded first and put in a fixed order. Mob spawning, weather, traders and patrols are off.
- MineColonies' slowdown of the citizen AI on slow ticks is switched off.

## Comparing two versions

Run each version with several seeds into one folder, named `<version>-<seed>`, then:

    python report.py <folder> <version A> <version B>

Changed behaviour sends a run down another path, so one seed says little: compare the spread over seeds.
`movement.csv`, `legs.csv` and `events.csv` in each run hold the details. `carry` events list what couriers pick up (+) and hand over (-).

- Creating a file named `PAUSE` in that folder stops further runs from starting.
- Do not rebuild a checkout while it is being tested. The game loads classes as it goes, so the run would crash or mix versions.
- `items_delivered` counts items, not trips, and depends on how much buildings happen to order at once.

### Looking closer at roads

- `speed.csv` shows the walking speed by time since stepping on or off a road.
- `--jvm=-Dsim.routes=true` searches every trip of 16+ blocks again with other settings and writes `routes.csv`. It does not change the run. Needs a version with the `searchHarderForRoads` option.
- `--jvm=-Dsim.exactRoadSpeed=true` updates the road speed of citizens every tick. This does change the run.
