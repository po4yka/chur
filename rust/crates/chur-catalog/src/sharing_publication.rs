use std::collections::BTreeMap;

use chur_core::{ChurStatus, Error, Id, Result, ensure};
use chur_crypto::{Key, Nonce, random};
use chur_format::constants::{ObjectState, StreamKind};
use chur_format::envelope::ObjectKeyEnvelope;
use chur_sync_protocol::{
    KeyDomain,
    collection_membership::CollectionMembershipState,
    collection_operation::CollectionOperation,
    payload::{MetadataField, MetadataFieldId, OperationPayload, PayloadBody},
};
use rusqlite::params;

use crate::db::map_sqlite;
use crate::{CatalogDb, sharing, sharing_log, store, sync_keys, sync_membership, sync_rotation};

pub const PAGE_MAX: usize = 64;

#[derive(Clone, Copy)]
pub struct Candidate {
    pub object_id: Id,
    pub object_generation: u64,
    pub stream_id: Id,
    pub stream_revision: u32,
    pub store_id: Id,
    pub container_length: u64,
    pub container_commitment: [u8; 32],
}

pub struct Publication {
    pub candidate: Candidate,
    pub create_operation: CollectionOperation,
    pub commit_operation: CollectionOperation,
}

pub fn candidates(
    db: &CatalogDb,
    collection_id: &Id,
    after_object_id: &[u8; 16],
) -> Result<Vec<Candidate>> {
    source_ids(db, collection_id, after_object_id, false)?
        .into_iter()
        .map(|id| candidate(db, collection_id, &id))
        .collect()
}

pub fn peer_source_ids(
    db: &CatalogDb,
    collection_id: &Id,
    after_object_id: &[u8; 16],
) -> Result<Vec<Id>> {
    source_ids(db, collection_id, after_object_id, true)
}

fn source_ids(
    db: &CatalogDb,
    collection_id: &Id,
    after_object_id: &[u8; 16],
    include_corrupt: bool,
) -> Result<Vec<Id>> {
    let mut statement = db
        .connection()
        .prepare(
            "SELECT object_id FROM objects
          WHERE collection_id = ?1 AND (state = ?3 OR (?4 AND state = ?5)) AND object_id > ?2
          ORDER BY object_id LIMIT 64",
        )
        .map_err(|error| map_sqlite(error, "shared objects could not be listed"))?;
    statement
        .query_map(
            params![
                collection_id.as_bytes().as_slice(),
                after_object_id.as_slice(),
                ObjectState::Active.value(),
                include_corrupt,
                ObjectState::Corrupt.value()
            ],
            |row| row.get::<_, Vec<u8>>(0),
        )
        .map_err(|error| map_sqlite(error, "shared objects could not be listed"))?
        .map(|row| {
            let bytes =
                row.map_err(|error| map_sqlite(error, "shared object ID could not be read"))?;
            Id::from_slice(&bytes).map_err(|_| {
                Error::new(ChurStatus::CatalogCorrupt, "shared object ID is malformed")
            })
        })
        .collect()
}

pub fn candidate(db: &CatalogDb, collection_id: &Id, object_id: &Id) -> Result<Candidate> {
    candidate_in(db, collection_id, object_id, false)
}

fn candidate_in(
    db: &CatalogDb,
    collection_id: &Id,
    object_id: &Id,
    deleting: bool,
) -> Result<Candidate> {
    let object = store::object(db, object_id)?;
    ensure!(
        (object.state == ObjectState::Active
            || (deleting
                && matches!(
                    object.state,
                    ObjectState::Deleting | ObjectState::Trashed | ObjectState::Corrupt
                )))
            && object.collection_id == *collection_id,
        NotFound,
        "object is not active in this collection"
    );
    let stream = store::streams(db, object_id)?
        .into_iter()
        .find(|stream| {
            stream.stream_kind == StreamKind::Original
                && stream.stream_id == object.primary_stream_id
        })
        .ok_or_else(|| {
            Error::new(
                ChurStatus::CatalogCorrupt,
                "active object has no original stream",
            )
        })?;
    ensure!(
        stream.stream_revision == 1,
        UnsupportedVersion,
        "shared original stream revision is not supported"
    );
    ensure!(
        stream.ciphertext_size != 0 && stream.final_commitment != [0; 32],
        CatalogCorrupt,
        "original stream is not committed"
    );
    Ok(Candidate {
        object_id: *object_id,
        object_generation: object.object_generation,
        stream_id: stream.stream_id,
        stream_revision: stream.stream_revision,
        store_id: stream.container_path_id,
        container_length: stream.ciphertext_size,
        container_commitment: stream.final_commitment,
    })
}

