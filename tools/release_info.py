#!/usr/bin/env python3
"""Describes an APK for the updater of the app: release_info.py APK output-metadata.json FOLDER"""
import hashlib
import json
import os
import sys
import xml.etree.ElementTree as ET

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")


def main(apk, metadata, folder):
    with open(metadata, encoding="utf-8") as handle:
        element = json.load(handle)["elements"][0]
    with open(apk, "rb") as handle:
        data = handle.read()
    strings = ET.parse(os.path.join(ROOT, "app", "src", "main", "res", "values", "strings.xml")).getroot()
    news = next(a for a in strings.findall("string-array") if a.get("name") == "news")
    notes = [(item.text or "").replace("\\'", "'").replace('\\"', '"') for item in news.findall("item")]
    info = {"versionCode": element["versionCode"], "versionName": element["versionName"],
            "sha256": hashlib.sha256(data).hexdigest(), "size": len(data), "notes": notes}
    with open(os.path.join(folder, "version.json"), "w", encoding="utf-8") as handle:
        json.dump(info, handle, ensure_ascii=False, indent=2)
    with open(os.path.join(folder, "notes.md"), "w", encoding="utf-8") as handle:
        handle.write("".join("- %s\n" % line for line in notes))
    print(json.dumps(info, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main(*sys.argv[1:4])
