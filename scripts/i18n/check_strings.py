#!/usr/bin/env python3
"""Check MiDoc's translated strings against the default (English) resources.

usage: python3 -I scripts/i18n/check_strings.py [values-xx/strings.xml ...]
       (with no arguments it checks every app/src/main/res/values-*/strings.xml)

For each translation it checks what aapt and lint would only catch later, or not at all:
  - the same <string>, <plurals> and <string-array> names as English (minus translatable="false");
  - the same format placeholders (%1$s, %d, %%) and line breaks (\\n) in every string and plural item;
  - the plural quantities the language needs (CLDR), each with the %d placeholder;
  - apostrophes escaped as \\' and no stray double quotes (aapt would silently drop them);
  - codigo_idioma matching the folder, because the model's answer language is chosen from it;
  - the names that must stay untranslated (MiDoc, MedGemma, GPU, CPU, .litertlm, HAI-DEF...).
Exit code 1 if anything fails.
"""
import glob
import os
import re
import sys
import xml.etree.ElementTree as ET

RES = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "app", "src", "main", "res")
PLACEHOLDER = re.compile(r"%(?:\d+\$)?[sd]|%%")
# CLDR plural categories for integers that Android's lint expects (zero/two are only Arabic here).
QUANTITIES = {
    "en": {"one", "other"}, "es": {"one", "many", "other"}, "pt": {"one", "many", "other"},
    "fr": {"one", "many", "other"}, "it": {"one", "many", "other"}, "de": {"one", "other"},
    "ru": {"one", "few", "many", "other"}, "ar": {"zero", "one", "two", "few", "many", "other"},
    "hi": {"one", "other"}, "zh": {"other"}, "ja": {"other"},
}
KEEP = ["MiDoc", "MedGemma", "GPU", "CPU", ".litertlm", "HAI-DEF", "Hugging Face", "PDF", "1120"]


def raw_texts(path):
    """name -> raw inner text, as written in the file (to see escapes before the XML parser removes them)."""
    src = open(path, encoding="utf-8").read()
    out = {}
    for m in re.finditer(r'<string name="([^"]+)"[^>]*>(.*?)</string>', src, re.S):
        out[m.group(1)] = m.group(2)
    for m in re.finditer(r'<plurals name="([^"]+)">(.*?)</plurals>', src, re.S):
        for q in re.finditer(r'<item quantity="([^"]+)">(.*?)</item>', m.group(2), re.S):
            out[f"{m.group(1)}#{q.group(1)}"] = q.group(2)
    for m in re.finditer(r'<string-array name="([^"]+)">(.*?)</string-array>', src, re.S):
        for i, it in enumerate(re.finditer(r"<item>(.*?)</item>", m.group(2), re.S)):
            out[f"{m.group(1)}[{i}]"] = it.group(1)
    return out


def load(path):
    root = ET.parse(path).getroot()
    strings, plurals, arrays, fixed = {}, {}, {}, set()
    for e in root:
        name = e.get("name")
        if e.tag == "string":
            if e.get("translatable") == "false":
                fixed.add(name)
            else:
                strings[name] = "".join(e.itertext())
        elif e.tag == "plurals":
            plurals[name] = {i.get("quantity"): "".join(i.itertext()) for i in e}
        elif e.tag == "string-array":
            arrays[name] = ["".join(i.itertext()) for i in e]
    return strings, plurals, arrays, fixed


def marks(s):
    return sorted(PLACEHOLDER.findall(s)), s.count("\\n")


def check(path, base):
    errors = []
    folder = os.path.basename(os.path.dirname(path))            # values-pt, values-zh-rCN...
    lang = folder.split("-")[1] if "-" in folder else "en"
    b_str, b_plu, b_arr, b_fixed = base
    try:
        t_str, t_plu, t_arr, t_fixed = load(path)
    except ET.ParseError as e:
        return [f"XML: {e}"]
    missing = (set(b_str) - set(t_str)) | (set(b_plu) - set(t_plu)) | (set(b_arr) - set(t_arr))
    extra = (set(t_str) - set(b_str)) | (set(t_plu) - set(b_plu)) | (set(t_arr) - set(b_arr)) | t_fixed
    errors += [f"missing: {n}" for n in sorted(missing)]
    errors += [f"not in English (or translatable=false overridden): {n}" for n in sorted(extra)]
    for n, s in t_str.items():
        if n in b_str and marks(s) != marks(b_str[n]):
            errors.append(f"{n}: placeholders/line breaks {marks(s)} != English {marks(b_str[n])}")
    for n, items in t_plu.items():
        if n not in b_plu:
            continue
        want = QUANTITIES.get(lang)
        if want and set(items) != want:
            errors.append(f"{n}: quantities {sorted(items)} != {sorted(want)} for '{lang}'")
        ref = marks(b_plu[n]["other"])
        for q, s in items.items():
            if marks(s) != ref:
                errors.append(f"{n}#{q}: placeholders {marks(s)} != English {ref}")
    for n, items in t_arr.items():
        if n in b_arr and len(items) != len(b_arr[n]):
            errors.append(f"{n}: {len(items)} items, English has {len(b_arr[n])}")
    for key, raw in raw_texts(path).items():
        if re.search(r"(?<!\\)'", raw) and not (raw.startswith('"') and raw.endswith('"')):
            errors.append(f"{key}: unescaped apostrophe (write \\')")
        if re.search(r'(?<!\\)"', raw):
            errors.append(f"{key}: unescaped double quote (aapt drops it; use typographic quotes)")
        if raw[:1] in "@?":
            errors.append(f"{key}: starts with {raw[0]} (escape it)")
    code = t_str.get("codigo_idioma")
    if code != lang:
        errors.append(f"codigo_idioma is {code!r}, folder says {lang!r}")
    for n, s in b_str.items():
        for word in KEEP:
            if word in s and n in t_str and word not in t_str[n]:
                errors.append(f"{n}: '{word}' must stay untranslated")
    return errors


def main():
    reference = os.path.join(RES, "values", "strings.xml")
    base = load(reference)
    files = sys.argv[1:] or sorted(glob.glob(os.path.join(RES, "values-*", "strings.xml")))
    failed = False
    for f in files:
        if os.path.samefile(f, reference):
            continue  # the English reference itself (e.g. from a values*/ glob)
        errs = check(f, base)
        label = os.path.relpath(f)
        if errs:
            failed = True
            print(f"✗ {label}")
            for e in errs:
                print(f"    {e}")
        else:
            print(f"✓ {label}")
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