pub fn ensure_ready(
    db: &CatalogDb,
    root: &Key,
    source_vault_id: Id,
    collection_id: Id,
) -> Result<()> {
    let membership = sync_membership::load(db)?
        .ok_or_else(|| Error::new(ChurStatus::RecoveryRequired, "source membership is absent"))?;
    ensure!(
        membership.vault_id() == &source_vault_id,
        CatalogCorrupt,
        "source membership belongs to another vault"
    );
    let sharing_state = sharing::load(db, &collection_id)?.ok_or_else(|| {
        Error::new(
            ChurStatus::NotFound,
            "collection sharing is not provisioned",
        )
    })?;
    ensure!(
        sharing_state.source_vault_id() == &source_vault_id,
        AuthenticationFailed,
        "collection belongs to another vault"
    );
    ensure!(
        store::collection(db, &collection_id)?.current_epoch == sharing_state.collection_epoch()
            && sync_rotation::load(db, source_vault_id, collection_id, &membership, root)?
                .is_complete(),
        Conflict,
        "collection rotation is not complete"
    );
    Ok(())
}

pub fn publish_page(
    db: &mut CatalogDb,
    root: &Key,
    source_vault_id: Id,
    collection_id: Id,
    candidates: &[Candidate],
) -> Result<Vec<Publication>> {
    publish_page_in(db, root, source_vault_id, collection_id, candidates, false)
}

