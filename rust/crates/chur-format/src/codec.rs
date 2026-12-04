use chur_core::status::ChurStatus;
use chur_core::{Error, Id, Result};

pub struct Reader<'a> {
    bytes: &'a [u8],
    position: usize,
    truncation: ChurStatus,
}

impl<'a> Reader<'a> {
    #[must_use]
    pub const fn new(bytes: &'a [u8], truncation: ChurStatus) -> Self {
        Self {
            bytes,
            position: 0,
            truncation,
        }
    }

    fn short(&self) -> Error {
        Error::new(
            self.truncation,
            "encoded record ended before a declared field",
        )
    }

    #[must_use]
    pub const fn position(&self) -> usize {
        self.position
    }

    #[must_use]
    pub const fn remaining(&self) -> usize {
        self.bytes.len() - self.position
    }

    #[must_use]
    pub const fn is_empty(&self) -> bool {
        self.remaining() == 0
    }

    pub fn slice(&mut self, length: usize) -> Result<&'a [u8]> {
        let end = self
            .position
            .checked_add(length)
            .ok_or_else(|| self.short())?;
        if end > self.bytes.len() {
            return Err(self.short());
        }
        let value = &self.bytes[self.position..end];
        self.position = end;
        Ok(value)
    }

    pub fn fixed<const N: usize>(&mut self) -> Result<[u8; N]> {
        let slice = self.slice(N)?;
        let mut value = [0u8; N];
        value.copy_from_slice(slice);
        Ok(value)
    }

    pub fn u8(&mut self) -> Result<u8> {
        Ok(self.fixed::<1>()?[0])
    }

    pub fn u16(&mut self) -> Result<u16> {
        Ok(u16::from_be_bytes(self.fixed::<2>()?))
    }

    pub fn u32(&mut self) -> Result<u32> {
        Ok(u32::from_be_bytes(self.fixed::<4>()?))
    }

    pub fn u64(&mut self) -> Result<u64> {
        Ok(u64::from_be_bytes(self.fixed::<8>()?))
    }

    pub fn bool(&mut self) -> Result<bool> {
        match self.u8()? {
            0x00 => Ok(false),
            0x01 => Ok(true),
            _ => Err(Error::new(
                ChurStatus::NonCanonicalEncoding,
                "boolean byte is neither 0x00 nor 0x01",
            )),
        }
    }

    pub fn presence(&mut self) -> Result<bool> {
        match self.u8()? {
            0x00 => Ok(false),
            0x01 => Ok(true),
            _ => Err(Error::new(
                ChurStatus::NonCanonicalEncoding,
                "optional presence byte is neither 0x00 nor 0x01",
            )),
        }
    }

    pub fn id(&mut self) -> Result<Id> {
        Id::from_slice(self.slice(chur_core::limits::ID_LEN)?)
    }

    pub fn variable(&mut self, maximum: u32) -> Result<&'a [u8]> {
        let declared = self.u32()?;
        if declared > maximum {
            return Err(Error::new(
                ChurStatus::ResourceLimitExceeded,
                "declared element length exceeds the parser limit",
            ));
        }
        let length = usize::try_from(declared).map_err(|_| self.short())?;
        self.slice(length)
    }

    pub fn string(&mut self, maximum: u32) -> Result<&'a str> {
        let bytes = self.variable(maximum)?;
        core::str::from_utf8(bytes).map_err(|_| {
            Error::new(
                ChurStatus::NonCanonicalEncoding,
                "string element is not valid UTF-8",
            )
        })
    }

    pub fn finish(self) -> Result<()> {
        if self.remaining() == 0 {
            return Ok(());
        }
        Err(Error::new(
            ChurStatus::NonCanonicalEncoding,
            "encoded record carries trailing bytes",
        ))
    }

    pub fn constant<const N: usize>(
        &mut self,
        expected: &[u8; N],
        mismatch: ChurStatus,
        context: &'static str,
    ) -> Result<()> {
        let found = self.fixed::<N>()?;
        if &found == expected {
            return Ok(());
        }
        Err(Error::new(mismatch, context))
    }
}

