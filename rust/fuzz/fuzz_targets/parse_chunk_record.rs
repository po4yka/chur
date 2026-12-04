#![no_main]

use libfuzzer_sys::fuzz_target;

use chur_format::container::Layout;

fuzz_target!(|data: &[u8]| {
    if data.len() > 65_536 {
        return;
    }
    if let Ok(layout) = Layout::parse(data) {
        assert!(layout.chunk_count() <= 1_048_576);
        assert!(layout.first_chunk_offset() <= data.len() as u64);
        assert!(layout.ordered_chunk_commitment(data).is_ok());
    }
});
