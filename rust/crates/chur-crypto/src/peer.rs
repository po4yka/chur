use crate::kdf::{self, Context, Label};
use crate::{Key, random};
use chur_core::{ChurStatus, Error, Result, ensure};
use sha2::{Digest, Sha256};
use x25519_dalek::{PublicKey, StaticSecret};
use zeroize::Zeroizing;

pub const HELLO_LEN: usize = 72;

pub struct EphemeralKey(StaticSecret);

impl EphemeralKey {
    pub fn generate() -> Result<Self> {
        let seed = random::secret::<32>()?;
        Ok(Self(StaticSecret::from(*seed.expose())))
    }

    #[must_use]
    pub fn public_key(&self) -> [u8; 32] {
        PublicKey::from(&self.0).to_bytes()
    }

    pub fn agree(self, remote: &[u8; 32]) -> Result<Key> {
        let shared = self.0.diffie_hellman(&PublicKey::from(*remote));
        ensure!(
            shared.was_contributory(),
            AuthenticationFailed,
            "peer ephemeral key is invalid"
        );
        let mut key = Key::zeroed();
        key.expose_mut().copy_from_slice(shared.as_bytes());
        Ok(key)
    }
}

pub struct SessionKeys {
    pub initiator: Key,
    pub listener: Key,
    pub binding: Key,
}

pub fn transcript(initiator: &[u8], listener: &[u8]) -> Result<[u8; 32]> {
    ensure!(
        initiator.len() == HELLO_LEN && listener.len() == HELLO_LEN,
        InvalidInput,
        "peer hello is invalid"
    );
    let mut hash = Sha256::new();
    hash.update(b"CHUR\0P2P\0TRANSCRIPT\0V2");
    hash.update(initiator);
    hash.update(listener);
    Ok(hash.finalize().into())
}

pub fn session_keys(secret: &Key, shared: &Key, transcript: &[u8; 32]) -> Result<SessionKeys> {
    let mut input = Zeroizing::new([0u8; 64]);
    input[..32].copy_from_slice(secret.expose());
    input[32..].copy_from_slice(shared.expose());
    let derive = |direction: u8| {
        kdf::derive(
            &*input,
            Label::PeerSession,
            &Context::peer_session(transcript, direction),
        )
    };
    Ok(SessionKeys {
        initiator: derive(1)?,
        listener: derive(0)?,
        binding: kdf::derive(
            &*input,
            Label::PeerTranscriptBinding,
            &Context::peer_transcript(transcript),
        )
        .map_err(|_| Error::new(ChurStatus::InternalFailure, "peer key derivation failed"))?,
    })
}

#[cfg(test)]
#[allow(clippy::unwrap_used)]
mod tests {
    use super::*;

    #[test]
    fn the_shared_secret_changes_every_key_for_one_invitation_and_transcript() {
        let secret = Key::new([7; 32]);
        let transcript = [9; 32];
        let first = session_keys(&secret, &Key::new([1; 32]), &transcript).unwrap();
        let second = session_keys(&secret, &Key::new([2; 32]), &transcript).unwrap();
        assert_ne!(first.initiator.expose(), second.initiator.expose());
        assert_ne!(first.listener.expose(), second.listener.expose());
        assert_ne!(first.binding.expose(), second.binding.expose());
        assert_ne!(first.initiator.expose(), first.listener.expose());
        assert_ne!(first.initiator.expose(), first.binding.expose());
    }

    #[test]
    fn both_sides_agree_and_a_low_order_key_is_refused() {
        let left = EphemeralKey::generate().unwrap();
        let right = EphemeralKey::generate().unwrap();
        let (left_public, right_public) = (left.public_key(), right.public_key());
        assert_eq!(
            left.agree(&right_public).unwrap().expose(),
            right.agree(&left_public).unwrap().expose()
        );
        let error = EphemeralKey::generate()
            .unwrap()
            .agree(&[0; 32])
            .err()
            .unwrap();
        assert_eq!(error.status(), ChurStatus::AuthenticationFailed);
    }
}
