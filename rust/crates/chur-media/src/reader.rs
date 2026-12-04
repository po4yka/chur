use chur_catalog::store;
use chur_catalog::vault::Session;
use chur_core::{Id, Result, bail, ensure, limits::media as media_bounds};
use chur_format::constants::{IntegritySummary, ObjectState, StreamKind};
use chur_format::container::{ReadAt, StreamIdentity, StreamReader};
use zeroize::Zeroizing;

use crate::keys;
use crate::store::ContainerFile;

impl ReadAt for ContainerFile {
    fn length(&self) -> u64 {
        ContainerFile::length(self)
    }

    fn read_at(&mut self, offset: u64, buffer: &mut [u8]) -> Result<()> {
        let bytes = ContainerFile::read_at(self, offset, buffer.len())?;
        buffer.copy_from_slice(&bytes);
        Ok(())
    }
}

#[derive(Debug, Clone)]
pub struct ContentInfo {
    pub plaintext_size: u64,
    pub content_type: String,
    pub media_kind: u16,
    pub byte_range_supported: bool,
    pub complete: bool,
}

pub struct ObjectReader {
    inner: StreamReader<ContainerFile>,
    content_type: String,
    media_kind: u16,
    cached_index: Option<u64>,
    cached_chunk: Zeroizing<Vec<u8>>,
}

pub fn open(session: &Session, object_id: &Id, stream_kind: StreamKind) -> Result<ObjectReader> {
    let object = store::object(session.catalog_ref()?, object_id)?;
    ensure!(
        matches!(object.state, ObjectState::Active | ObjectState::Trashed),
        NotFound,
        "the object is not listable"
    );
    let streams = store::streams(session.catalog_ref()?, object_id)?;
    let Some(stream) = streams
        .iter()
        .filter(|candidate| candidate.stream_kind == stream_kind)
        .max_by_key(|candidate| candidate.stream_revision)
    else {
        bail!(NotFound, "the object carries no stream of that kind");
    };
    let metadata = store::active_metadata(session.catalog_ref()?, object_id)?;
    let object_key = keys::object_key(session, object_id)?;
    let store_id = session.object_store_id();
    let file = ContainerFile::open(session.root_dir(), &store_id, &stream.container_path_id)?;
    let identity = StreamIdentity {
        object_id: *object_id,
        stream_id: stream.stream_id,
        stream_kind: stream.stream_kind,
        stream_revision: stream.stream_revision,
    };
    let inner = StreamReader::open(file, &object_key, &identity)?;
    Ok(ObjectReader {
        inner,
        content_type: match stream_kind {
            StreamKind::CompatibleVideo => "video/mp4".to_owned(),
            StreamKind::VideoStoryboard => "image/jpeg".to_owned(),
            _ => metadata.content_type,
        },
        media_kind: u16::from(match stream_kind {
            StreamKind::CompatibleVideo => chur_format::constants::MediaClass::Video.value(),
            StreamKind::VideoStoryboard => chur_format::constants::MediaClass::Image.value(),
            _ => object.media_kind.value(),
        }),
        cached_index: None,
        cached_chunk: Zeroizing::new(Vec::new()),
    })
}

impl ObjectReader {
    pub fn dimensions(&self) -> (u32, u32) {
        let p = self.inner.manifest().media_properties();
        (p.pixel_width(), p.pixel_height())
    }

    #[must_use]
    pub const fn size(&self) -> u64 {
        self.inner.size()
    }

    #[must_use]
    pub const fn chunk_size(&self) -> u32 {
        self.inner.manifest().chunk_size()
    }

    pub fn content_info(&self) -> Result<ContentInfo> {
        ensure!(
            self.content_type.len() <= media_bounds::CONTENT_TYPE_MAX,
            ResourceLimitExceeded,
            "the content type exceeds the §6.1 bound"
        );
        Ok(ContentInfo {
            plaintext_size: self.inner.size(),
            content_type: self.content_type.clone(),
            media_kind: self.media_kind,
            byte_range_supported: true,
            complete: true,
        })
    }

    pub fn read_at(&mut self, offset: u64, destination: &mut [u8]) -> Result<usize> {
        let size = self.inner.size();
        if offset > size {
            bail!(
                InvalidInput,
                "the offset is past the authenticated plaintext"
            );
        }
        if destination.is_empty() || offset == size {
            return Ok(0);
        }
        let chunk_size = u64::from(self.inner.manifest().chunk_size());
        let index = offset / chunk_size;
        let within = usize::try_from(offset % chunk_size)
            .map_err(|_| chur_core::err!(InternalFailure, "a chunk offset exceeds a usize"))?;
        self.load(index)?;
        let available = self.cached_chunk.len().saturating_sub(within);
        let copied = available.min(destination.len());
        destination[..copied].copy_from_slice(&self.cached_chunk[within..within + copied]);
        Ok(copied)
    }

    pub fn read_range(&mut self, offset: u64, length: u64) -> Result<Zeroizing<Vec<u8>>> {
        self.inner.read_range(offset, length)
    }

    pub fn verify_complete(&mut self) -> Result<IntegritySummary> {
        self.verify_complete_with(&|| false)
    }

    pub fn verify_complete_with(
        &mut self,
        cancelled: &dyn Fn() -> bool,
    ) -> Result<IntegritySummary> {
        let verified = self.inner.verify_complete_with(cancelled)?;
        ensure!(
            verified == self.inner.size(),
            ObjectCorrupt,
            "the container authenticates to a different length than its final commit"
        );
        Ok(IntegritySummary::CompleteVerified)
    }

    fn load(&mut self, index: u64) -> Result<()> {
        if self.cached_index == Some(index) {
            return Ok(());
        }
        self.cached_chunk = self.inner.read_chunk(index)?;
        self.cached_index = Some(index);
        Ok(())
    }
}