fn publish_page_in(
    db: &mut CatalogDb,
    root: &Key,
    source_vault_id: Id,
    collection_id: Id,
    candidates: &[Candidate],
    deleting: bool,
) -> Result<Vec<Publication>> {
    ensure!(
        candidates.len() == 1,
        InvalidInput,
        "authoring requires exactly one source object"
    );
    if !deleting {
        ensure_ready(db, root, source_vault_id, collection_id)?;
    }
    let membership = sync_membership::load(db)?
        .ok_or_else(|| Error::new(ChurStatus::RecoveryRequired, "source membership is absent"))?;
    ensure!(
        membership.vault_id() == &source_vault_id,
        CatalogCorrupt,
        "source membership belongs to another vault"
    );
    let (device_id, identity) =
        sync_keys::local_identity(db, root, &membership)?.ok_or_else(|| {
            Error::new(
                ChurStatus::RecoveryRequired,
                "local signing identity is absent",
            )
        })?;
    let sharing_state = sharing::load(db, &collection_id)?.ok_or_else(|| {
        Error::new(
            ChurStatus::NotFound,
            "collection sharing is not provisioned",
        )
    })?;
    ensure!(
        sharing_state.source_vault_id() == &source_vault_id,
        AuthenticationFailed,
        "collection belongs to another vault"
    );
    let epoch = sharing_state.collection_epoch();
    let collection_key =
        sync_keys::collection_key(db, root, source_vault_id, collection_id, epoch)?;
    let domain = KeyDomain::collection(&collection_key, &collection_id, epoch)?;
    let keys = sync_keys::key_directory(db, root, source_vault_id)?;
    let mut memberships = BTreeMap::new();
    memberships.insert(source_vault_id, membership.clone());
    sharing_log::ensure_object_index(db, domain.selector(), &keys)?;
    let mut stored_create = None;
    let mut stored_commit = None;
    sharing_log::visit_object_records(
        db,
        &keys,
        domain.selector(),
        &candidates[0].object_id,
        |operation, payload| {
            match payload.body() {
                PayloadBody::CreateObject { .. } => {
                    ensure!(
                        stored_create.is_none(),
                        CatalogCorrupt,
                        "object has two create operations"
                    );
                    stored_create = Some(operation);
                }
                PayloadBody::CommitObject { .. } => {
                    ensure!(
                        stored_commit.is_none(),
                        CatalogCorrupt,
                        "object has two commit operations"
                    );
                    stored_commit = Some(operation);
                }
                _ => {}
            }
            Ok(())
        },
    )?;
    let mut log = sharing_log::take_cached_log(
        db,
        collection_id,
        epoch,
        *domain.selector(),
        &keys,
        &memberships,
        &sharing_state,
    )?;
    let mut published = Vec::with_capacity(candidates.len());
    for item in candidates {
        ensure!(
            same_candidate(
                item,
                &candidate_in(db, &collection_id, &item.object_id, deleting)?
            ),
            Conflict,
            "object changed during publication"
        );
        let create_operation = match stored_create.take() {
            Some(operation) => {
                let payload = OperationPayload::open_for_collection_operation(&operation, &keys)?;
                ensure!(
                    matches!(payload.body(), PayloadBody::CreateObject {
                    object_id, object_generation, store_id, stream_id, ..
                } if *object_id == item.object_id && *object_generation == item.object_generation
                    && *store_id == item.store_id && *stream_id == item.stream_id),
                    Conflict,
                    "stored creation does not match current object"
                );
                operation
            }
            None => {
                let payload = OperationPayload::new(
                    collection_id,
                    epoch,
                    PayloadBody::CreateObject {
                        object_id: item.object_id,
                        object_generation: item.object_generation,
                        store_id: item.store_id,
                        stream_id: item.stream_id,
                        metadata_fields: metadata_fields(db, &item.object_id)?,
                    },
                )?;
                log.author(
                    db,
                    random::id()?,
                    source_vault_id,
                    device_id,
                    domain.operation_key(),
                    Nonce::random()?,
                    &payload,
                    identity.signing_key(),
                    &membership,
                    &membership,
                    &sharing_state,
                )?
            }
        };
        let commit_operation = match stored_commit.take() {
            Some(operation) => {
                let payload = OperationPayload::open_for_collection_operation(&operation, &keys)?;
                ensure!(
                    matches!(payload.body(), PayloadBody::CommitObject {
                    object_id, object_generation, store_id, container_length, container_commitment, ..
                } if *object_id == item.object_id && *object_generation == item.object_generation
                    && *store_id == item.store_id && *container_length == item.container_length
                    && *container_commitment == item.container_commitment),
                    Conflict,
                    "stored commit does not match current object"
                );
                operation
            }
            None => {
                let envelope = current_envelope(
                    db,
                    root,
                    source_vault_id,
                    collection_id,
                    epoch,
                    &collection_key,
                    &item.object_id,
                )?;
                let payload = OperationPayload::new(
                    collection_id,
                    epoch,
                    PayloadBody::CommitObject {
                        object_id: item.object_id,
                        object_generation: item.object_generation,
                        store_id: item.store_id,
                        container_length: item.container_length,
                        container_commitment: item.container_commitment,
                        object_key_commitment:
                            chur_sync_protocol::object_grant::object_key_commitment(
                                &collection_id,
                                &item.object_id,
                                &envelope.open(&collection_key)?,
                            ),
                    },
                )?;
                log.author(
                    db,
                    random::id()?,
                    source_vault_id,
                    device_id,
                    domain.operation_key(),
                    Nonce::random()?,
                    &payload,
                    identity.signing_key(),
                    &membership,
                    &membership,
                    &sharing_state,
                )?
            }
        };
        published.push(Publication {
            candidate: *item,
            create_operation,
            commit_operation,
        });
    }
    sharing_log::store_cached_log(db, *domain.selector(), log)?;
    Ok(published)
}

pub(crate) fn published_source(
    db: &CatalogDb,
    vault_id: Id,
    object_id: &Id,
    collection_id: &Id,
) -> Result<Option<CollectionMembershipState>> {
    let Some(state) = sharing::load(db, collection_id)? else {
        return Ok(None);
    };
    if state.source_vault_id() != &vault_id {
        return Ok(None);
    }
    let published: i64 = db
        .connection()
        .query_row(
            "SELECT count(*) FROM sharing_object_operations WHERE object_id = ?1 AND kind = 1",
            [object_id.as_bytes().as_slice()],
            |row| row.get(0),
        )
        .map_err(|error| map_sqlite(error, "published deletion cause could not be read"))?;
    Ok((published != 0).then_some(state))
}

