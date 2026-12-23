"""Exports what the bench needs from a copy of the phone's database.

Usage: python tools/export_windows.py <tremolo.db> <out dir>
Writes windows.jsonl (one recording per line), trials.json and ratings.json. When the
prefs.xml of the same backup lies next to the database, zones.txt gets the time zones the
wearer was in; without it the bench reads all times in the zone of this computer.
Work on a copy: opening the database folds its -wal file into it.
"""
import json
import os
import sqlite3
import sys
import xml.etree.ElementTree as ElementTree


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
    prefs = os.path.join(os.path.dirname(os.path.abspath(db_path)), "prefs.xml")
    if os.path.isfile(prefs):
        zones = [e.text for e in ElementTree.parse(prefs).getroot() if e.get("name") == "zones" and e.text]
        if zones:
            with open(os.path.join(out_dir, "zones.txt"), "w", encoding="utf-8") as out:
                out.write(zones[0])
    print(f"exported {len(trials)} trials, {len(ratings)} ratings")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
