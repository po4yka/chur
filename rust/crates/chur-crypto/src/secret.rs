use subtle::{Choice, ConstantTimeEq};
use zeroize::Zeroize;

use chur_core::limits::KEY_LEN;

/// ```compile_fail
/// let key = chur_crypto::Key::new([0u8; 32]);
/// println!("{key:?}");
/// ```
///
/// ```compile_fail
/// #[derive(Debug)]
/// struct Session {
///     root: chur_crypto::Key,
/// }
/// ```
pub struct Secret<const N: usize>([u8; N]);

impl<const N: usize> Zeroize for Secret<N> {
    fn zeroize(&mut self) {
        self.0.zeroize();
    }
}

impl<const N: usize> Drop for Secret<N> {
    fn drop(&mut self) {
        self.zeroize();
    }
}

impl<const N: usize> Secret<N> {
    #[must_use]
    pub const fn new(bytes: [u8; N]) -> Self {
        Self(bytes)
    }

    #[must_use]
    pub const fn zeroed() -> Self {
        Self([0u8; N])
    }

    #[must_use]
    pub const fn expose(&self) -> &[u8; N] {
        &self.0
    }

    #[must_use]
    pub const fn expose_mut(&mut self) -> &mut [u8; N] {
        &mut self.0
    }

    #[must_use]
    pub const fn len(&self) -> usize {
        N
    }

    #[must_use]
    pub const fn is_empty(&self) -> bool {
        N == 0
    }

    #[must_use]
    pub fn duplicate(&self) -> Self {
        let mut copy = Self::zeroed();
        copy.0.copy_from_slice(&self.0);
        copy
    }
}

impl<const N: usize> ConstantTimeEq for Secret<N> {
    fn ct_eq(&self, other: &Self) -> Choice {
        self.0.ct_eq(&other.0)
    }
}

impl<const N: usize> PartialEq for Secret<N> {
    fn eq(&self, other: &Self) -> bool {
        self.ct_eq(other).into()
    }
}

impl<const N: usize> Eq for Secret<N> {}

pub type Key = Secret<KEY_LEN>;

#[must_use]
pub fn constant_time_eq(left: &[u8], right: &[u8]) -> bool {
    if left.len() != right.len() {
        return false;
    }
    left.ct_eq(right).into()
}

#[cfg(test)]
mod tests {
    #![allow(clippy::unwrap_used, clippy::panic, clippy::expect_used)]

    use super::*;

    #[test]
    fn a_secret_exposes_the_bytes_it_was_given() {
        let secret = Key::new([7u8; KEY_LEN]);
        assert_eq!(secret.expose(), &[7u8; KEY_LEN]);
        assert_eq!(secret.len(), 32);
        assert!(!secret.is_empty());
    }

    #[test]
    fn equality_is_by_value_and_a_duplicate_matches() {
        let secret = Key::new([3u8; KEY_LEN]);
        assert!(secret == secret.duplicate());
        assert!(secret != Key::new([4u8; KEY_LEN]));
    }

    #[test]
    fn a_zeroed_secret_is_all_zero() {
        assert_eq!(Key::zeroed().expose(), &[0u8; KEY_LEN]);
    }

    #[test]
    fn writing_in_place_reaches_the_buffer() {
        let mut secret = Key::zeroed();
        secret.expose_mut()[0] = 0xff;
        assert_eq!(secret.expose()[0], 0xff);
    }

    #[test]
    fn constant_time_eq_rejects_a_length_mismatch() {
        assert!(constant_time_eq(b"abc", b"abc"));
        assert!(!constant_time_eq(b"abc", b"abd"));
        assert!(!constant_time_eq(b"abc", b"abcd"));
    }
}
