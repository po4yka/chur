# ADR-0074: Code carries no comments

- **Status:** Accepted
- **Date:** 2026-12-04
- **Decision owners:** @po4yka
- **Related:** [`../../scripts/check-comments.py`](../../scripts/check-comments.py), [`../../.claude/skills/delete-comment/SKILL.md`](../../.claude/skills/delete-comment/SKILL.md), the decision logs [ADR-0075](0075-rust-catalog-and-core-decisions.md) to [ADR-0082](0082-build-ci-and-tooling-decisions.md)

## Context

The source tree held about 21,000 comment lines in 689 files, about 9% of all first-party lines. A review sorted every comment group into four kinds. Most groups repeated what the name, type, or signature already showed. Some described code that had since changed. Some excused a workaround, and the excuse let the same workaround spread to the next call site. A small part recorded a decision that the code cannot show. Only the last kind has value, and a comment is a bad home for it: the reader must find the right line first, and nothing keeps it true when the code changes.

## Decision

First-party source files carry no comments. This covers Rust, Kotlin, Swift, C, C++, Objective-C++, Python, shell, TOML, YAML, Android XML, Gradle, Java properties, and ProGuard rules, and it includes doc comments (`///`, `//!`, and KDoc).

- A decision goes into an ADR under `docs/adr/` or into the specification that owns the subject.
- An excuse becomes a GitHub issue, and the code that it excused is fixed there.
- A tautology or a stale comment is deleted.

These remain, because a tool or a reviewer reads them and no other place can hold them:

- `SAFETY:` comments on `unsafe` code, and the comment lines that continue them;
- the `# Safety` section of a doc comment on an `unsafe fn`, which is its caller contract and which `clippy::missing_safety_doc` requires;
- `shortcut:` debt markers and their continuation lines (the older `ponytail:` form too), which `ponytail-debt` lists;
- tool directives (`noqa`, `nosec`, `shellcheck`, `swiftlint:`, `swift-tools-version`, and the like) and shebangs;
- the version tag after a pinned action SHA (`# v7.0.1`), which Dependabot reads and rewrites;
- a Rust doc comment that holds a `compile_fail` doctest, because that is a test that cannot be written elsewhere without a new dependency.

`scripts/check-comments.py` enforces the rule as a ratchet. `scripts/comment-baseline.json` gives the number of comment lines that each file may hold. CI fails when a file holds more lines than its entry, and when it holds fewer, so the baseline only moves down. After the first pass the baseline is empty.

Clap reads `///` on CLI arguments as `--help` text. `chur-cli` states that text in `#[command(about = ...)]` and `#[arg(help = ...)]` attributes instead, and the help output did not change.

## Alternatives considered

### Keep comments and review them case by case

Rejected. Review let the 21,000 lines accumulate, and nothing tells a reviewer that a comment has become stale.

### Ban only non-doc comments

Rejected by the owner. Doc comments made up most of the volume, and most of them paraphrased signatures.

### Use a compiler or linter rule

Rejected. Rust, Kotlin, and Swift have no lint that rejects comments. One lexer-based script covers every language in the tree, and its unit tests cover strings that contain comment markers.

## Consequences

### Positive

- About 21,000 lines leave the tree. The remaining lines are code, and a decision has one home.
- A workaround is visible as an open issue, not as a sentence next to it.

### Negative

- `missing_docs` is removed from `[workspace.lints]`, `chur-ffi`, and `chur-jni`. Generated rustdoc has no prose.
- The runnable examples on `err!`, `bail!`, `ensure!`, and `Secret::expose` are gone. Every crate calls those macros, so the ordinary tests still exercise them.
- Python docstrings are string values (`argparse` uses some as `description=__doc__`) and are not checked. The script skips shell heredocs. It treats a `#` line inside a YAML block scalar (`run: |`) as a comment, which is right for the shell scripts in workflows and wrong for any other text in a block scalar. `.gitignore`, cinterop `.def`, and `module.modulemap` files are outside its scope.
