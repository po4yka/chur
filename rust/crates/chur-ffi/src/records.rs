use chur_catalog::query::{Cursor, ObjectProjection, ObjectQuery, Page, Scope, Sort};
use chur_core::{ChurStatus, Error, Id, Result, ensure, limits::catalog as limits};

pub const PAGE_HEADER_LEN: usize = 8 + 8 + 4 + 1 + limits::CURSOR_LEN;

const _: () = assert!(PAGE_HEADER_LEN == 63);

#[repr(C)]
pub struct ChurRuntimeConfigV1 {
    pub root_path: *const u8,
    pub root_path_length: u32,
}

#[repr(C)]
pub struct ChurUnlockRequestV1 {
    pub factor: u8,
    pub reserved: [u8; 3],
    pub secret: *const u8,
    pub secret_length: u32,
}

#[repr(C)]
pub struct ChurQueryV1 {
    pub scope: u8,
    pub sort: u8,
    pub kinds: u16,
    pub limit: u32,
    pub scope_id: [u8; 16],
    pub cursor_present: u8,
    pub cursor: [u8; limits::CURSOR_LEN],
    pub terms: *const u8,
    pub terms_length: u32,
}

#[repr(C)]
pub struct ChurCreateRequestV1 {
    pub password: *const u8,
    pub password_length: u32,
    pub memory_kib: u32,
    pub iterations: u32,
    pub parallelism: u32,
}

#[repr(C)]
pub struct ChurObjectRefV1 {
    pub object_id: [u8; 16],
}

#[repr(C)]
pub struct ChurImportRequestV2 {
    pub requested_object_id: *const u8,
    pub seekable: u8,
    pub known_length_present: u8,
    pub media_class: u8,
    pub reserved: u8,
    pub width: u32,
    pub height: u32,
    pub duration_ms: u64,
    pub known_length: u64,
    pub capture_time_ms: u64,
    pub capture_time_present: u8,
    pub reserved_two: [u8; 7],
    pub content_type: *const u8,
    pub content_type_length: u32,
    pub original_filename: *const u8,
    pub original_filename_length: u32,
}

#[repr(C)]
pub struct ChurScanRequestV1 {
    pub single_object: u8,
    pub reserved: [u8; 7],
    pub object_id: [u8; 16],
}

#[repr(C)]
pub struct ChurProgressV1 {
    pub kind: u32,
    pub stage: u32,
    pub processed: u64,
    pub total: u64,
    pub terminal: u8,
    pub reserved: [u8; 3],
    pub status: i32,
    pub object_id: [u8; 16],
}

#[repr(C)]
pub struct ChurContentInfoV1 {
    pub plaintext_size: u64,
    pub content_type: [u8; 64],
    pub media_kind: u16,
    pub byte_range_supported: u8,
    pub complete: u8,
    pub reserved: [u8; 4],
}

pub fn query_from(
    scope: u8,
    sort: u8,
    kinds: u16,
    limit: u32,
    scope_id: &[u8; 16],
    cursor: Option<&[u8]>,
    terms: Option<&[u8]>,
) -> Result<ObjectQuery> {
    let bytes = terms.unwrap_or(&[]);
    ensure!(
        bytes.len() <= limits::SEARCH_TERMS_MAX,
        ResourceLimitExceeded,
        "the search query exceeds its catalog bound"
    );
    let text = core::str::from_utf8(bytes)
        .map_err(|_| Error::new(ChurStatus::InvalidInput, "the search query is not UTF-8"))?;
    let terms = (!text.trim().is_empty()).then(|| text.to_owned());
    let scope = match scope {
        1 => Scope::Timeline,
        2 => Scope::Album(Id::from_slice(scope_id)?),
        3 => Scope::Favorites,
        4 => Scope::Tag(Id::from_slice(scope_id)?),
        5 => Scope::Search,
        6 => Scope::Quarantine,
        7 => Scope::Trash,
        _ => {
            return Err(Error::new(
                ChurStatus::InvalidInput,
                "the query names an unallocated scope",
            ));
        }
    };
    let sort = match sort {
        0 | 1 => Sort::CaptureDesc,
        2 => Sort::CaptureAsc,
        3 => Sort::ImportDesc,
        4 => Sort::AlbumManual,
        _ => {
            return Err(Error::new(
                ChurStatus::InvalidInput,
                "the query names an unallocated sort",
            ));
        }
    };
    let cursor = cursor.map(Cursor::decode).transpose()?;
    Ok(ObjectQuery {
        scope,
        terms,
        kinds,
        sort,
        cursor,
        limit,
    })
}

