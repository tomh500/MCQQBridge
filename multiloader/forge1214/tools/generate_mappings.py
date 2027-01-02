"""Generate Forge 1.21.4 reflection and Mixin AP mappings from verified TSRG2 data.

Pass the official-to-production mapping emitted by Minecraft Mavenizer. Cache
file suffixes do not reliably describe their contents; known runtime symbols
are checked before any output is written.
"""
import argparse
import gzip
from pathlib import Path
import re


def generate(source, resources, ap_mapping, *, resource_name="forge1214-reflection.properties",
             runtime_label="Forge 54.1.0", window_symbol="m_91268_"):
    opener = gzip.open if source.suffix == ".gz" else open
    with opener(source, "rt", encoding="utf-8") as stream:
        lines = stream.read().splitlines()
    if not lines[0].startswith("tsrg2 "):
        raise ValueError("Expected TSRG2 input")
    classes, fields, methods = {}, {}, {}
    owner = None
    for line in lines[1:]:
        if not line.strip() or line.startswith("\t\t"):
            continue
        parts = line.split()
        if not line.startswith("\t"):
            owner = parts[0]
            classes[owner] = parts[1]
        elif len(parts) >= 3 and parts[1].startswith("("):
            methods[owner, parts[0], parts[1]] = parts[2]
        elif len(parts) >= 2:
            fields[owner, parts[0]] = parts[1]

    mc = "net/minecraft/client/Minecraft"
    if classes.get(mc) != mc or fields.get((mc, "screen")) != "f_91080_":
        raise ValueError("Wrong namespace: expected official class names and SRG members")
    if methods.get((mc, "getWindow", "()Lcom/mojang/blaze3d/platform/Window;")) != window_symbol:
        raise ValueError(f"Mapping does not match {runtime_label} runtime getWindow")

    properties = {"c|" + old.replace("/", "."): new.replace("/", ".")
                  for old, new in classes.items()}
    for (owner, name), mapped in fields.items():
        properties["f|" + owner.replace("/", ".") + "|" + name] = mapped
    overloads = {}
    for (owner, name, _), mapped in methods.items():
        overloads.setdefault("m|" + owner.replace("/", ".") + "|" + name, set()).add(mapped)
    properties.update({key: ",".join(sorted(values)) for key, values in overloads.items()})
    resources.mkdir(parents=True, exist_ok=True)
    output = resources / resource_name
    output.write_text(f"# Official names to {runtime_label} production namespace\n" +
                      "\n".join(key + "=" + value for key, value in sorted(properties.items())) + "\n",
                      encoding="ascii")

    def descriptor(value):
        return re.sub(r"L([^;]+);", lambda match: "L" + classes.get(match[1], match[1]) + ";", value)

    srg = ["CL: " + old + " " + new for old, new in sorted(classes.items())]
    srg.extend("FD: " + owner + "/" + name + " " + classes[owner] + "/" + mapped
               for (owner, name), mapped in sorted(fields.items()))
    srg.extend("MD: " + owner + "/" + name + " " + desc + " " + classes[owner] + "/" + mapped + " " + descriptor(desc)
               for (owner, name, desc), mapped in sorted(methods.items()))
    ap_mapping.parent.mkdir(parents=True, exist_ok=True)
    ap_mapping.write_text("\n".join(srg) + "\n", encoding="ascii")
    label = "Forge54" if runtime_label == "Forge 54.1.0" else runtime_label
    print(f"Verified {label} mappings: {len(classes)} classes, {len(fields)} fields, {len(methods)} methods")
    return output, ap_mapping


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("resources", type=Path)
    parser.add_argument("ap_mapping", type=Path)
    parser.add_argument("--resource-name", default="forge1214-reflection.properties")
    parser.add_argument("--runtime-label", default="Forge 54.1.0")
    parser.add_argument("--window-symbol", default="m_91268_")
    args = parser.parse_args()
    generate(args.source, args.resources, args.ap_mapping, resource_name=args.resource_name,
             runtime_label=args.runtime_label, window_symbol=args.window_symbol)
