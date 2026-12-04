---
name: delete-comment
description: "Sweep source comments out of Chur: classify each comment group as Tautology, Stale, Excuse, or Decision Record, file an issue for every excuse, move every decision into an ADR, strip the comments, and tighten the ratchet baseline. Use for /delete-comment, when scripts/check-comments.py fails, or when the comment baseline still lists files."
argument-hint: "[path ...]"
---

# /delete-comment

Goal: the paths given (default: every file in `scripts/comment-baseline.json`, or every file that `scripts/check-comments.py` reports) end with no non-exempt comments, nothing of value is lost, and `python3 scripts/check-comments.py` passes. [ADR-0074](../../../docs/adr/0074-code-carries-no-comments.md) states the rule and the exemptions; the script is the authority on what counts as a comment.

## Steps

1. List the comment groups: `python3 scripts/check-comments.py --list <paths> > groups.jsonl`. Each line has `id`, `path`, `first`, `last`, `doc`, `trailing`, `comment`, and `code_after`. Put the file in the session scratchpad, not in the repository.
2. Classify every group. Read the surrounding code at the base commit when the comment names a symbol, file, section, or number.
   - **Tautology**: restates the name, type, or code. Delete.
   - **Stale**: no longer matches the code. Delete.
   - **Excuse**: justifies a hack, swallowed error, magic value, known gap, or "for now" behavior. Delete, and file one GitHub issue per real weakness: `gh issue create -R po4yka/chur --label bug --title <imperative title> --body <Where (path:line permalink at the base commit), What the code does, Why it is a problem, Suggested fix, quoted comment>`. Search open issues first (`gh issue list -R po4yka/chur --search <keywords>`) and do not file a duplicate. Filing publishes to GitHub, so confirm with the user before the first `gh issue create` of a session.
   - **Decision Record**: a still-true, non-obvious decision. Check `docs/adr/` and the owning spec under `docs/` first; when one already states it, delete the comment. Otherwise add it to an ADR: a new `docs/adr/NNNN-<slug>.md` for a decision that stands alone, or a new section in the decision log ADR for its area. Add the row to `docs/adr/README.md`.
   - **Tool-fed**: a comment whose deletion changes behavior, such as clap `///` help text or a doctest. Move the content into code first (`#[arg(help = ...)]`, `#[command(about = ...)]`, or a unit test), and compare the tool output before and after. A `compile_fail` doctest is exempt and stays.
   For more than about 1,000 groups, split them by module and give each read-only subagent one shard and this classification. Subagents read the base commit with `git show <sha>:<path>`, because the working tree changes while they run, and they write JSON results; the main session files issues and writes ADRs once, so it can remove duplicates.
3. Strip: `python3 scripts/check-comments.py --strip <paths>`, then `cargo fmt --all` in `rust/` when Rust files changed.
   The `experiments/internal-pq/*.patch` overlays carry the stripped lines as context, so they stop applying (CI jobs `cargo deny`, `internal PQ (test)`, `internal PQ (android)`). Regenerate each patch that touches a stripped file: apply the parts in order to the pre-strip tree, normalize both sides the same way (strip, then `rustfmt --edition 2024` for Rust), three-way merge each change onto the stripped tree with `git merge-file`, and diff. Write `///` help text that a patch adds to a clap item as `#[command(about)]` or `#[arg(help)]`. Check with `scripts/build-internal-pq.sh test <new dir>`.
4. Tighten the ratchet: `python3 scripts/check-comments.py --write-baseline`, then `python3 scripts/check-comments.py` must print `0 problems`. The baseline only goes down. Never raise an entry to make a check pass.
5. Run the checks in the `DEVELOPMENT.md` "Build commands" path table for every changed path. A comment-only change can still break code: a lexer error can delete code inside a string. CI runs `scripts/test_check_comments.py`; add a case there for any lexer defect that you find.
6. Commit the strip, the ADRs, and the baseline together, and list the filed issue numbers in the commit body.

## Stop rules

- Every group in the input is classified, and every excuse has an issue or a recorded reason why it is not a real weakness.
- Do not change behavior while you strip. If a comment hides a bug, file the issue; do not fix the bug in the same change.
- A new comment is never the fix for a failing ratchet.
