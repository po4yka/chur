use chur_catalog::db::CatalogDb;
use chur_catalog::vault::Session;
use chur_core::{Id, Result, ensure};
use chur_crypto::{Key, Nonce, random};
use chur_format::envelope::{CollectionKeyEnvelope, ObjectKeyEnvelope};

pub fn collection_key(session: &Session, collection_id: &Id, epoch: u64) -> Result<Key> {
    let body = chur_catalog::store::active_collection_envelope(
        session.catalog_ref()?,
        collection_id,
        epoch,
    )?;
    CollectionKeyEnvelope::decode(&body)?.open(session.root_secret()?)
}

pub fn object_key(session: &Session, object_id: &Id) -> Result<Key> {
    object_key_from_catalog(session.catalog_ref()?, session.root_secret()?, object_id)
}

pub(crate) fn object_key_from_catalog(
    catalog: &CatalogDb,
    root_secret: &Key,
    object_id: &Id,
) -> Result<Key> {
    let object = chur_catalog::store::object(catalog, object_id)?;
    let collection = chur_catalog::store::collection(catalog, &object.collection_id)?;
    let object_envelope =
        ObjectKeyEnvelope::decode(&chur_catalog::store::active_envelope(catalog, object_id)?)?;
    ensure!(
        object_envelope.object_id() == object_id
            && object_envelope.collection_id() == &object.collection_id
            && object_envelope.collection_epoch() <= collection.current_epoch,
        AuthenticationFailed,
        "object envelope contradicts its catalog collection"
    );
    let body = chur_catalog::store::active_collection_envelope(
        catalog,
        &object.collection_id,
        object_envelope.collection_epoch(),
    )?;
    let collection_key = CollectionKeyEnvelope::decode(&body)?.open(root_secret)?;
    object_envelope.open(&collection_key)
}

pub fn seal_object_key(
    vault_id: &Id,
    collection_id: &Id,
    collection_epoch: u64,
    collection_key: &Key,
    object_id: &Id,
    envelope_generation: u64,
) -> Result<(Key, Vec<u8>)> {
    let object_key: Key = random::secret::<32>()?;
    let envelope = ObjectKeyEnvelope::seal(
        collection_key,
        *vault_id,
        *collection_id,
        collection_epoch,
        *object_id,
        envelope_generation,
        Nonce::random()?,
        &object_key,
    )?;
    Ok((object_key, envelope.encode()))
}

pub fn ensure_default_collection(session: &mut Session) -> Result<Id> {
    if let Some(existing) = chur_catalog::store::default_collection(session.catalog_ref()?)? {
        return Ok(existing);
    }
    let collection_id = random::id()?;
    let collection_key: Key = random::secret::<32>()?;
    let root = session.root_secret()?.duplicate();
    let vault_id = session.vault_id();
    let envelope = CollectionKeyEnvelope::seal(
        &root,
        vault_id,
        collection_id,
        1,
        1,
        Nonce::random()?,
        &collection_key,
    )?;
    chur_catalog::store::put_collection_with_envelope(
        session.catalog()?,
        &chur_catalog::model::Collection {
            collection_id,
            current_epoch: 1,
            policy_type: chur_catalog::model::COLLECTION_POLICY_VAULT_DEFAULT,
            created_revision: 1,
            status: chur_catalog::model::COLLECTION_STATUS_ACTIVE,
        },
        1,
        &envelope.encode(),
    )?;
    Ok(collection_id)
}
