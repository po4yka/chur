use sha2::{Digest, Sha256};
use unicode_normalization::UnicodeNormalization;
use zeroize::Zeroizing;

use chur_core::limits::KEY_LEN;
use chur_core::status::ChurStatus;
use chur_core::{Error, Result, ensure};

use crate::secret::Key;

pub const PRINT_MARKER: &str = "chur-recovery-v1";

pub const QR_PREFIX: &str = "chur-recovery-v1:";

pub const WORD_COUNT: usize = 24;

const BITS_PER_WORD: usize = 11;

const CHECKSUM_BITS: usize = 8;

const WORDLIST_SOURCE: &str = include_str!("../data/bip39-english.txt");

fn wordlist() -> &'static [&'static str] {
    use std::sync::OnceLock;
    static LIST: OnceLock<Vec<&'static str>> = OnceLock::new();
    LIST.get_or_init(|| {
        WORDLIST_SOURCE
            .lines()
            .filter(|line| !line.is_empty())
            .collect()
    })
}

#[must_use]
pub fn encode(secret: &Key) -> Vec<&'static str> {
    let entropy = secret.expose();
    let checksum = Sha256::digest(entropy)[0];

    let mut words = Vec::with_capacity(WORD_COUNT);
    for index in 0..WORD_COUNT {
        let mut value = 0usize;
        for offset in 0..BITS_PER_WORD {
            let bit_position = index * BITS_PER_WORD + offset;
            let bit = if bit_position < KEY_LEN * 8 {
                (entropy[bit_position / 8] >> (7 - bit_position % 8)) & 1
            } else {
                (checksum >> (7 - (bit_position - KEY_LEN * 8))) & 1
            };
            value = (value << 1) | usize::from(bit);
        }
        words.push(wordlist()[value]);
    }
    words
}

#[must_use]
pub fn to_phrase(secret: &Key) -> Zeroizing<String> {
    Zeroizing::new(encode(secret).join(" "))
}

#[must_use]
pub fn to_qr_payload(secret: &Key) -> Zeroizing<String> {
    let phrase = to_phrase(secret);
    let mut payload = Zeroizing::new(String::with_capacity(QR_PREFIX.len() + phrase.len()));
    payload.push_str(QR_PREFIX);
    payload.push_str(&phrase);
    payload
}

#[must_use]
pub fn normalize(input: &str) -> Zeroizing<String> {
    let mut decomposed = Zeroizing::new(String::with_capacity(input.len()));
    decomposed.extend(input.nfkd());
    let lowered = Zeroizing::new(decomposed.to_lowercase());
    Zeroizing::new(lowered.split_whitespace().collect::<Vec<_>>().join(" "))
}

pub fn decode(phrase: &str) -> Result<Key> {
    let normalized = normalize(phrase);
    let normalized = normalized
        .strip_prefix(QR_PREFIX)
        .unwrap_or(normalized.as_str())
        .trim();
    let words: Vec<&str> = normalized
        .split(' ')
        .filter(|word| !word.is_empty())
        .collect();
    ensure!(
        words.len() == WORD_COUNT,
        InvalidInput,
        "a v1 recovery phrase is exactly 24 words"
    );

    let mut bits = Zeroizing::new(Vec::<u8>::with_capacity(WORD_COUNT * BITS_PER_WORD));
    for word in &words {
        let index = index_of(word).ok_or_else(|| {
            Error::new(
                ChurStatus::InvalidInput,
                "a word is not in the BIP-39 English list",
            )
        })?;
        for offset in (0..BITS_PER_WORD).rev() {
            bits.push(((index >> offset) & 1) as u8);
        }
    }

    let mut secret = Key::zeroed();
    for (position, bit) in bits.iter().take(KEY_LEN * 8).enumerate() {
        secret.expose_mut()[position / 8] |= bit << (7 - position % 8);
    }
    let mut declared = 0u8;
    for (offset, bit) in bits
        .iter()
        .skip(KEY_LEN * 8)
        .take(CHECKSUM_BITS)
        .enumerate()
    {
        declared |= bit << (7 - offset);
    }
    let expected = Sha256::digest(secret.expose())[0];
    ensure!(
        declared == expected,
        InvalidInput,
        "recovery phrase checksum does not match its words"
    );
    Ok(secret)
}

fn index_of(word: &str) -> Option<usize> {
    if !word.is_ascii() {
        return None;
    }
    let prefix: &str = &word[..4.min(word.len())];
    wordlist()
        .iter()
        .position(|entry| &entry[..4.min(entry.len())] == prefix)
}

const _: () = assert!(KEY_LEN * 8 + CHECKSUM_BITS == WORD_COUNT * BITS_PER_WORD);

#[cfg(test)]
mod tests {
    #![allow(clippy::unwrap_used, clippy::panic, clippy::expect_used)]

    use super::*;

    fn rejection(outcome: Result<Key>) -> ChurStatus {
        match outcome {
            Err(error) => error.status(),
            Ok(_) => panic!("a phrase that must be rejected decoded"),
        }
    }

    #[test]
    fn the_vendored_wordlist_is_the_published_one() {
        let digest = Sha256::digest(WORDLIST_SOURCE.as_bytes());
        let digest_hex: String = digest.iter().map(|byte| format!("{byte:02x}")).collect();
        assert_eq!(
            digest_hex, "2f5eed53a4727b4bf8880d8f3f199efc90e58503646d9ff8eff3a2ed3b24dbda",
            "the vendored BIP-39 English list is not the published one"
        );
        let list = wordlist();
        assert_eq!(list.len(), 2048);
        assert!(
            list.windows(2).all(|pair| pair[0] < pair[1]),
            "list is not sorted"
        );
        let prefixes: std::collections::BTreeSet<&str> =
            list.iter().map(|word| &word[..4.min(word.len())]).collect();
        assert_eq!(
            prefixes.len(),
            2048,
            "four-character prefixes are not unique"
        );
    }

