"""The renderers' golden fixtures, made by the design service's own code path.

    uv run --project services/design python sdk/ui/fixtures/generate.py           # write
    uv run --project services/design python sdk/ui/fixtures/generate.py --check   # fail on drift

It writes, from the design service's seed (`sada_design.seed`) and `sada_contracts.design.fill`:

- `sdk/ui/fixtures/bundle.json`: the seed's bundle.v1, as `GET /bundle` serves it to an app
  without layers of its own.
- `sdk/ui/fixtures/views/<slot>[.<case>].<lang>.json`: `{slot, lang, data, view}` for each seed
  slot's sample and each data set in `services/design/tests/fixtures/`, filled in English and in
  Arabic. Every renderer (web, KMP, Flutter) draws these and compares.
- `apps/sites/src/gallery/<product>.views.json`: each product site's showcase (its gallery page):
  `{bundle, views}`, the bundle with only what a renderer reads (tokens, components, the catalog:
  no slot's template or screen, which name every product) and `views` `{slot: {lang: view}}`
  filled from `<product>.json` (the site's own words and pictures per language), so the site draws
  exactly what an app gets and ships no other product's names.
- `sdk/ui/web/src/seed/`: what the web renderer ships with: the words the catalog's defaults and
  the device's own checks name (`words.json`), and how each token derives from others
  (`derive.json`), so the panel's preview of an edited base token reaches the tokens made from
  it. No bundle: a renderer draws only with the app's own.
"""

import argparse
import difflib
import json
import re
import sys
from pathlib import Path
from typing import Any

from sada_contracts import validate_design
from sada_contracts.design import fill
from sada_design import bundle as bundles
from sada_design.seed import seed
from sada_design.tokens import flatten

ROOT = Path(__file__).resolve().parents[3]
FIXTURES = ROOT / "sdk/ui/fixtures"
WEB_SEED = ROOT / "sdk/ui/web/src/seed"
CASES = ROOT / "services/design/tests/fixtures"
GALLERY = ROOT / "apps/sites/src/gallery"
LANGS = ("en", "ar")
# The words a renderer reads on its own: every key a component's defaults name, and the form
# checks and controls the device draws (`chat.form.*`, `chat.part.*`, `chat.answer.*`,
# `chat.tool.*`).
WORD_PREFIXES = ("chat.form.", "chat.part.", "chat.answer.", "chat.tool.")
REF = re.compile(r"\{([a-z0-9_-]+(?:\.[a-z0-9_-]+)*)\}")


def dump(value: Any) -> str:
    return json.dumps(value, indent=2, ensure_ascii=False, sort_keys=True) + "\n"


def keys_in(value: Any) -> set[str]:
    if isinstance(value, dict):
        found = {value["$key"]} if isinstance(value.get("$key"), str) else set()
        for v in value.values():
            found |= keys_in(v)
        return found
    if isinstance(value, list):
        return {k for v in value for k in keys_in(v)}
    return set()


def css_formula(formula: str) -> str | None:
    """A seed formula as CSS over the token variables: `mix(a, b, w)` as `color-mix()`,
    arithmetic as `calc()`. None for a form CSS can't say."""
    text = formula.strip()

    def refs(part: str) -> str:
        return REF.sub(lambda m: "{" + m.group(1) + "}", part.strip())

    for name in ("mix", "alpha"):
        if text.startswith(f"{name}(") and text.endswith(")"):
            args = [a.strip() for a in text[len(name) + 1 : -1].split(",")]
            try:
                weight = float(args[-1])
            except ValueError:
                return None
            percent = f"{round(weight * 100, 4):g}%"
            if name == "mix" and len(args) == 3:
                return f"color-mix(in srgb, {refs(args[0])} {percent}, {refs(args[1])})"
            if name == "alpha" and len(args) == 2:
                return f"color-mix(in srgb, {refs(args[0])} {percent}, transparent)"
            return None
    if re.fullmatch(r"[\s0-9.+\-*/(){}a-z_]*", text) and "(" not in text.replace("{", ""):
        return f"calc({refs(text)})"
    return None


