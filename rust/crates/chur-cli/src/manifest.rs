use std::collections::BTreeMap;
use std::fmt;
use std::path::{Path, PathBuf};

use serde::{Deserialize, Serialize};
use serde_json::Value;

pub const INLINE_MAX: usize = 4096;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Outcome {
    Accept,
    Reject,
}

impl fmt::Display for Outcome {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(match self {
            Outcome::Accept => "accept",
            Outcome::Reject => "reject",
        })
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Generator {
    pub name: String,
    pub version: String,
    pub commit: String,
    pub toolchain: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct VectorEntry {
    pub vector_id: String,
    pub spec: String,
    pub spec_section: String,
    pub purpose: String,
    pub outcome: Outcome,
    pub inputs: BTreeMap<String, Value>,
    #[serde(default, skip_serializing_if = "BTreeMap::is_empty")]
    pub expected: BTreeMap<String, Value>,
    #[serde(default, skip_serializing_if = "BTreeMap::is_empty")]
    pub decoded: BTreeMap<String, Value>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub error_code: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub notes: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub superseded_by: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Manifest {
    pub manifest_version: u32,
    pub spec_commit: String,
    pub generator: Generator,
    pub vectors: Vec<VectorEntry>,
}

#[derive(Debug, Clone)]
pub struct Vector {
    pub format_word: String,
    pub entry: VectorEntry,
    pub files: Vec<(PathBuf, Vec<u8>)>,
}

#[must_use]
pub fn hex_of(bytes: &[u8]) -> String {
    hex::encode(bytes)
}

#[must_use]
pub fn number(value: u64) -> Value {
    if value <= 9_007_199_254_740_991 {
        Value::from(value)
    } else {
        Value::from(value.to_string())
    }
}

pub const FORMAT_DIRECTORIES: &[(&str, &str)] = &[
    ("canonical-encoding", "canonical-encoding"),
    ("key-derivation", "key-derivations"),
    ("password-slot", "password-slots"),
    ("recovery-slot", "recovery-slots"),
    ("keystore-slot", "keystore-slots"),
    ("keychain-slot", "keychain-slots"),
    ("vault-descriptor", "vault-descriptors"),
    ("collection-envelope", "collection-envelopes"),
    ("object-key-envelope", "object-key-envelopes"),
    ("object", "object-containers"),
    ("backup", "backup-packages"),
    ("operation", "sync-operations"),
    ("collection-grant", "collection-grants"),
    ("collection-membership", "collection-memberships"),
    ("collection-operation", "collection-operations"),
];

#[must_use]
pub fn format_directory(format_word: &str) -> Option<&'static str> {
    FORMAT_DIRECTORIES
        .iter()
        .find(|(word, _)| *word == format_word)
        .map(|(_, directory)| *directory)
}

#[must_use]
pub fn fixture_dir(format_word: &str, outcome: Outcome) -> &'static str {
    match outcome {
        Outcome::Accept => format_directory(format_word).unwrap_or("unallocated"),
        Outcome::Reject => "negative",
    }
}

pub struct VectorBuilder {
    format_word: String,
    format_dir: String,
    entry: VectorEntry,
    files: Vec<(PathBuf, Vec<u8>)>,
}

impl VectorBuilder {
    #[must_use]
    pub fn accept(
        format_word: &str,
        vector_id: &str,
        spec: &str,
        spec_section: &str,
        purpose: &str,
    ) -> Self {
        Self::new(
            format_word,
            vector_id,
            spec,
            spec_section,
            purpose,
            Outcome::Accept,
            None,
        )
    }

    #[must_use]
    pub fn reject(
        format_word: &str,
        vector_id: &str,
        spec: &str,
        spec_section: &str,
        purpose: &str,
        error_code: &str,
    ) -> Self {
        Self::new(
            format_word,
            vector_id,
            spec,
            spec_section,
            purpose,
            Outcome::Reject,
            Some(error_code.to_owned()),
        )
    }

    fn new(
        format_word: &str,
        vector_id: &str,
        spec: &str,
        spec_section: &str,
        purpose: &str,
        outcome: Outcome,
        error_code: Option<String>,
    ) -> Self {
        Self {
            format_word: format_word.to_owned(),
            format_dir: fixture_dir(format_word, outcome).to_owned(),
            entry: VectorEntry {
                vector_id: vector_id.to_owned(),
                spec: spec.to_owned(),
                spec_section: spec_section.to_owned(),
                purpose: purpose.to_owned(),
                outcome,
                inputs: BTreeMap::new(),
                expected: BTreeMap::new(),
                decoded: BTreeMap::new(),
                error_code,
                notes: None,
                superseded_by: None,
            },
            files: Vec::new(),
        }
    }

    fn value_for(&mut self, role: &str, bytes: &[u8], single: bool) -> Value {
        if bytes.len() <= INLINE_MAX {
            return Value::from(hex_of(bytes));
        }
        let name = if single {
            format!("{}.bin", self.entry.vector_id)
        } else {
            format!("{}.{role}.bin", self.entry.vector_id)
        };
        let path = Path::new(&self.format_dir).join(&name);
        let reference = format!("{}/{name}", self.format_dir);
        self.files.push((path, bytes.to_vec()));
        serde_json::json!({ "file": reference })
    }

    #[must_use]
    pub fn input_bytes(mut self, role: &str, bytes: &[u8]) -> Self {
        let value = self.value_for(role, bytes, false);
        self.entry.inputs.insert(role.to_owned(), value);
        self
    }

    #[must_use]
    pub fn input(mut self, role: &str, value: Value) -> Self {
        self.entry.inputs.insert(role.to_owned(), value);
        self
    }

    #[must_use]
    pub fn expect_single_fixture(mut self, role: &str, bytes: &[u8]) -> Self {
        let value = self.value_for(role, bytes, true);
        self.entry.expected.insert(role.to_owned(), value);
        self
    }

    #[must_use]
    pub fn expect_bytes(mut self, role: &str, bytes: &[u8]) -> Self {
        let value = self.value_for(role, bytes, false);
        self.entry.expected.insert(role.to_owned(), value);
        self
    }

    #[must_use]
    pub fn expect(mut self, role: &str, value: Value) -> Self {
        self.entry.expected.insert(role.to_owned(), value);
        self
    }

    #[must_use]
    pub fn decoded(mut self, role: &str, value: Value) -> Self {
        self.entry.decoded.insert(role.to_owned(), value);
        self
    }

    #[must_use]
    pub fn note(mut self, text: &str) -> Self {
        self.entry.notes = Some(text.to_owned());
        self
    }

    #[must_use]
    pub fn superseded_by(mut self, vector_id: &str) -> Self {
        self.entry.superseded_by = Some(vector_id.to_owned());
        self
    }

    #[must_use]
    pub fn build(self) -> Vector {
        Vector {
            format_word: self.format_word,
            entry: self.entry,
            files: self.files,
        }
    }
}
