"""The SDK's test fixtures are the contract's own: each message and answer under
rafiq/src/jvmTest/fixtures validates against libs/contracts' messages schemas. The `future/`
fixtures are the exception on purpose: parts a newer contract may add, which the SDK must survive.

    uv run --no-project --with jsonschema --with referencing python scripts/validate_fixtures.py
"""

import json
import sys
from pathlib import Path

from jsonschema import Draft202012Validator, FormatChecker
from referencing import Registry, Resource

HERE = Path(__file__).resolve().parents[1]
SCHEMAS = HERE.parents[2] / "libs/contracts/src/sada_contracts/schemas/messages"
FIXTURES = HERE / "rafiq/src/jvmTest/fixtures"


def main() -> int:
    schemas = {p.name: json.loads(p.read_text()) for p in SCHEMAS.glob("*.v1.json")}
    registry = Registry().with_resources(
        (s["$id"], Resource.from_contents(s)) for s in schemas.values()
    )
    checks = {"messages": "message.v1.json", "answers": "part_answer.v1.json"}
    failures = 0
    for folder, schema in checks.items():
        validator = Draft202012Validator(schemas[schema], registry=registry, format_checker=FormatChecker())
        files = sorted((FIXTURES / folder).glob("*.json"))
        if not files:
            print(f"no fixtures in {folder}", file=sys.stderr)
            return 1
        for f in files:
            for error in validator.iter_errors(json.loads(f.read_text())):
                failures += 1
                print(f"{f.relative_to(HERE)}: {'/'.join(map(str, error.absolute_path))}: {error.message}", file=sys.stderr)
    # The future fixtures must NOT pass: they stand for what this contract doesn't know.
    part = Draft202012Validator(schemas["part.v1.json"], registry=registry)
    for f in sorted((FIXTURES / "future").glob("*.json")):
        if part.is_valid(json.loads(f.read_text())):
            failures += 1
            print(f"{f.relative_to(HERE)} is a part.v1: it must stand for a part this contract lacks", file=sys.stderr)
    print(f"[fixtures] {'ok' if not failures else f'{failures} problem(s)'}")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
