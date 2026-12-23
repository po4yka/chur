#![no_main]

use libfuzzer_sys::fuzz_target;

use chur_sync_protocol::{
    checkpoint::Checkpoint,
    collection_membership::CollectionMembershipRecord,
    collection_operation::CollectionOperation,
    device_pairing::{PairingApproval, PairingRequest},
    membership::{EnrollmentRecord, RevocationRecord},
    object_grant::{ObjectKeyGrant, ObjectPrekey},
    payload::OperationPayload,
};

macro_rules! canonical {
    ($record:ty, $bytes:expr) => {
        if let Ok(record) = <$record>::decode($bytes) {
            assert_eq!(record.encode(), $bytes);
        }
    };
}

fuzz_target!(|data: &[u8]| {
    let Some((kind, bytes)) = data.split_first() else {
        return;
    };
    if bytes.len() > 65_536 {
        return;
    }
    match kind % 10 {
        0 => canonical!(Checkpoint, bytes),
        1 => canonical!(ObjectPrekey, bytes),
        2 => canonical!(ObjectKeyGrant, bytes),
        3 => canonical!(PairingRequest, bytes),
        4 => {
            if let Ok(record) = PairingApproval::decode(bytes) {
                assert!(record.encode().is_ok_and(|encoded| encoded == bytes));
            }
        }
        5 => canonical!(CollectionMembershipRecord, bytes),
        6 => canonical!(CollectionOperation, bytes),
        7 => canonical!(EnrollmentRecord, bytes),
        8 => canonical!(RevocationRecord, bytes),
        _ => canonical!(OperationPayload, bytes),
    }
});