#[derive(Debug, Default, Clone)]
pub struct Writer {
    bytes: Vec<u8>,
}

impl Writer {
    #[must_use]
    pub const fn new() -> Self {
        Self { bytes: Vec::new() }
    }

    #[must_use]
    pub fn with_capacity(capacity: usize) -> Self {
        Self {
            bytes: Vec::with_capacity(capacity),
        }
    }

    pub fn fixed(&mut self, value: &[u8]) -> &mut Self {
        self.bytes.extend_from_slice(value);
        self
    }

    pub fn u8(&mut self, value: u8) -> &mut Self {
        self.bytes.push(value);
        self
    }

    pub fn u16(&mut self, value: u16) -> &mut Self {
        self.fixed(&value.to_be_bytes())
    }

    pub fn u32(&mut self, value: u32) -> &mut Self {
        self.fixed(&value.to_be_bytes())
    }

    pub fn u64(&mut self, value: u64) -> &mut Self {
        self.fixed(&value.to_be_bytes())
    }

    pub fn bool(&mut self, value: bool) -> &mut Self {
        self.u8(u8::from(value))
    }

    pub fn presence(&mut self, present: bool) -> &mut Self {
        self.u8(u8::from(present))
    }

    pub fn id(&mut self, value: &Id) -> &mut Self {
        self.fixed(value.as_bytes())
    }

    pub fn variable(&mut self, value: &[u8]) -> Result<&mut Self> {
        let length = u32::try_from(value.len()).map_err(|_| {
            Error::new(
                ChurStatus::ResourceLimitExceeded,
                "variable element exceeds the u32 length prefix",
            )
        })?;
        Ok(self.u32(length).fixed(value))
    }

    pub fn string(&mut self, value: &str) -> Result<&mut Self> {
        self.variable(value.as_bytes())
    }

    #[must_use]
    pub fn as_slice(&self) -> &[u8] {
        &self.bytes
    }

    #[must_use]
    pub fn len(&self) -> usize {
        self.bytes.len()
    }

    #[must_use]
    pub fn is_empty(&self) -> bool {
        self.bytes.is_empty()
    }

    #[must_use]
    pub fn finish(self) -> Vec<u8> {
        self.bytes
    }
}

#[cfg(test)]
mod tests {
    #![allow(clippy::unwrap_used, clippy::panic, clippy::expect_used)]

    use super::*;

    const TRUNCATION: ChurStatus = ChurStatus::ObjectCorrupt;

    #[test]
    fn integers_are_big_endian() {
        let mut writer = Writer::new();
        writer
            .u16(0x0102)
            .u32(0x0304_0506)
            .u64(0x0708_090a_0b0c_0d0e);
        assert_eq!(
            writer.as_slice(),
            &[1, 2, 3, 4, 5, 6, 7, 8, 9, 0x0a, 0x0b, 0x0c, 0x0d, 0x0e]
        );
        let encoded = writer.finish();
        let mut reader = Reader::new(&encoded, TRUNCATION);
        assert_eq!(reader.u16().unwrap(), 0x0102);
        assert_eq!(reader.u32().unwrap(), 0x0304_0506);
        assert_eq!(reader.u64().unwrap(), 0x0708_090a_0b0c_0d0e);
        reader.finish().unwrap();
    }

    #[test]
    fn every_boundary_value_round_trips() {
        let mut writer = Writer::new();
        writer
            .u8(0)
            .u8(u8::MAX)
            .u16(0)
            .u16(u16::MAX)
            .u32(0)
            .u32(u32::MAX)
            .u64(0)
            .u64(u64::MAX);
        let encoded = writer.finish();
        let mut reader = Reader::new(&encoded, TRUNCATION);
        assert_eq!(reader.u8().unwrap(), 0);
        assert_eq!(reader.u8().unwrap(), u8::MAX);
        assert_eq!(reader.u16().unwrap(), 0);
        assert_eq!(reader.u16().unwrap(), u16::MAX);
        assert_eq!(reader.u32().unwrap(), 0);
        assert_eq!(reader.u32().unwrap(), u32::MAX);
        assert_eq!(reader.u64().unwrap(), 0);
        assert_eq!(reader.u64().unwrap(), u64::MAX);
        reader.finish().unwrap();
    }

