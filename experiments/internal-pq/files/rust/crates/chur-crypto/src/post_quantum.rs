use crate::Key;
use chur_core::{ChurStatus, Error, Result};
use hpke::aead::ChaCha20Poly1305;
use hpke::kdf::HkdfSha256;
use hpke::kem::XWing;
use hpke::{Deserializable, Kem, OpModeR, OpModeS, Serializable};
use ml_dsa::{Keypair, MlDsa65, Signature, Signer, SigningKey, Verifier, VerifyingKey};
use zeroize::Zeroizing;

pub const RECIPIENT_LEN: usize = 1216;
pub const ENCAP_LEN: usize = 1120;
pub const ENVELOPE_LEN: usize = ENCAP_LEN + 32 + 16;
pub const VERIFY_LEN: usize = 1952;
pub const SIGNATURE_LEN: usize = 3309;

fn invalid_key() -> Error {
    Error::new(
        ChurStatus::AuthenticationFailed,
        "invalid recipient key or envelope",
    )
}

pub fn validate_contribution(public: &[u8; 32]) -> Result<()> {
    let check = x25519_dalek::StaticSecret::from([0x5a; 32])
        .diffie_hellman(&x25519_dalek::PublicKey::from(*public));
    if check.was_contributory() {
        Ok(())
    } else {
        Err(invalid_key())
    }
}

fn parse_recipient(recipient: &[u8; RECIPIENT_LEN]) -> Result<<XWing as Kem>::PublicKey> {
    validate_contribution(recipient.last_chunk().ok_or_else(invalid_key)?)?;
    <XWing as Kem>::PublicKey::from_bytes(recipient).map_err(|_| invalid_key())
}

pub fn validate_recipient(recipient: &[u8; RECIPIENT_LEN]) -> Result<()> {
    parse_recipient(recipient).map(drop)
}

pub fn validate_encapsulation(encapsulation: &[u8; ENCAP_LEN]) -> Result<()> {
    validate_contribution(encapsulation.last_chunk().ok_or_else(invalid_key)?)
}

pub fn recipient_public(seed: &Key) -> Result<[u8; RECIPIENT_LEN]> {
    let secret =
        <XWing as Kem>::PrivateKey::from_bytes(seed.expose()).map_err(|_| invalid_key())?;
    Ok(XWing::sk_to_pk(&secret).to_bytes().into())
}

pub fn seal_key(
    recipient: &[u8; RECIPIENT_LEN],
    info: &[u8],
    header: &[u8],
    key: &Key,
) -> Result<[u8; ENVELOPE_LEN]> {
    let pk = parse_recipient(recipient)?;
    let (enc, ciphertext) = hpke::single_shot_seal::<ChaCha20Poly1305, HkdfSha256, XWing>(
        &OpModeS::Base,
        &pk,
        info,
        key.expose(),
        header,
    )
    .map_err(|_| Error::new(ChurStatus::InternalFailure, "recipient key seal failed"))?;
    let mut envelope = [0; ENVELOPE_LEN];
    enc.write_exact(&mut envelope[..ENCAP_LEN]);
    envelope[ENCAP_LEN..].copy_from_slice(&ciphertext);
    Ok(envelope)
}

pub fn open_key(
    seed: &Key,
    info: &[u8],
    header: &[u8],
    envelope: &[u8; ENVELOPE_LEN],
) -> Result<Key> {
    let sk = <XWing as Kem>::PrivateKey::from_bytes(seed.expose()).map_err(|_| invalid_key())?;
    let encapsulation = envelope.first_chunk().ok_or_else(invalid_key)?;
    validate_encapsulation(encapsulation)?;
    let enc = <XWing as Kem>::EncappedKey::from_bytes(encapsulation).map_err(|_| invalid_key())?;
    let plaintext = Zeroizing::new(
        hpke::single_shot_open::<ChaCha20Poly1305, HkdfSha256, XWing>(
            &OpModeR::Base,
            &sk,
            &enc,
            info,
            &envelope[ENCAP_LEN..],
            header,
        )
        .map_err(|_| invalid_key())?,
    );
    let mut key = Key::zeroed();
    key.expose_mut().copy_from_slice(&plaintext);
    Ok(key)
}

pub struct IdentitySigner(SigningKey<MlDsa65>);

impl IdentitySigner {
    #[must_use]
    pub fn from_seed(seed: &[u8; 32]) -> Self {
        Self(SigningKey::from_seed(seed.into()))
    }

    #[must_use]
    pub fn seed(&self) -> &[u8; 32] {
        self.0.as_seed().as_ref()
    }

    #[must_use]
    pub fn public(&self) -> [u8; VERIFY_LEN] {
        self.0.verifying_key().encode().into()
    }

    #[must_use]
    pub fn sign(&self, record: &[u8]) -> [u8; SIGNATURE_LEN] {
        self.0.sign(record).encode().into()
    }
}

pub fn verify(
    public: &[u8; VERIFY_LEN],
    record: &[u8],
    signature: &[u8; SIGNATURE_LEN],
) -> Result<()> {
    let failure = || {
        Error::new(
            ChurStatus::AuthenticationFailed,
            "device signature did not verify",
        )
    };
    let pk = VerifyingKey::<MlDsa65>::decode(public.into());
    let sig = Signature::<MlDsa65>::try_from(signature.as_slice()).map_err(|_| failure())?;
    pk.verify(record, &sig).map_err(|_| failure())
}
