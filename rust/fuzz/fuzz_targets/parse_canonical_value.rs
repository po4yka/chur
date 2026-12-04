#![no_main]

use libfuzzer_sys::fuzz_target;

use chur_core::status::ChurStatus;
use chur_format::codec::Reader;

fuzz_target!(|data: &[u8]| {
    if data.len() > 4096 {
        return;
    }

    let mut reader = Reader::new(data, ChurStatus::ObjectCorrupt);
    while !reader.is_empty() {
        let before = reader.position();
        match reader.u8() {
            Ok(selector) => match selector % 8 {
                0 => drop(reader.u16()),
                1 => drop(reader.u32()),
                2 => drop(reader.u64()),
                3 => {
                    if let Ok(value) = reader.bool() {
                        assert!(value || !value);
                    }
                }
                4 => drop(reader.presence()),
                5 => drop(reader.id()),
                6 => drop(reader.variable(256)),
                _ => drop(reader.string(256)),
            },
            Err(_) => break,
        }
        assert!(reader.position() > before);
    }
});
