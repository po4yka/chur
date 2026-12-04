use std::path::Path;

use chur_catalog::paths::VaultRoot;
use chur_catalog::vault::Session;
use chur_core::Result;
use chur_media::backup;
use chur_media::progress::Uninterrupted;

use crate::vault::now_ms;

pub fn create(session: &mut Session, destination: &Path) -> Result<()> {
    let summary = crate::output::write_new(destination, |file| {
        backup::create(session, file, now_ms(), &mut Uninterrupted)
    })?;

    println!(
        "backup {} of vault {}",
        summary.backup_id.to_hex(),
        summary.vault_id.to_hex()
    );
    println!(
        "{} record(s), {} stream(s), {} portable slot(s), {} byte(s)",
        summary.record_count, summary.stream_count, summary.slot_count, summary.package_length
    );
    Ok(())
}

pub fn restore(root: &Path, package: &Path, password: &[u8]) -> Result<()> {
    let directory = VaultRoot::new(root.to_path_buf());
    let mut file = std::fs::File::open(package)
        .map_err(|_| chur_core::err!(NotFound, "the package could not be opened"))?;
    let summary = backup::restore(&directory, &mut file, password, &mut Uninterrupted)?;
    println!(
        "restored vault {} from backup {}",
        summary.vault_id.to_hex(),
        summary.backup_id.to_hex()
    );
    println!(
        "{} stream(s), created at {} ms",
        summary.stream_count, summary.created_time_ms
    );
    Ok(())
}

pub fn inspect(package: &Path) -> Result<()> {
    use std::io::Read as _;

    let mut file = std::fs::File::open(package)
        .map_err(|_| chur_core::err!(NotFound, "the package could not be opened"))?;
    let mut head = vec![0u8; chur_format::backup::PREAMBLE_LEN];
    file.read_exact(&mut head)
        .map_err(|_| chur_core::err!(VaultCorrupt, "the file is shorter than a preamble"))?;

    match chur_format::backup::framing_of(&head)? {
        chur_format::backup::Framing::Native => {}
        chur_format::backup::Framing::AgeBinary | chur_format::backup::Framing::AgeArmored => {
            println!("age-wrapped package; unwrap it with the age tool first");
            return Ok(());
        }
    }
    let preamble = chur_format::backup::PublicPreamble::decode(&head)?;
    let length = std::fs::metadata(package)
        .map(|metadata| metadata.len())
        .map_err(|_| chur_core::err!(IoFailure, "the package length could not be read"))?;
    println!("Chur backup package v{}", preamble.backup_version());
    println!("records        {}", preamble.record_count());
    println!("length         {length}");
    println!("everything else is sealed and needs a credential");
    Ok(())
}
