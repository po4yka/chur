#![no_main]

use libfuzzer_sys::fuzz_target;

use chur_core::ChurStatus;
use chur_format::container::PublicPreamble;

fuzz_target!(|data: &[u8]| {
    if data.len() > 64 {
        return;
    }
    if let Ok(preamble) = PublicPreamble::decode(data) {
        assert_eq!(preamble.encode(), data);
        let length = preamble.manifest_record_length();
        assert!((40..=65_536).contains(&length));
    } else if data.len() == PublicPreamble::LEN {
        let status = PublicPreamble::decode(data)
            .err()
            .map(|error| error.status())
            .unwrap_or(ChurStatus::InternalFailure);
        assert!(matches!(
            status,
            ChurStatus::ObjectCorrupt
                | ChurStatus::UnsupportedVersion
                | ChurStatus::UnsupportedSuite
        ));
    }
    if data.len() > PublicPreamble::LEN {
        assert!(
            PublicPreamble::decode(data).is_err(),
            "a {len}-byte input whose first {preamble} bytes are a preamble was accepted",
            len = data.len(),
            preamble = PublicPreamble::LEN,
        );
    }
});
