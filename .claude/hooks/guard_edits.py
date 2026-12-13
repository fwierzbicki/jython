# PreToolUse hook (Edit|Write|MultiEdit|NotebookEdit): steer edits to live source.
#   build output        -> deny: it is regenerated; edit the generator or template
#   ../cpython          -> deny: the reference implementation is read-only
#   Jython 2 legacy dirs -> ask: normally read as prior art, not edited
import json, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CPYTHON = ROOT.parent / "cpython"
LEGACY = {"src", "Lib", "lib-python", "Demo", "Doc", "Misc", "ast", "grammar",
          "installer", "maven", "tests"}


def decide(path):
    if path.is_relative_to(CPYTHON):
        return "deny", ("../cpython is the read-only CPython reference. "
                        "Port the behaviour into core/src/main/java instead.")
    if not path.is_relative_to(ROOT):
        return None
    parts = path.relative_to(ROOT).parts
    if "build" in parts:
        return "deny", ("Files under build/ are generated and overwritten by the next build. "
                        "Edit the source named in AGENTS.md > Generated code.")
    if parts and parts[0] in LEGACY:
        return "ask", (f"{parts[0]}/ is Jython 2 legacy, outside the build. "
                       "New work goes in core/; legacy is read as prior art.")
    return None


def main():
    event = json.load(sys.stdin)
    tool_input = event.get("tool_input", {})
    raw = tool_input.get("file_path") or tool_input.get("notebook_path")
    if not raw:
        return
    path = (Path(event.get("cwd", ROOT)) / raw).resolve()
    verdict = decide(path)
    if verdict:
        decision, reason = verdict
        json.dump({"hookSpecificOutput": {
            "hookEventName": "PreToolUse",
            "permissionDecision": decision,
            "permissionDecisionReason": reason}}, sys.stdout)


main()