#[must_use]
pub fn page_length(objects: usize) -> usize {
    PAGE_HEADER_LEN + objects * limits::PROJECTION_LEN
}

pub fn encode_page(page: &Page, destination: &mut [u8]) -> Result<usize> {
    let length = page_length(page.objects.len());
    ensure!(
        destination.len() >= length,
        ResourceLimitExceeded,
        "the destination buffer is smaller than the page"
    );
    let count = u32::try_from(page.objects.len())
        .map_err(|_| Error::new(ChurStatus::InternalFailure, "the page count exceeds a u32"))?;
    destination[..8].copy_from_slice(&page.total_count.to_be_bytes());
    destination[8..16].copy_from_slice(&page.catalog_generation.to_be_bytes());
    destination[16..20].copy_from_slice(&count.to_be_bytes());
    match &page.next_cursor {
        Some(cursor) => {
            destination[20] = 1;
            destination[21..PAGE_HEADER_LEN].copy_from_slice(&cursor.encode());
        }
        None => {
            destination[20] = 0;
            destination[21..PAGE_HEADER_LEN].fill(0);
        }
    }
    let mut at = PAGE_HEADER_LEN;
    for object in &page.objects {
        destination[at..at + limits::PROJECTION_LEN].copy_from_slice(&object.encode());
        at += limits::PROJECTION_LEN;
    }
    Ok(length)
}

#[derive(Debug, Clone)]
pub struct DecodedPage {
    pub total_count: u64,
    pub catalog_generation: u64,
    pub next_cursor: Option<[u8; limits::CURSOR_LEN]>,
    pub objects: Vec<ObjectProjection>,
}

pub fn decode_page(bytes: &[u8]) -> Result<DecodedPage> {
    ensure!(
        bytes.len() >= PAGE_HEADER_LEN,
        InvalidInput,
        "the page is shorter than its header"
    );
    let mut eight = [0u8; 8];
    eight.copy_from_slice(&bytes[..8]);
    let total = u64::from_be_bytes(eight);
    eight.copy_from_slice(&bytes[8..16]);
    let generation = u64::from_be_bytes(eight);
    let mut four = [0u8; 4];
    four.copy_from_slice(&bytes[16..20]);
    let count = u32::from_be_bytes(four) as usize;
    let cursor = match bytes[20] {
        0 => None,
        1 => {
            let mut value = [0u8; limits::CURSOR_LEN];
            value.copy_from_slice(&bytes[21..PAGE_HEADER_LEN]);
            Some(value)
        }
        _ => {
            return Err(Error::new(
                ChurStatus::NonCanonicalEncoding,
                "the cursor presence byte is neither 0x00 nor 0x01",
            ));
        }
    };
    ensure!(
        bytes.len() >= page_length(count),
        InvalidInput,
        "the page is shorter than the rows it declares"
    );
    let mut objects = Vec::with_capacity(count);
    for index in 0..count {
        let at = PAGE_HEADER_LEN + index * limits::PROJECTION_LEN;
        objects.push(ObjectProjection::decode(
            &bytes[at..at + limits::PROJECTION_LEN],
        )?);
    }
    Ok(DecodedPage {
        total_count: total,
        catalog_generation: generation,
        next_cursor: cursor,
        objects,
    })
}

fn put_text(out: &mut Vec<u8>, text: &str) {
    let length = u16::try_from(text.len()).unwrap_or(u16::MAX);
    out.extend_from_slice(&length.to_be_bytes());
    out.extend_from_slice(&text.as_bytes()[..length as usize]);
}

