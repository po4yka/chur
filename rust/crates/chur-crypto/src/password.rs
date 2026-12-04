use argon2::{Algorithm, Argon2, Block, ParamsBuilder, Version};
use zeroize::Zeroizing;

use chur_core::limits::password as bounds;
use chur_core::limits::slot;
use chur_core::status::ChurStatus;
use chur_core::{Error, Result};

use crate::secret::Key;

pub const PROFILE_ID: u16 = 0x0001;

pub const ARGON2_TYPE: u8 = 0x02;

pub const ARGON2_VERSION: u8 = 0x13;

pub fn canonical_bytes(input: &[u8]) -> Result<Zeroizing<Vec<u8>>> {
    if input.len() > bounds::ENCODED_MAX {
        return Err(Error::new(
            ChurStatus::ResourceLimitExceeded,
            "encoded password exceeds the v1 maximum",
        ));
    }
    if input.len() < bounds::ENCODED_MIN {
        return Err(Error::new(
            ChurStatus::InvalidInput,
            "password is empty, which v1 rejects for a new vault",
        ));
    }
    core::str::from_utf8(input).map_err(|_| {
        Error::new(
            ChurStatus::InvalidInput,
            "password bytes are not valid UTF-8",
        )
    })?;
    Ok(Zeroizing::new(input.to_vec()))
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Argon2Params {
    memory_kib: u32,
    iterations: u32,
    parallelism: u32,
}

impl Argon2Params {
    #[must_use]
    pub const fn v1_default() -> Self {
        Self {
            memory_kib: bounds::MEMORY_FLOOR_KIB,
            iterations: bounds::ITERATIONS_FLOOR,
            parallelism: bounds::PARALLELISM_MIN,
        }
    }

    pub const fn validated(memory_kib: u32, iterations: u32, parallelism: u32) -> Result<Self> {
        if memory_kib < bounds::MEMORY_FLOOR_KIB || memory_kib > bounds::MEMORY_MAX_KIB {
            return Err(Error::new(
                ChurStatus::ResourceLimitExceeded,
                "Argon2id memory cost is outside the v1 bounds",
            ));
        }
        if iterations < bounds::ITERATIONS_FLOOR || iterations > bounds::ITERATIONS_MAX {
            return Err(Error::new(
                ChurStatus::ResourceLimitExceeded,
                "Argon2id iteration count is outside the v1 bounds",
            ));
        }
        if parallelism < bounds::PARALLELISM_MIN || parallelism > bounds::PARALLELISM_MAX {
            return Err(Error::new(
                ChurStatus::ResourceLimitExceeded,
                "Argon2id parallelism is outside the v1 bounds",
            ));
        }
        Ok(Self {
            memory_kib,
            iterations,
            parallelism,
        })
    }

    #[must_use]
    pub const fn memory_kib(self) -> u32 {
        self.memory_kib
    }

    #[must_use]
    pub const fn iterations(self) -> u32 {
        self.iterations
    }

    #[must_use]
    pub const fn parallelism(self) -> u32 {
        self.parallelism
    }
}

pub fn check_salt(salt: &[u8]) -> Result<()> {
    let length = u32::try_from(salt.len()).unwrap_or(u32::MAX);
    if !(slot::SALT_MIN..=slot::SALT_MAX).contains(&length) {
        return Err(Error::new(
            ChurStatus::ResourceLimitExceeded,
            "Argon2id salt length is outside the v1 bounds",
        ));
    }
    Ok(())
}

pub fn derive_kek(password: &[u8], salt: &[u8], params: Argon2Params) -> Result<Key> {
    check_salt(salt)?;
    let _permit = semaphore();
    DERIVATIONS.fetch_add(1, core::sync::atomic::Ordering::Relaxed);
    let built = ParamsBuilder::new()
        .m_cost(params.memory_kib)
        .t_cost(params.iterations)
        .p_cost(params.parallelism)
        .output_len(bounds::OUTPUT_LEN)
        .build()
        .map_err(|_| {
            Error::new(
                ChurStatus::ResourceLimitExceeded,
                "Argon2id parameters were rejected by the primitive",
            )
        })?;
    let mut memory = Zeroizing::new(Vec::<Block>::new());
    memory.try_reserve_exact(built.block_count()).map_err(|_| {
        Error::new(
            ChurStatus::KdfMemoryUnavailable,
            "the device could not allocate the approved Argon2id memory",
        )
    })?;
    memory.resize(built.block_count(), Block::new());
    let argon2 = Argon2::new(Algorithm::Argon2id, Version::V0x13, built);
    let mut derived = Key::zeroed();
    argon2
        .hash_password_into_with_memory(password, salt, derived.expose_mut(), memory.as_mut_slice())
        .map_err(|_| {
            Error::new(
                ChurStatus::KdfMemoryUnavailable,
                "the device could not run the approved Argon2id profile",
            )
        })?;
    Ok(derived)
}

static DERIVATIONS: core::sync::atomic::AtomicU64 = core::sync::atomic::AtomicU64::new(0);

#[must_use]
pub fn derivations_performed() -> u64 {
    DERIVATIONS.load(core::sync::atomic::Ordering::Relaxed)
}

fn semaphore() -> std::sync::MutexGuard<'static, ()> {
    static SEMAPHORE: std::sync::Mutex<()> = std::sync::Mutex::new(());
    SEMAPHORE
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner)
}

