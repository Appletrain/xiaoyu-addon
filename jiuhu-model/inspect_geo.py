import json, glob, os

def dump_bones(identifier, bones, tw=None, th=None):
    print("   %s tw=%s th=%s bones=%d" % (identifier, tw, th, len(bones)))
    for b in bones:
        print("     %-28s parent=%-24s cubes=%d" % (b.get("name"), b.get("parent", "-"), len(b.get("cubes", []))))

for path in sorted(glob.glob(r"E:\yuanma\jiuhu-model\*.geo.json")):
    with open(path, "r", encoding="utf-8") as f:
        data = json.load(f)
    print("===", os.path.basename(path), "format_version=", data.get("format_version"))
    for key, val in data.items():
        if "geometry" not in key:
            continue
        if isinstance(val, dict) and "bones" in val:
            dump_bones(key, val["bones"], val.get("texture_width"), val.get("texture_height"))
        elif isinstance(val, list):
            for g in val:
                dump_bones(g.get("description", {}).get("identifier", key), g.get("bones", []),
                           g.get("description", {}).get("texture_width"),
                           g.get("description", {}).get("texture_height"))