#[must_use]
pub fn encode_slot_list(slots: Vec<(Id, chur_format::constants::SlotType, u64)>) -> Vec<u8> {
    let mut out = Vec::with_capacity(4 + slots.len() * 25);
    out.extend_from_slice(&u32::try_from(slots.len()).unwrap_or(u32::MAX).to_be_bytes());
    for (slot_id, slot_type, generation) in slots {
        out.extend_from_slice(slot_id.as_bytes());
        out.push(slot_type.value());
        out.extend_from_slice(&generation.to_be_bytes());
    }
    out
}

#[must_use]
pub fn encode_album_list(albums: &[chur_catalog::store::AlbumListing]) -> Vec<u8> {
    let mut out = Vec::new();
    out.extend_from_slice(
        &u32::try_from(albums.len())
            .unwrap_or(u32::MAX)
            .to_be_bytes(),
    );
    for entry in albums {
        out.extend_from_slice(entry.album.album_id.as_bytes());
        out.extend_from_slice(&entry.member_count.to_be_bytes());
        put_text(&mut out, &entry.album.name);
        out.extend_from_slice(&entry.parent_id.map_or([0u8; 16], |id| *id.as_bytes()));
        out.extend_from_slice(&entry.position.to_be_bytes());
    }
    out
}

#[must_use]
pub fn encode_tag_list(tags: &[chur_catalog::model::Tag]) -> Vec<u8> {
    let mut out = Vec::new();
    out.extend_from_slice(&u32::try_from(tags.len()).unwrap_or(u32::MAX).to_be_bytes());
    for tag in tags {
        out.extend_from_slice(tag.tag_id.as_bytes());
        put_text(&mut out, &tag.name);
    }
    out
}

