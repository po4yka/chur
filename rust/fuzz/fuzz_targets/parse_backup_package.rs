#![no_main]

use libfuzzer_sys::fuzz_target;

use chur_core::ChurStatus;
use chur_format::backup::{
    BackupManifest, FinalBackupCommit, PublicPreamble, RecordHeader, StreamInventoryEntry,
    framing_of,
};

fuzz_target!(|data: &[u8]| {
    if data.len() > 65_536 {
        return;
    }
    if let Err(error) = framing_of(data) {
        assert_eq!(error.status(), ChurStatus::VaultCorrupt);
    }
    if let Err(error) = PublicPreamble::decode(data) {
        assert!(matches!(
            error.status(),
            ChurStatus::VaultCorrupt
                | ChurStatus::UnsupportedVersion
                | ChurStatus::UnsupportedSuite
                | ChurStatus::ResourceLimitExceeded
        ));
    }
    if let Err(error) = RecordHeader::decode(data) {
        assert_eq!(error.status(), ChurStatus::VaultCorrupt);
    }
    if let Err(error) = StreamInventoryEntry::decode(data) {
        assert_eq!(error.status(), ChurStatus::VaultCorrupt);
    }
    let _ = BackupManifest::decode(data);
    let _ = FinalBackupCommit::decode(data, 0x0001);
    let _ = FinalBackupCommit::decode(data, 0x0002);
});