pub fn publish_deletion(
    db: &mut CatalogDb,
    root: &Key,
    vault_id: Id,
    object_id: &Id,
    now_ms: u64,
) -> Result<()> {
    let object = store::object(db, object_id)?;
    let Some(state) = published_source(db, vault_id, object_id, &object.collection_id)? else {
        return Ok(());
    };
    let collection = object.collection_id;
    let key = sync_keys::collection_key(db, root, vault_id, collection, state.collection_epoch())?;
    let domain = KeyDomain::collection(&key, &collection, state.collection_epoch())?;
    let keys = sync_keys::key_directory(db, root, vault_id)?;
    sharing_log::ensure_object_index(db, domain.selector(), &keys)?;
    let mut deleted = false;
    sharing_log::visit_object_records(db, &keys, domain.selector(), object_id, |_, payload| {
        if matches!(payload.body(), PayloadBody::PurgeObject { object_generation, .. }
            if *object_generation == object.object_generation)
        {
            deleted = true;
        }
        Ok(())
    })?;
    if deleted {
        return Ok(());
    }
    let item = candidate_in(db, &collection, object_id, true)?;
    publish_page_in(db, root, vault_id, collection, &[item], true)?;
    let membership = sync_membership::load(db)?.ok_or_else(|| {
        Error::new(
            ChurStatus::RecoveryRequired,
            "deletion source membership is absent",
        )
    })?;
    let (device, identity) =
        sync_keys::local_identity(db, root, &membership)?.ok_or_else(|| {
            Error::new(
                ChurStatus::RecoveryRequired,
                "deletion source identity is absent",
            )
        })?;
    let memberships = BTreeMap::from([(vault_id, membership.clone())]);
    let mut log = sharing_log::take_cached_log(
        db,
        collection,
        state.collection_epoch(),
        *domain.selector(),
        &keys,
        &memberships,
        &state,
    )?;
    log.author_with_keys(
        db,
        &keys,
        random::id()?,
        vault_id,
        device,
        domain.operation_key(),
        Nonce::random()?,
        &OperationPayload::new(
            collection,
            state.collection_epoch(),
            PayloadBody::PurgeObject {
                object_id: *object_id,
                object_generation: object.object_generation,
                authored_at_ms: now_ms,
            },
        )?,
        identity.signing_key(),
        &membership,
        &membership,
        &state,
    )?;
    sharing_log::store_cached_log(db, *domain.selector(), log)
}

fn same_candidate(left: &Candidate, right: &Candidate) -> bool {
    left.object_id == right.object_id
        && left.object_generation == right.object_generation
        && left.stream_id == right.stream_id
        && left.stream_revision == right.stream_revision
        && left.store_id == right.store_id
        && left.container_length == right.container_length
        && left.container_commitment == right.container_commitment
}

pub(crate) fn metadata_fields(db: &CatalogDb, object_id: &Id) -> Result<Vec<MetadataField>> {
    let metadata = store::active_metadata(db, object_id)?;
    let mut fields = Vec::new();
    if let Some(name) = metadata
        .original_filename
        .filter(|name| name.len() <= 4_096)
    {
        fields.push(MetadataField::new(
            MetadataFieldId::OriginalFilename,
            name.into_bytes(),
        )?);
    }
    fields.push(MetadataField::new(
        MetadataFieldId::MediaType,
        metadata.content_type.into_bytes(),
    )?);
    if let Some(time) = metadata.capture_time_ms {
        fields.push(MetadataField::new(
            MetadataFieldId::CaptureTime,
            time.to_be_bytes().to_vec(),
        )?);
    }
    if let Some(caption) = metadata.caption {
        fields.push(MetadataField::new(
            MetadataFieldId::Caption,
            caption.into_bytes(),
        )?);
    }
    Ok(fields)
}

fn current_envelope(
    db: &CatalogDb,
    root: &Key,
    source_vault_id: Id,
    collection_id: Id,
    epoch: u64,
    collection_key: &Key,
    object_id: &Id,
) -> Result<ObjectKeyEnvelope> {
    let envelope = ObjectKeyEnvelope::decode(&store::active_envelope(db, object_id)?)?;
    ensure!(
        envelope.vault_id() == &source_vault_id
            && envelope.collection_id() == &collection_id
            && envelope.object_id() == object_id
            && envelope.collection_epoch() <= epoch,
        CatalogCorrupt,
        "object envelope does not match source collection"
    );
    if envelope.collection_epoch() == epoch {
        return Ok(envelope);
    }
    let old_key = sync_keys::collection_key(
        db,
        root,
        source_vault_id,
        collection_id,
        envelope.collection_epoch(),
    )?;
    envelope.rewrap(
        &old_key,
        collection_key,
        collection_id,
        epoch,
        envelope
            .envelope_generation()
            .checked_add(1)
            .ok_or_else(|| {
                Error::new(
                    ChurStatus::ResourceLimitExceeded,
                    "object envelope generation overflowed",
                )
            })?,
        Nonce::random()?,
    )
}