pub fn check_memory_available(params: Argon2Params) -> Result<()> {
    let blocks = usize::try_from(params.memory_kib).map_err(|_| {
        Error::new(
            ChurStatus::KdfMemoryUnavailable,
            "the approved Argon2id profile does not fit this device's address space",
        )
    })?;
    let bytes = blocks.checked_mul(1024).ok_or_else(|| {
        Error::new(
            ChurStatus::KdfMemoryUnavailable,
            "the approved Argon2id profile does not fit this device's address space",
        )
    })?;
    let _permit = semaphore();
    let mut probe: Vec<u8> = Vec::new();
    probe.try_reserve_exact(bytes).map_err(|_| {
        Error::new(
            ChurStatus::KdfMemoryUnavailable,
            "the device could not allocate the approved Argon2id profile",
        )
    })?;
    drop(probe);
    Ok(())
}

const _: () = assert!(ARGON2_VERSION == 0x13);

#[cfg(test)]
mod tests {
    #![allow(clippy::unwrap_used, clippy::panic, clippy::expect_used)]

    use super::*;

    fn cheap() -> Argon2Params {
        Argon2Params {
            memory_kib: 8,
            iterations: 1,
            parallelism: 1,
        }
    }

    #[test]
    fn the_default_profile_is_the_frozen_floor() {
        let params = Argon2Params::v1_default();
        assert_eq!(params.memory_kib(), 65_536);
        assert_eq!(params.iterations(), 3);
        assert_eq!(params.parallelism(), 1);
    }

    #[test]
    fn parameters_below_the_floor_are_refused() {
        for (memory, iterations, parallelism) in [
            (65_535_u32, 3_u32, 1_u32),
            (524_289, 3, 1),
            (65_536, 2, 1),
            (65_536, 11, 1),
            (65_536, 3, 0),
            (65_536, 3, 5),
        ] {
            let error = Argon2Params::validated(memory, iterations, parallelism).unwrap_err();
            assert_eq!(error.status(), ChurStatus::ResourceLimitExceeded);
        }
    }

    #[test]
    fn parameters_at_every_bound_are_accepted() {
        assert!(Argon2Params::validated(65_536, 3, 1).is_ok());
        assert!(Argon2Params::validated(524_288, 10, 4).is_ok());
    }

    #[test]
    fn no_normalization_is_applied() {
        let composed = canonical_bytes("é".as_bytes()).unwrap();
        let decomposed = canonical_bytes("e\u{0301}".as_bytes()).unwrap();
        assert_ne!(composed.as_slice(), decomposed.as_slice());
        assert_eq!(composed.len(), 2);
        assert_eq!(decomposed.len(), 3);
    }

    #[test]
    fn whitespace_and_case_are_preserved() {
        assert_eq!(
            canonical_bytes(b"  Pass Word  ").unwrap().as_slice(),
            b"  Pass Word  "
        );
    }

    #[test]
    fn length_and_encoding_bounds_are_enforced() {
        assert_eq!(
            canonical_bytes(b"").unwrap_err().status(),
            ChurStatus::InvalidInput
        );
        assert!(canonical_bytes(&[b'a'; 1024]).is_ok());
        assert_eq!(
            canonical_bytes(&[b'a'; 1025]).unwrap_err().status(),
            ChurStatus::ResourceLimitExceeded
        );
        assert_eq!(
            canonical_bytes(&[0xff, 0xfe]).unwrap_err().status(),
            ChurStatus::InvalidInput
        );
    }

    #[test]
    fn a_salt_outside_the_bounds_is_refused() {
        assert!(check_salt(&[0u8; 15]).is_err());
        assert!(check_salt(&[0u8; 16]).is_ok());
        assert!(check_salt(&[0u8; 32]).is_ok());
        assert!(check_salt(&[0u8; 33]).is_err());
    }

    #[test]
    fn the_derivation_is_deterministic_and_salt_bound() {
        let salt = [0x11u8; 16];
        let first = derive_kek(b"password", &salt, cheap()).unwrap();
        let second = derive_kek(b"password", &salt, cheap()).unwrap();
        assert_eq!(first.expose(), second.expose());
        assert_ne!(
            first.expose(),
            derive_kek(b"password", &[0x12u8; 16], cheap())
                .unwrap()
                .expose()
        );
        assert_ne!(
            first.expose(),
            derive_kek(b"passworE", &salt, cheap()).unwrap().expose()
        );
    }

    #[test]
    fn a_one_bit_password_change_derives_a_different_key() {
        let salt = [0x22u8; 16];
        let base = derive_kek(b"correct horse", &salt, cheap()).unwrap();
        let mut changed = b"correct horse".to_vec();
        changed[0] ^= 1;
        assert_ne!(
            base.expose(),
            derive_kek(&changed, &salt, cheap()).unwrap().expose()
        );
    }

    #[test]
    fn the_caller_owned_memory_derives_the_key_the_primitive_derives() {
        let salt = [0x33u8; 16];
        let params = cheap();
        let built = ParamsBuilder::new()
            .m_cost(params.memory_kib())
            .t_cost(params.iterations())
            .p_cost(params.parallelism())
            .output_len(bounds::OUTPUT_LEN)
            .build()
            .unwrap();
        let mut expected = [0u8; 32];
        Argon2::new(Algorithm::Argon2id, Version::V0x13, built)
            .hash_password_into(b"correct horse", &salt, &mut expected)
            .unwrap();
        let derived = derive_kek(b"correct horse", &salt, params).unwrap();
        assert_eq!(derived.expose(), &expected);
    }
}
