"""Print the train, eval, and infer commands."""

from __future__ import annotations

COMMANDS = """\
Python 3.12+ from the repo root:
python3 -m venv ml/.venv && ml/.venv/bin/pip install -r ml/requirements.txt
ml/.venv/bin/python -m lean.train --samples ml/fixtures/samples.jsonl --labels ml/fixtures/labels.jsonl --out ml/out/model
ml/.venv/bin/python -m lean.eval --model ml/out/model --report ml/out/eval.json
ml/.venv/bin/python -m lean.infer --model ml/out/model --samples ml/out/samples.jsonl --out ml/out/proposals.jsonl
"""


def main() -> int:
    print(COMMANDS, end="")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
