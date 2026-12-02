"""Exports what the bench needs from a copy of the phone's database.

Usage: python tools/export_windows.py <tremolo.db> <out dir>
Writes windows.jsonl (one recording per line), trials.json and ratings.json.
Work on a copy: opening the database folds its -wal file into it.
"""
import json
import os
import sqlite3
import sys


def main(db_path: str, out_dir: str) -> None:
    db = sqlite3.connect(db_path)
    db.row_factory = sqlite3.Row
    columns = {row[1] for row in db.execute("pragma table_info(windows)")}
    extra = [c for c in ("labelRating", "labelJerky") if c in columns]
    with open(os.path.join(out_dir, "windows.jsonl"), "w", encoding="utf-8") as out:
        query = "select windowId, trialId, kind, startMillis, rawPath, label, features" + \
            "".join(", " + c for c in extra) + " from windows order by startMillis"
        for row in db.execute(query):
            item = {
                "windowId": row["windowId"],
                "trialId": row["trialId"],
                "kind": row["kind"],
                "startMillis": row["startMillis"],
                "file": os.path.basename(row["rawPath"].replace("\\", "/")),
                "label": row["label"],
                "features": json.loads(row["features"]) if row["features"] else None,
            }
            for c in extra:
                item[c] = row[c]
            out.write(json.dumps(item) + "\n")

    trials = []
    for row in db.execute("select * from trials order by startMillis"):
        snapshot = json.loads(row["settingSnapshot"]) if row["settingSnapshot"] else {}
        trials.append({
            "id": row["id"],
            "settingId": row["settingId"],
            "startMillis": row["startMillis"],
            "endMillis": row["endedMillis"] or row["plannedEndMillis"],
            "wrist": row["wrist"],
            "label": snapshot.get("label", ""),
            "amplitudeLeft": snapshot.get("amplitudeLeft", ""),
            "amplitudeRight": snapshot.get("amplitudeRight", ""),
        })
    with open(os.path.join(out_dir, "trials.json"), "w", encoding="utf-8") as out:
        json.dump(trials, out, indent=1)

    ratings = [dict(row) for row in db.execute("select epochDay, tremor, sideEffects, mood from ratings order by epochDay")]
    with open(os.path.join(out_dir, "ratings.json"), "w", encoding="utf-8") as out:
        json.dump(ratings, out, indent=1)
    print(f"exported {len(trials)} trials, {len(ratings)} ratings")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
