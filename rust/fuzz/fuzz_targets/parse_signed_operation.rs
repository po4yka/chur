#![no_main]

use libfuzzer_sys::fuzz_target;

use chur_sync_protocol::operation::Operation;

fuzz_target!(|data: &[u8]| {
    if data.len() > 65_536 {
        return;
    }
    let _ = Operation::decode(data);
});