def derive(theme: dict[str, Any]) -> dict[str, dict[str, str]]:
    """Per mode, each token made from others: an alias as `{other}`, a formula as CSS."""
    light, dark = bundles.tokens.themes([theme.get("tokens")], [(theme.get("modes") or {}).get("dark")])
    out: dict[str, dict[str, str]] = {}
    for mode, group in (("light", light), ("dark", dark)):
        made: dict[str, str] = {}
        for path, raw in flatten(group).items():
            if raw.formula:
                css = css_formula(raw.formula)
                if css:
                    made[path] = css
            elif isinstance(raw.value, str) and REF.fullmatch(raw.value):
                made[path] = raw.value
        out[mode] = dict(sorted(made.items()))
    return out


def outputs() -> dict[Path, str]:
    s = seed()
    whole, problems = bundles.build(s, [], s.slots, bundles.design_version(s, 0))
    if problems:
        sys.exit(f"the seed's tokens don't resolve: {problems}")
    validate_design("bundle.v1", whole)
    files: dict[Path, str] = {FIXTURES / "bundle.json": dump(whole)}

    cases: list[tuple[str, str, Any]] = [(slot, "", spec["sample"]) for slot, spec in s.slots.items()]
    for path in sorted(CASES.glob("*.json")):
        case = json.loads(path.read_text(encoding="utf-8"))
        slot = case["slot"]
        name = path.name.removesuffix(".json").removeprefix(slot).lstrip(".")
        cases.append((slot, name, case["data"]))
    for slot, name, data in cases:
        template = s.templates[slot]
        for lang in LANGS:
            view = fill(template["root"], data, lang=lang, words=s.words)
            validate_design("node.v1", view)
            stem = ".".join(p for p in (slot, name, lang) if p)
            files[FIXTURES / "views" / f"{stem}.json"] = dump(
                {"slot": slot, "lang": lang, "data": data, "view": view}
            )

    for path in sorted(GALLERY.glob("*.json")):
        if path.name.endswith(".views.json"):
            continue
        shown: dict[str, dict[str, Any]] = {}
        for slot, by_lang in json.loads(path.read_text(encoding="utf-8")).items():
            shown[slot] = {}
            for lang in LANGS:
                view = fill(s.templates[slot]["root"], by_lang[lang], lang=lang, words=s.words)
                validate_design("node.v1", view)
                shown[slot][lang] = view
        drawn = {k: v for k, v in whole.items() if k not in ("templates", "screens", "start")}
        files[path.with_suffix(".views.json")] = dump({"bundle": drawn, "views": shown})

    wanted = keys_in(whole["components"])
    words = {
        lang: {
            k: v
            for k, v in sorted(s.words[lang].items())
            if k in wanted or k.startswith(WORD_PREFIXES)
        }
        for lang in LANGS
    }
    files[WEB_SEED / "words.json"] = dump(words)
    files[WEB_SEED / "derive.json"] = dump(derive(s.theme))
    return files


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--check", action="store_true", help="fail when a written file differs")
    args = parser.parse_args()
    files = outputs()
    if args.check:
        drift = []
        for path, text in files.items():
            have = path.read_text(encoding="utf-8") if path.exists() else ""
            if have != text:
                drift.append(str(path.relative_to(ROOT)))
                sys.stderr.writelines(
                    list(difflib.unified_diff(have.splitlines(True), text.splitlines(True), str(path), "fresh", n=1))[:40]
                )
        stale = {p for p in (FIXTURES / "views").glob("*.json")} - set(files)
        drift += [f"{p.relative_to(ROOT)} (stale)" for p in sorted(stale)]
        if drift:
            print("the fixtures drifted from the seed; run sdk/ui/fixtures/generate.py:", *drift, sep="\n  ", file=sys.stderr)
            return 1
        print(f"fixtures match the seed ({len(files)} files)")
        return 0
    for p in (FIXTURES / "views").glob("*.json"):
        if p not in files:
            p.unlink()
    for path, text in files.items():
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")
    print(f"wrote {len(files)} files")
    return 0


if __name__ == "__main__":
    sys.exit(main())
