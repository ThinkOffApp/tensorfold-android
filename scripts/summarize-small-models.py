"""Summarize benchmark-small-models.py JSONL logs as CSV, retaining failed attempts."""
import csv
import json
import sys
from pathlib import Path

fields = ["model", "mode", "expected", "exact", "exit", "wall_seconds", "decode_tps"]
metrics = ["first_output_ms", "elapsed_ms", "peak_rss_kib", "load_ms", "prefill_tokens", "prefill_ms", "prefill_tps", "generated",
           "decode_ms", "ctx", "weights", "kv", "available", "total_io_ms", "total_gpu_ms",
           "hits", "misses"]
sensors = ["available_kib", "battery_deciC", "thermal"]
writer = csv.writer(sys.stdout)
writer.writerow(["device", *fields, *metrics,
                 *(stage + "_" + key for stage in ("before", "after") for key in sensors),
                 "revision", "answer"])
for source in sys.argv[1:]:
    path = Path(source)
    with path.open() as data:
        for line in data:
            row = json.loads(line)
            writer.writerow([path.stem, *(row[key] for key in fields),
                             *(row["metrics"].get(key) for key in metrics),
                             *(row[stage][key] for stage in ("before", "after") for key in sensors),
                             row["revision"], json.dumps(row["output"], ensure_ascii=False)])