    #[test]
    fn the_all_zero_secret_encodes_to_the_bip39_reference_phrase() {
        let words = encode(&Key::new([0u8; KEY_LEN]));
        assert_eq!(words.len(), 24);
        assert!(words[..23].iter().all(|word| *word == "abandon"));
        assert_eq!(words[23], "art");
    }

    #[test]
    fn the_all_ones_secret_encodes_to_the_bip39_reference_phrase() {
        let words = encode(&Key::new([0xffu8; KEY_LEN]));
        assert!(words[..23].iter().all(|word| *word == "zoo"));
        assert_eq!(words[23], "vote");
    }

    #[test]
    fn a_secret_round_trips_through_the_phrase() {
        for byte in [0x00u8, 0x01, 0x7f, 0x80, 0xfe, 0xff] {
            let secret = Key::new([byte; KEY_LEN]);
            let phrase = encode(&secret).join(" ");
            assert_eq!(decode(&phrase).unwrap().expose(), secret.expose());
        }
        let mut mixed = [0u8; KEY_LEN];
        for (index, slot) in mixed.iter_mut().enumerate() {
            *slot = (index * 7 + 3) as u8;
        }
        let secret = Key::new(mixed);
        assert_eq!(
            decode(&encode(&secret).join(" ")).unwrap().expose(),
            secret.expose()
        );
    }

    #[test]
    fn a_denormalized_re_entry_normalizes_to_the_same_words() {
        let secret = Key::new([0x5a; KEY_LEN]);
        let canonical = encode(&secret).join(" ");
        let messy = format!("  {}  ", canonical.to_uppercase().replace(' ', "\u{00a0} "));
        assert_eq!(normalize(&messy).as_str(), canonical);
        assert_eq!(decode(&messy).unwrap().expose(), secret.expose());

        let fullwidth = canonical.replacen('a', "\u{ff41}", 1);
        assert_eq!(decode(&fullwidth).unwrap().expose(), secret.expose());
    }

    #[test]
    fn the_qr_payload_carries_the_prefix_and_decodes() {
        let secret = Key::new([0x31; KEY_LEN]);
        let payload = to_qr_payload(&secret);
        assert!(payload.starts_with(QR_PREFIX));
        assert_eq!(payload.split(' ').count(), 24);
        assert_eq!(decode(&payload).unwrap().expose(), secret.expose());
    }

    #[test]
    fn a_four_character_abbreviation_matches_the_full_word() {
        let secret = Key::new([0x27; KEY_LEN]);
        let abbreviated: Vec<String> = encode(&secret)
            .iter()
            .map(|word| word.chars().take(4).collect())
            .collect();
        assert_eq!(
            decode(&abbreviated.join(" ")).unwrap().expose(),
            secret.expose()
        );
    }

    #[test]
    fn a_three_letter_word_matches_itself() {
        assert_eq!(wordlist()[index_of("act").unwrap()], "act");
        assert_eq!(wordlist()[index_of("acti").unwrap()], "action");
        assert_eq!(wordlist()[index_of("action").unwrap()], "action");
        assert!(index_of("zzzz").is_none());
    }

    #[test]
    fn a_wrong_word_count_is_refused() {
        let secret = Key::new([0x11; KEY_LEN]);
        let words = encode(&secret);
        for count in [0usize, 1, 12, 23, 25] {
            let phrase = words
                .iter()
                .cycle()
                .take(count)
                .copied()
                .collect::<Vec<_>>()
                .join(" ");
            assert_eq!(
                rejection(decode(&phrase)),
                ChurStatus::InvalidInput,
                "word count {count}"
            );
        }
    }

    #[test]
    fn an_unmatched_word_is_refused_before_any_checksum_work() {
        let secret = Key::new([0x11; KEY_LEN]);
        let mut words = encode(&secret);
        words[5] = "churchur";
        assert_eq!(
            rejection(decode(&words.join(" "))),
            ChurStatus::InvalidInput
        );
    }

    #[test]
    fn a_word_with_any_non_ascii_character_is_rejected_and_does_not_panic() {
        let secret = Key::new([0x11; KEY_LEN]);
        for replacement in ["церковь", "aband\u{043e}n", "word\u{0301}"] {
            let mut words = encode(&secret);
            words[7] = replacement;
            assert_eq!(
                rejection(decode(&words.join(" "))),
                ChurStatus::InvalidInput,
                "{replacement}"
            );
        }
    }

    #[test]
    fn a_failed_checksum_is_refused() {
        let secret = Key::new([0x11; KEY_LEN]);
        let mut words = encode(&secret);
        let replacement = wordlist()
            .iter()
            .find(|entry| **entry != words[23])
            .copied()
            .unwrap();
        words[23] = replacement;
        assert_eq!(
            rejection(decode(&words.join(" "))),
            ChurStatus::InvalidInput
        );
    }

    #[test]
    fn every_single_word_substitution_is_caught_or_decodes_to_another_secret() {
        let secret = Key::new([0x42; KEY_LEN]);
        let canonical = encode(&secret);
        for position in 0..WORD_COUNT {
            let mut words = canonical.clone();
            words[position] = wordlist()[(index_of(canonical[position]).unwrap() + 1) % 2048];
            match decode(&words.join(" ")) {
                Err(error) => assert_eq!(error.status(), ChurStatus::InvalidInput),
                Ok(other) => assert_ne!(
                    other.expose(),
                    secret.expose(),
                    "a changed word at {position} decoded to the same secret"
                ),
            }
        }
    }
}
