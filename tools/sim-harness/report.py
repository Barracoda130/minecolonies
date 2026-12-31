"""Compares two versions over several seeds.

    python report.py <folder with runs named <version>-<seed>> <version A> <version B>

p is the share of all ways to relabel the runs that give a difference at least this large. With five runs
each the smallest possible value is 0.008, and with this many rows a few low values are expected by chance.
"""
import csv
import itertools
import json
import sys
from pathlib import Path

GUARDS = {"knight", "ranger", "druid"}


def table(path):
    with open(path, encoding="utf-8") as file:
        return list(csv.DictReader(file))


def measure(run):
    info = json.loads((run / "run.json").read_text())
    if info["result"] != "completed":
        sys.exit("%s did not complete: %s" % (run, info["result"]))
    result = json.loads((run / "result.json").read_text(encoding="utf-8"))
    events, legs, movement, samples = (table(run / (n + ".csv")) for n in ("events", "legs", "movement", "samples"))
    values = {}

    def total(rows, key):
        return sum(float(r[key]) for r in rows)

    for group, rows in (("workers", [m for m in movement if m["job"] not in GUARDS]), ("guards", [m for m in movement if m["job"] in GUARDS])):
        walked, road = total(rows, "walked"), total(rows, "road")
        ticks, road_ticks = total(rows, "walkTicks"), total(rows, "roadTicks")
        values[group + ": blocks walked"] = walked
        values[group + ": % on road blocks"] = 100 * road / walked
        values[group + ": speed on road (blocks/s)"] = 20 * road / road_ticks
        values[group + ": speed off road (blocks/s)"] = 20 * (walked - road) / (ticks - road_ticks)
        values[group + ": % of path time standing still"] = 100 * total(rows, "stillTicks") / total(rows, "pathTicks")
        values[group + ": blocks on farmland"] = total(rows, "farmland")
        values[group + ": blocks on leaves"] = total(rows, "leaves")
    long_legs = [g for g in legs if float(g["straight"]) >= 16]
    values["trips of 16+ blocks"] = len(long_legs)
    values["  detour (walked / straight)"] = total(long_legs, "walked") / total(long_legs, "straight")
    values["  progress (straight blocks/s)"] = 20 * total(long_legs, "straight") / total(long_legs, "ticks")
    values["stalls of 5+ s on a path"] = sum(int(g["longestStill"]) >= 100 for g in legs)

    # Levels below 1 are the normal idle state of the handler. A citizen can resume at a higher level than 1,
    # so this counts each time a level is crossed on the way up, not each time it is reached exactly.
    for limit in (1, 3):
        crossed, previous = 0, {}
        for e in (e for e in events if e["type"] == "stuck"):
            level, before = float(e["value"]), previous.get(e["citizen"], -99)
            crossed += level >= limit and (before < limit or before >= level)
            previous[e["citizen"]] = level
        values["stuck: reached level %d+" % limit] = crossed
    values["stuck: given up completely"] = (run / "console.log").read_bytes().count(b"Entity complete stuck action")
    values["teleports of 5+ blocks"] = sum(e["type"] == "teleport" and float(e["value"]) >= 5 for e in events)
    values["drops of 4+ blocks"] = sum(e["type"] == "drop" for e in events)
    values["fall damage"] = sum(float(e["value"]) for e in events if e["type"] == "damage" and e["detail"] == "fall")
    values["other damage"] = sum(float(e["value"]) for e in events if e["type"] == "damage" and e["detail"] != "fall")
    values["deaths"] = sum(e["type"] == "death" for e in events)
    values["farmland trampled"] = sum(e["type"] == "trample" and e["detail"] != "cancelled" for e in events)
    last = max(int(s["tick"]) for s in samples)
    food = [float(s["saturation"]) for s in samples if int(s["tick"]) == last and s["saturation"]]
    values["mean saturation at the end"] = sum(food) / len(food)
    for stat in ("items_delivered", "blocks_placed", "trees_cut", "land_tilled", "crops_harvested"):
        values["stat: " + stat] = result["statistics"].get(stat, 0)
    values["path searches"] = result["pathSearches"]
    values["ms per path search"] = 1000 * result["pathSeconds"] / result["pathSearches"]
    return values


def p_value(a, b):
    pool, size = a + b, len(a)
    observed = abs(sum(a) / len(a) - sum(b) / len(b))
    hits = count = 0
    for chosen in itertools.combinations(range(len(pool)), size):
        first = [pool[i] for i in chosen]
        second = [pool[i] for i in range(len(pool)) if i not in chosen]
        count += 1
        hits += abs(sum(first) / len(first) - sum(second) / len(second)) >= observed - 1e-9
    return hits / count


def main(folder, name_a, name_b):
    runs = {n: [measure(p) for p in sorted(Path(folder).glob(n + "-*"))] for n in (name_a, name_b)}
    print("%d runs of %s, %d runs of %s" % (len(runs[name_a]), name_a, len(runs[name_b]), name_b))
    print("%-42s %22s %22s %8s %6s" % ("", name_a + " (min-max)", name_b + " (min-max)", "change", "p"))
    for key in runs[name_a][0]:
        a, b = [r[key] for r in runs[name_a]], [r[key] for r in runs[name_b]]
        mean_a, mean_b = sum(a) / len(a), sum(b) / len(b)
        change = "%+.0f%%" % (100 * (mean_b / mean_a - 1)) if mean_a else "-"
        cells = ["%.4g (%.4g-%.4g)" % (m, min(v), max(v)) for m, v in ((mean_a, a), (mean_b, b))]
        print("%-42s %22s %22s %8s %6.3f" % (key, *cells, change, p_value(a, b)))


if __name__ == "__main__":
    main(*sys.argv[1:4])
