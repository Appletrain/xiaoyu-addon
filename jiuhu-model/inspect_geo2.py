import json, glob, os

for path in sorted(glob.glob(r"E:\yuanma\jiuhu-model\*.geo.json")):
    with open(path, "r", encoding="utf-8") as f:
        data = json.load(f)
    print("===", os.path.basename(path), "format_version=", data.get("format_version"))
    for key, val in data.items():
        if "geometry" not in key:
            continue
        groups = []
        if isinstance(val, dict) and "bones" in val:
            groups.append(val)
        elif isinstance(val, list):
            groups.extend(val)
        for g in groups:
            bones = g.get("bones", [])
            ident = g.get("description", {}).get("identifier", key) if g.get("description") else key
            print("   %s  bones=%d" % (ident, len(bones)))
            for b in bones:
                n = (b.get("name") or "").lower()
                if any(k in n for k in ("ear", "tail", "fox")):
                    print("     >> %-28s parent=%-24s cubes=%d" % (b.get("name"), b.get("parent", "-"), len(b.get("cubes", []))))