#[must_use]
pub fn encode_object_metadata(
    object: &chur_catalog::model::Object,
    metadata: &chur_catalog::model::MetadataRevision,
    tags: &[chur_catalog::model::Tag],
) -> Vec<u8> {
    let mut out = Vec::new();
    out.extend_from_slice(&object.capture_time_ms.to_be_bytes());
    out.extend_from_slice(&object.import_time_ms.to_be_bytes());
    out.push(u8::from(object.capture_time_substituted));
    out.extend_from_slice(&object.width.to_be_bytes());
    out.extend_from_slice(&object.height.to_be_bytes());
    out.extend_from_slice(&object.duration_ms.to_be_bytes());
    out.extend_from_slice(&object.plaintext_size.to_be_bytes());
    put_text(&mut out, &metadata.content_type);
    put_text(
        &mut out,
        metadata.original_filename.as_deref().unwrap_or(""),
    );
    put_text(&mut out, metadata.caption.as_deref().unwrap_or(""));
    out.extend_from_slice(&u16::try_from(tags.len()).unwrap_or(u16::MAX).to_be_bytes());
    for tag in tags.iter().take(usize::from(u16::MAX)) {
        out.extend_from_slice(tag.tag_id.as_bytes());
        put_text(&mut out, &tag.name);
    }
    out
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DecodedAlbum {
    pub album_id: Id,
    pub member_count: u64,
    pub name: String,
    pub parent_id: Option<Id>,
    pub position: u64,
}

pub fn decode_album_list(bytes: &[u8]) -> Result<Vec<DecodedAlbum>> {
    let mut reader = RecordReader::new(bytes);
    let count = reader.u32()?;
    let mut albums = Vec::new();
    for _ in 0..count {
        let album_id = Id::from_slice(reader.take(16)?)?;
        let member_count = reader.u64()?;
        let name = reader.text()?;
        let parent_bytes = reader.take(16)?;
        let parent_id = if parent_bytes == [0u8; 16] {
            None
        } else {
            Some(Id::from_slice(parent_bytes)?)
        };
        albums.push(DecodedAlbum {
            album_id,
            member_count,
            name,
            parent_id,
            position: reader.u64()?,
        });
    }
    reader.finish()?;
    Ok(albums)
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DecodedMetadata {
    pub capture_time_ms: u64,
    pub import_time_ms: u64,
    pub capture_time_substituted: bool,
    pub width: u32,
    pub height: u32,
    pub duration_ms: u64,
    pub plaintext_size: u64,
    pub content_type: String,
    pub filename: String,
    pub caption: String,
    pub tags: Vec<(Id, String)>,
}

pub fn decode_object_metadata(bytes: &[u8]) -> Result<DecodedMetadata> {
    let mut reader = RecordReader::new(bytes);
    let record = DecodedMetadata {
        capture_time_ms: reader.u64()?,
        import_time_ms: reader.u64()?,
        capture_time_substituted: match reader.u8()? {
            0 => false,
            1 => true,
            _ => {
                return Err(Error::new(
                    ChurStatus::NonCanonicalEncoding,
                    "a boolean is neither 0x00 nor 0x01",
                ));
            }
        },
        width: reader.u32()?,
        height: reader.u32()?,
        duration_ms: reader.u64()?,
        plaintext_size: reader.u64()?,
        content_type: reader.text()?,
        filename: reader.text()?,
        caption: reader.text()?,
        tags: {
            let count = reader.u16()?;
            let mut tags = Vec::new();
            for _ in 0..count {
                let id = Id::from_slice(reader.take(16)?)?;
                tags.push((id, reader.text()?));
            }
            tags
        },
    };
    reader.finish()?;
    Ok(record)
}

struct RecordReader<'a> {
    bytes: &'a [u8],
    at: usize,
}

impl<'a> RecordReader<'a> {
    const fn new(bytes: &'a [u8]) -> Self {
        Self { bytes, at: 0 }
    }

    fn take(&mut self, length: usize) -> Result<&'a [u8]> {
        let end = self.at.checked_add(length).ok_or_else(short)?;
        let slice = self.bytes.get(self.at..end).ok_or_else(short)?;
        self.at = end;
        Ok(slice)
    }

    fn u8(&mut self) -> Result<u8> {
        Ok(self.take(1)?[0])
    }

    fn u16(&mut self) -> Result<u16> {
        let bytes = self.take(2)?;
        Ok(u16::from_be_bytes([bytes[0], bytes[1]]))
    }

    fn u32(&mut self) -> Result<u32> {
        let bytes = self.take(4)?;
        Ok(u32::from_be_bytes([bytes[0], bytes[1], bytes[2], bytes[3]]))
    }

    fn u64(&mut self) -> Result<u64> {
        let bytes = self.take(8)?;
        let mut value = [0u8; 8];
        value.copy_from_slice(bytes);
        Ok(u64::from_be_bytes(value))
    }

    fn text(&mut self) -> Result<String> {
        let length = usize::from(self.u16()?);
        let bytes = self.take(length)?;
        core::str::from_utf8(bytes).map(str::to_owned).map_err(|_| {
            Error::new(
                ChurStatus::NonCanonicalEncoding,
                "a record string is not UTF-8",
            )
        })
    }

    fn finish(&self) -> Result<()> {
        ensure!(
            self.at == self.bytes.len(),
            NonCanonicalEncoding,
            "the record carries trailing bytes"
        );
        Ok(())
    }
}

fn short() -> Error {
    Error::new(ChurStatus::InvalidInput, "the record ends inside a field")
}

pub const KEYSTORE_ALIAS_MAX: usize = 64;

pub const KEYSTORE_AAD_MAX: usize = 160;
const _: () = assert!(80 + chur_core::limits::slot::ALIAS_MAX as usize <= KEYSTORE_AAD_MAX);

pub const KEYSTORE_ENROLLMENT_MAX: usize = 4 + KEYSTORE_ALIAS_MAX + 4 + KEYSTORE_AAD_MAX + 32;

pub const KEYSTORE_MATERIAL_ENTRY_MAX: usize =
    4 + KEYSTORE_ALIAS_MAX + 4 + KEYSTORE_AAD_MAX + 12 + 48;
