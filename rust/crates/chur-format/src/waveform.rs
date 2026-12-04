use chur_core::{Result, ensure, limits::media as bounds};

pub const WAVEFORM_VERSION_V1: u8 = 0x01;

pub const HEAD_LEN: usize = 8;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Waveform {
    duration_ms: u32,
    peaks: Vec<u8>,
}

impl Waveform {
    pub fn new(duration_ms: u32, peaks: Vec<u8>) -> Result<Self> {
        ensure!(
            !peaks.is_empty(),
            InvalidInput,
            "a waveform carries at least one bucket"
        );
        ensure!(
            peaks.len() <= bounds::WAVEFORM_BUCKETS_MAX,
            ResourceLimitExceeded,
            "the waveform exceeds the §12 bucket bound"
        );
        ensure!(
            u64::from(duration_ms) <= bounds::DURATION_MS_MAX,
            ResourceLimitExceeded,
            "the waveform claims a duration above the §12 four-hour bound"
        );
        Ok(Self { duration_ms, peaks })
    }

    #[must_use]
    pub const fn duration_ms(&self) -> u32 {
        self.duration_ms
    }

    #[must_use]
    pub fn peaks(&self) -> &[u8] {
        &self.peaks
    }

    #[must_use]
    pub fn encode(&self) -> Vec<u8> {
        let mut out = Vec::with_capacity(HEAD_LEN + self.peaks.len());
        out.push(WAVEFORM_VERSION_V1);
        out.push(0x00);
        #[expect(
            clippy::cast_possible_truncation,
            reason = "new() bounds the length at WAVEFORM_BUCKETS_MAX, which is below u16::MAX"
        )]
        out.extend_from_slice(&(self.peaks.len() as u16).to_be_bytes());
        out.extend_from_slice(&self.duration_ms.to_be_bytes());
        out.extend_from_slice(&self.peaks);
        out
    }

    pub fn decode(bytes: &[u8]) -> Result<Self> {
        ensure!(
            bytes.len() >= HEAD_LEN,
            NonCanonicalEncoding,
            "the waveform record is shorter than its head"
        );
        ensure!(
            bytes[0] == WAVEFORM_VERSION_V1,
            UnsupportedVersion,
            "the waveform record carries an unsupported version"
        );
        ensure!(
            bytes[1] == 0x00,
            NonCanonicalEncoding,
            "the waveform reserved byte is not zero"
        );
        let count = usize::from(u16::from_be_bytes([bytes[2], bytes[3]]));
        let duration_ms = u32::from_be_bytes([bytes[4], bytes[5], bytes[6], bytes[7]]);
        ensure!(
            bytes.len() == HEAD_LEN + count,
            NonCanonicalEncoding,
            "the waveform length contradicts its bucket count"
        );
        Self::new(duration_ms, bytes[HEAD_LEN..].to_vec())
    }
}

#[cfg(test)]
mod tests {
    #![allow(clippy::unwrap_used, clippy::expect_used, clippy::panic)]

    use super::*;
    use chur_core::ChurStatus;

    fn status<T>(outcome: Result<T>) -> ChurStatus {
        let Err(error) = outcome else {
            panic!("the decoder accepted a record it must refuse");
        };
        error.status()
    }

    #[test]
    fn a_waveform_round_trips_through_its_canonical_bytes() {
        let waveform = Waveform::new(90_000, vec![0, 17, 200, 255, 3]).expect("build");
        let bytes = waveform.encode();
        assert_eq!(bytes.len(), HEAD_LEN + 5);
        assert_eq!(Waveform::decode(&bytes).expect("decode"), waveform);
    }

    #[test]
    fn every_fixed_field_is_checked_rather_than_ignored() {
        let bytes = Waveform::new(1_000, vec![9; 4]).expect("build").encode();

        let mut version = bytes.clone();
        version[0] = 0x02;
        assert_eq!(
            status(Waveform::decode(&version)),
            ChurStatus::UnsupportedVersion
        );

        let mut reserved = bytes.clone();
        reserved[1] = 0x01;
        assert_eq!(
            status(Waveform::decode(&reserved)),
            ChurStatus::NonCanonicalEncoding
        );

        let mut trailing = bytes.clone();
        trailing.push(0);
        assert_eq!(
            status(Waveform::decode(&trailing)),
            ChurStatus::NonCanonicalEncoding
        );

        let short = &bytes[..bytes.len() - 1];
        assert_eq!(
            status(Waveform::decode(short)),
            ChurStatus::NonCanonicalEncoding
        );
    }

    #[test]
    fn the_bucket_and_duration_bounds_are_enforced_at_both_ends() {
        assert_eq!(
            status(Waveform::new(0, Vec::new())),
            ChurStatus::InvalidInput
        );
        assert_eq!(
            status(Waveform::new(0, vec![0; bounds::WAVEFORM_BUCKETS_MAX + 1])),
            ChurStatus::ResourceLimitExceeded
        );
        assert_eq!(
            status(Waveform::new(14_400_001, vec![0; 8])),
            ChurStatus::ResourceLimitExceeded
        );
        assert!(Waveform::new(14_400_000, vec![0; bounds::WAVEFORM_BUCKETS_MAX]).is_ok());
    }

    #[test]
    fn the_encoded_length_never_exceeds_the_record_bound() {
        let largest = Waveform::new(14_400_000, vec![255; bounds::WAVEFORM_BUCKETS_MAX])
            .expect("build")
            .encode();
        assert_eq!(largest.len(), bounds::WAVEFORM_BYTES_MAX);
    }
}