    #[test]
    fn a_boolean_other_than_zero_or_one_is_non_canonical() {
        for byte in 2..=255u8 {
            let bytes = [byte];
            let mut reader = Reader::new(&bytes, TRUNCATION);
            assert_eq!(
                reader.bool().unwrap_err().status(),
                ChurStatus::NonCanonicalEncoding
            );
            let mut reader = Reader::new(&bytes, TRUNCATION);
            assert_eq!(
                reader.presence().unwrap_err().status(),
                ChurStatus::NonCanonicalEncoding
            );
        }
    }

    #[test]
    fn truncation_at_every_boundary_uses_the_owning_status() {
        let mut writer = Writer::new();
        writer.u64(1).u32(2).u16(3).u8(4);
        let encoded = writer.finish();
        for cut in 0..encoded.len() {
            let mut reader = Reader::new(&encoded[..cut], TRUNCATION);
            let outcome = (|| {
                reader.u64()?;
                reader.u32()?;
                reader.u16()?;
                reader.u8()
            })();
            assert_eq!(outcome.unwrap_err().status(), TRUNCATION, "cut at {cut}");
        }
    }

    #[test]
    fn trailing_bytes_are_rejected() {
        let bytes = [0u8; 3];
        let mut reader = Reader::new(&bytes, TRUNCATION);
        reader.u16().unwrap();
        assert_eq!(
            reader.finish().unwrap_err().status(),
            ChurStatus::NonCanonicalEncoding
        );
    }

    #[test]
    fn a_declared_length_over_the_limit_allocates_nothing() {
        let mut writer = Writer::new();
        writer.u32(4_000_000_000).fixed(&[0u8; 4]);
        let encoded = writer.finish();
        let mut reader = Reader::new(&encoded, TRUNCATION);
        assert_eq!(
            reader.variable(64).unwrap_err().status(),
            ChurStatus::ResourceLimitExceeded
        );
    }

    #[test]
    fn a_declared_length_over_the_remaining_input_is_truncation() {
        let mut writer = Writer::new();
        writer.u32(64).fixed(&[0u8; 4]);
        let encoded = writer.finish();
        let mut reader = Reader::new(&encoded, TRUNCATION);
        assert_eq!(reader.variable(64).unwrap_err().status(), TRUNCATION);
    }

    #[test]
    fn an_empty_variable_element_round_trips() {
        let mut writer = Writer::new();
        writer.variable(b"").unwrap();
        let encoded = writer.finish();
        assert_eq!(encoded, vec![0, 0, 0, 0]);
        let mut reader = Reader::new(&encoded, TRUNCATION);
        assert_eq!(reader.variable(16).unwrap(), b"");
        reader.finish().unwrap();
    }

    #[test]
    fn invalid_utf8_is_rejected() {
        let mut writer = Writer::new();
        writer.variable(&[0xff, 0xfe]).unwrap();
        let encoded = writer.finish();
        let mut reader = Reader::new(&encoded, TRUNCATION);
        assert_eq!(
            reader.string(16).unwrap_err().status(),
            ChurStatus::NonCanonicalEncoding
        );
    }

    #[test]
    fn the_reserved_identifier_is_rejected_on_read() {
        let bytes = [0u8; 16];
        let mut reader = Reader::new(&bytes, TRUNCATION);
        assert_eq!(reader.id().unwrap_err().status(), ChurStatus::InvalidInput);
    }

    #[test]
    fn a_constant_mismatch_reports_the_status_the_caller_chose() {
        let bytes = *b"CHURXXX1";
        let mut reader = Reader::new(&bytes, TRUNCATION);
        let error = reader
            .constant(b"CHUROBJ1", ChurStatus::ObjectCorrupt, "wrong magic")
            .unwrap_err();
        assert_eq!(error.status(), ChurStatus::ObjectCorrupt);
    }
}
