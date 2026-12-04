use zeroize::Zeroizing;

use chur_core::limits::COMMITMENT_LEN;

use crate::secret::{Key, constant_time_eq};

pub type Commitment = [u8; COMMITMENT_LEN];

#[must_use]
pub fn commit(tag: &[u8], parts: &[&[u8]]) -> Commitment {
    let mut hasher = Committer::new(tag);
    for part in parts {
        hasher.update(part);
    }
    hasher.finish()
}

#[must_use]
pub fn keyed_commit(key: &Key, tag: &[u8], body: &[u8]) -> Commitment {
    let mut hasher = Zeroizing::new(blake3::Hasher::new_keyed(key.expose()));
    hasher.update(tag);
    hasher.update(body);
    let mut reader = Zeroizing::new(hasher.finalize_xof());
    let mut commitment = [0; COMMITMENT_LEN];
    reader.fill(&mut commitment);
    commitment
}

#[must_use]
pub fn verify_keyed(key: &Key, tag: &[u8], body: &[u8], expected: &[u8]) -> bool {
    constant_time_eq(&keyed_commit(key, tag, body), expected)
}

pub struct Committer {
    hasher: blake3::Hasher,
}

impl Committer {
    #[must_use]
    pub fn new(tag: &[u8]) -> Self {
        let mut hasher = blake3::Hasher::new();
        hasher.update(tag);
        Self { hasher }
    }

    pub fn update(&mut self, bytes: &[u8]) {
        self.hasher.update(bytes);
    }

    #[must_use]
    pub fn finish(&self) -> Commitment {
        *self.hasher.finalize().as_bytes()
    }
}

#[cfg(test)]
mod tests {
    #![allow(clippy::unwrap_used, clippy::panic, clippy::expect_used)]

    use super::*;
    use crate::tuple::tag;

    #[test]
    fn a_commitment_is_thirty_two_bytes() {
        assert_eq!(
            commit(tag::OBJECT_MANIFEST_COMMITMENT, &[b"body"]).len(),
            32
        );
    }

    #[test]
    fn the_domain_tag_separates_two_identical_bodies() {
        let first = commit(tag::OBJECT_MANIFEST_COMMITMENT, &[b"same"]);
        let second = commit(tag::OBJECT_ORDERED_COMMITMENT, &[b"same"]);
        assert_ne!(first, second);
    }

    #[test]
    fn streaming_and_one_shot_agree() {
        let mut streamed = Committer::new(tag::OBJECT_ORDERED_COMMITMENT);
        streamed.update(b"record zero");
        streamed.update(b"record one");
        let one_shot = commit(
            tag::OBJECT_ORDERED_COMMITMENT,
            &[b"record zero", b"record one"],
        );
        assert_eq!(streamed.finish(), one_shot);
    }

    #[test]
    fn a_zero_chunk_object_commits_to_the_tag_alone() {
        let empty = Committer::new(tag::OBJECT_ORDERED_COMMITMENT).finish();
        assert_eq!(empty, commit(tag::OBJECT_ORDERED_COMMITMENT, &[]));
        assert_eq!(
            empty,
            *blake3::hash(tag::OBJECT_ORDERED_COMMITMENT).as_bytes()
        );
    }

    #[test]
    fn a_keyed_commitment_depends_on_the_key() {
        let body = b"descriptor body";
        let first = keyed_commit(&Key::new([1; 32]), tag::VAULT_DESCRIPTOR_AUTH, body);
        let second = keyed_commit(&Key::new([2; 32]), tag::VAULT_DESCRIPTOR_AUTH, body);
        assert_ne!(first, second);
        assert!(verify_keyed(
            &Key::new([1; 32]),
            tag::VAULT_DESCRIPTOR_AUTH,
            body,
            &first
        ));
        assert!(!verify_keyed(
            &Key::new([1; 32]),
            tag::VAULT_DESCRIPTOR_AUTH,
            body,
            &second
        ));
    }

    #[test]
    fn wiped_keyed_commitment_matches_blake3_at_block_and_chunk_boundaries() {
        let key = Key::new([0x71; 32]);
        for length in [0, 1, 63, 64, 65, 1023, 1024, 1025, 4096] {
            let body = vec![0x42; length];
            let mut input = tag::VAULT_DESCRIPTOR_AUTH.to_vec();
            input.extend_from_slice(&body);
            assert_eq!(
                keyed_commit(&key, tag::VAULT_DESCRIPTOR_AUTH, &body),
                *blake3::keyed_hash(key.expose(), &input).as_bytes()
            );
        }
    }

    #[test]
    fn verification_rejects_a_tag_of_the_wrong_length() {
        let key = Key::new([3; 32]);
        let commitment = keyed_commit(&key, tag::VAULT_DESCRIPTOR_AUTH, b"body");
        assert!(!verify_keyed(
            &key,
            tag::VAULT_DESCRIPTOR_AUTH,
            b"body",
            &commitment[..31]
        ));
    }
}
