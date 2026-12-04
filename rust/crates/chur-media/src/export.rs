use std::io::Write;

use chur_catalog::vault::Session;
use chur_core::{Id, Result};
use chur_format::constants::StreamKind;

use crate::progress::{self, Progress};
use crate::reader;

pub fn export_stream(
    session: &Session,
    object_id: &Id,
    stream_kind: StreamKind,
    destination: &mut impl Write,
    progress: &mut impl Progress,
) -> Result<u64> {
    let mut source = reader::open(session, object_id, stream_kind)?;
    let size = source.size();
    let step = u64::from(source.chunk_size());
    let mut offset = 0u64;
    while offset < size {
        if progress.cancelled() {
            return Err(progress::cancelled("the export was cancelled"));
        }
        let take = step.min(size - offset);
        let plaintext = source.read_range(offset, take)?;
        destination
            .write_all(&plaintext)
            .map_err(|_| chur_core::err!(IoFailure, "the export destination rejected a write"))?;
        offset += take;
        progress.advance(offset);
    }
    destination
        .flush()
        .map_err(|_| chur_core::err!(IoFailure, "the export destination could not be flushed"))?;
    Ok(size)
}

pub fn clear_scratch(session: &Session) -> Result<usize> {
    let directory = session.root_dir().scratch(&session.object_store_id());
    let listing = match std::fs::read_dir(&directory) {
        Ok(listing) => listing,
        Err(error) if error.kind() == std::io::ErrorKind::NotFound => return Ok(0),
        Err(_) => {
            return Err(chur_core::err!(
                IoFailure,
                "the scratch directory could not be read"
            ));
        }
    };
    let mut removed = 0;
    for entry in listing {
        let entry =
            entry.map_err(|_| chur_core::err!(IoFailure, "a scratch entry could not be read"))?;
        std::fs::remove_file(entry.path())
            .map_err(|_| chur_core::err!(IoFailure, "a scratch entry could not be deleted"))?;
        removed += 1;
    }
    Ok(removed)
}
