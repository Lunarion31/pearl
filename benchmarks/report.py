"""Summarize client renderFrame return intervals, excluding 20 s of warmup."""
import csv
import math
import sys
from pathlib import Path

def percentile(samples, p):
    return samples[math.ceil(p * len(samples)) - 1]

def summarize(path):
    with path.open() as stream:
        frames = list(csv.DictReader(stream))
    if not frames or int(frames[-1]["elapsed_ns"]) < 99_000_000_000:
        raise ValueError(f"{path} is incomplete")
    for phase, lo, hi in [("steady", 20, 40), ("stream", 40, 100)]:
        rows = [r for r in frames if lo*10**9 <= int(r["elapsed_ns"]) < hi*10**9]
        times = sorted(int(r["interval_ns"]) / 1e6 for r in rows)
        positions = {float(r["x"]) for r in rows}
        chunks = [int(r["chunks"]) for r in rows]
        sizes = {r["width"]+"x"+r["height"] for r in rows}
        focus = sum(r["focused"] != "true" for r in rows)
        if len(sizes) != 1 or (phase == "stream" and not {103.5-32*i for i in range(1,31)} <= positions):
            raise ValueError(f"{path}: window size or route changed")
        yield [path.stem, phase, sizes.pop(), len(rows), round(1000*len(rows)/sum(times),2),
               *[round(percentile(times, p),3) for p in (.5,.95,.99,1)],
               sum(t>16.667 for t in times), sum(t>50 for t in times), min(chunks),max(chunks),focus]

if __name__ == "__main__":
    writer = csv.writer(sys.stdout, lineterminator="\n")
    writer.writerow("variant,phase,pixels,frames,fps,p50_ms,p95_ms,p99_ms,max_ms,over_16_667ms,over_50ms,min_chunks,max_chunks,unfocused_frames".split(","))
    for file in sys.argv[1:]:
        writer.writerows(summarize(Path(file)))
