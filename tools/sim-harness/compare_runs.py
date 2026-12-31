"""Shows whether two runs were identical and, if not, when each value and which citizen first differed.

    python compare_runs.py <run folder A> <run folder B>
"""
import sys
from itertools import zip_longest
from pathlib import Path


def lines(folder, name):
    return (Path(folder) / name).read_text(encoding="utf-8").splitlines()


def main(a, b):
    first, second = lines(a, "hashes.csv"), lines(b, "hashes.csv")
    print("ticks compared: %d and %d" % (len(first) - 1, len(second) - 1))
    same = len(first) == len(second)
    for column, name in enumerate(first[0].split(",")[1:], 1):
        tick = next((x.split(",")[0] for x, y in zip(first[1:], second[1:]) if x.split(",")[column] != y.split(",")[column]), None)
        same &= tick is None
        print("  %-12s %s" % (name, "identical" if tick is None else "first differs at tick " + tick))
    for x, y in zip_longest(lines(a, "samples.csv"), lines(b, "samples.csv")):
        if x != y:
            same = False
            print("first different sample:\n  A %s\n  B %s" % (x, y))
            break
    print("IDENTICAL" if same else "DIFFERENT")
    return 0 if same else 1


if __name__ == "__main__":
    sys.exit(main(*sys.argv[1:3]))
