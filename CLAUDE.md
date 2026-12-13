@AGENTS.md

## Claude Code

The task guides above are skills here, invoked by name. Hooks in
`.claude/settings.json` deny edits under `build/` and `../cpython`, ask before
edits to Jython 2 directories, and stop `gradlew` when the configured CPython
is not 3.11. They need `python3` on PATH.
