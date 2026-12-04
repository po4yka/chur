#![no_main]

use libfuzzer_sys::fuzz_target;

use chur_format::waveform::Waveform;

fuzz_target!(|data: &[u8]| {
    if data.len() > 4096 {
        return;
    }
    if let Ok(waveform) = Waveform::decode(data) {
        assert_eq!(waveform.encode(), data);
    }
});
