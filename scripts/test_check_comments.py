#!/usr/bin/env python3
"""Offline checks of scripts/check-comments.py on small sources with comment-like text in strings."""

import contextlib
import importlib.util
import io
import json
import sys
import tempfile
import unittest
from pathlib import Path

SPEC = importlib.util.spec_from_file_location("check_comments", Path(__file__).with_name("check-comments.py"))
checker = importlib.util.module_from_spec(SPEC)
sys.modules["check_comments"] = checker
SPEC.loader.exec_module(checker)


def texts(source: str, language: str) -> list[str]:
    return [c.text for c in checker.comments_in(source, language)]


def stripped(source: str, language: str) -> str:
    return checker.strip(source, checker.comments_in(source, language))


class LexerTest(unittest.TestCase):
    def test_rust_strings_lifetimes_and_nesting(self):
        source = (
            'fn f<\'a>(x: &\'a str) -> char {\n'
            '    let u = "http://x/*y*/";\n'
            '    let r = r#"a "//" b"#;\n'
            "    let q = '\"'; let s = '/';\n"
            "    /* outer /* inner */ still */ 'x' // tail\n"
            "}\n"
        )
        self.assertEqual(texts(source, "rust"), ["/* outer /* inner */ still */", "// tail"])

    def test_kotlin_templates_and_raw_strings(self):
        source = (
            'val a = "${map["k//"]} // not"\n'
            'val b = """\n  // inside ${f("/*")}\n"""\n'
            "val c = '/' // real\n"
        )
        self.assertEqual(texts(source, "kotlin"), ["// real"])

    def test_swift_interpolation_and_raw(self):
        source = 'let a = "\\(f("//")) x" // one\nlet b = #"a "// b"#\n/// two\n'
        self.assertEqual(texts(source, "swift"), ["// one", "/// two"])

    def test_hash_languages(self):
        self.assertEqual(texts('a = "#x" # c\nb = """\n# in\n"""\n', "toml"), ["# c"])
        self.assertEqual(texts("k: 'a # b' # c\nurl: x#y\n", "yaml"), ["# c"])
        self.assertEqual(texts('#!/bin/sh\necho "$# ${#x}" # c\ncat <<EOF\n# body\nEOF\n', "shell"), ["# c"])
        self.assertEqual(texts('x = "#"  # c\n', "python"), ["# c"])

    def test_exemptions(self):
        source = "// SAFETY: a\n// continues\nunsafe {}\n// shortcut: limit\n// upgrade\n\n// plain\n"
        comments = checker.comments_in(source, "rust")
        self.assertEqual([c.exempt for c in comments], [True, True, True, True, False])
        self.assertEqual(checker.counted_lines(comments), 1)
        yaml = "- uses: actions/checkout@abc # v7.0.1\n# note\n"
        self.assertEqual(checker.counted_lines(checker.comments_in(yaml, "yaml")), 1)

    def test_compile_fail_doctest_is_a_test(self):
        source = "/// ```compile_fail\n/// let x: u8 = 300;\n/// ```\npub struct A;\n/// text\npub struct B;\n"
        self.assertEqual(checker.counted_lines(checker.comments_in(source, "rust")), 1)

    def test_safety_section_is_a_contract(self):
        source = "/// Opens it.\n///\n/// # Safety\n///\n/// `p` is valid.\n///\n/// # Errors\n/// Fails.\npub unsafe fn f() {}\n"
        comments = checker.comments_in(source, "rust")
        self.assertEqual([c.exempt for c in comments], [False, False, True, True, True, True, False, False])

    def test_shell_here_string_escapes_and_ansi_quotes(self):
        source = "grep x <<< 'no'\n# real\necho \\\"a # c1\nx=$'it\\'s # in' # c2\n"
        self.assertEqual(texts(source, "shell"), ["# real", "# c1", "# c2"])

    def test_properties_and_version_tag_scope(self):
        self.assertEqual(texts("# a\nk=v#x\n! b\n", "properties"), ["# a", "! b"])
        self.assertEqual(checker.counted_lines(checker.comments_in("// 1.5\n", "rust")), 1)


class StripTest(unittest.TestCase):
    def test_whole_line_trailing_and_blank_lines(self):
        source = "//! crate\n\nfn f() {\n    // a\n\n    g(); // b\n\n    // c\n}\n"
        self.assertEqual(stripped(source, "rust"), "fn f() {\n    g();\n}\n")

    def test_inline_block(self):
        self.assertEqual(stripped("f(/* x */ 1)\n", "kotlin"), "f(1)\n")
        self.assertEqual(stripped("catch (e: E) { /* why */ }\n", "kotlin"), "catch (e: E) { }\n")

    def test_block_between_identifiers_keeps_tokens_apart(self):
        self.assertEqual(stripped("val a/* c */b = 1\n", "kotlin"), "val a b = 1\n")


class RatchetTest(unittest.TestCase):
    def run_check(self, baseline, counts):
        saved = (checker.BASELINE, checker.current_counts)
        with tempfile.TemporaryDirectory() as directory:
            checker.BASELINE = Path(directory) / "baseline.json"
            checker.BASELINE.write_text(json.dumps(baseline))
            checker.current_counts = lambda: counts
            try:
                with contextlib.redirect_stdout(io.StringIO()):
                    return checker.check()
            finally:
                checker.BASELINE, checker.current_counts = saved

    def test_ratchet_only_moves_down(self):
        self.assertEqual(self.run_check({"a.rs": 2}, {"a.rs": 2}), 0)
        self.assertEqual(self.run_check({"a.rs": 2}, {"a.rs": 3}), 1)
        self.assertEqual(self.run_check({"a.rs": 2}, {"a.rs": 1}), 1)
        self.assertEqual(self.run_check({}, {"new.kt": 1}), 1)


if __name__ == "__main__":
    unittest.main()
