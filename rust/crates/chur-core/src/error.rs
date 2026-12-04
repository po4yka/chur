use core::fmt;

use crate::status::{ChurStatus, Retry};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub struct Error {
    status: ChurStatus,
    context: &'static str,
}

impl Error {
    #[must_use]
    pub const fn new(status: ChurStatus, context: &'static str) -> Self {
        Self { status, context }
    }

    #[must_use]
    pub const fn status(&self) -> ChurStatus {
        self.status
    }

    #[must_use]
    pub const fn context(&self) -> &'static str {
        self.context
    }

    #[must_use]
    pub const fn retry(&self) -> Retry {
        self.status.retry()
    }

    #[must_use]
    pub const fn as_i32(&self) -> i32 {
        self.status.as_i32()
    }
}

impl fmt::Display for Error {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "{}: {}", self.status.name(), self.context)
    }
}

impl core::error::Error for Error {}

pub type Result<T> = core::result::Result<T, Error>;

#[macro_export]
macro_rules! err {
    ($status:ident, $context:literal) => {
        $crate::Error::new($crate::ChurStatus::$status, $context)
    };
}

#[macro_export]
macro_rules! bail {
    ($status:ident, $context:literal) => {
        return ::core::result::Result::Err($crate::err!($status, $context))
    };
}

#[macro_export]
macro_rules! ensure {
    ($condition:expr, $status:ident, $context:literal) => {
        if !$condition {
            $crate::bail!($status, $context);
        }
    };
}

#[cfg(test)]
mod tests {
    #![allow(clippy::unwrap_used, clippy::panic, clippy::expect_used)]

    use super::*;

    #[test]
    fn display_carries_the_code_name_and_the_constant_context() {
        let error = Error::new(ChurStatus::ObjectCorrupt, "chunk tag did not verify");
        assert_eq!(
            error.to_string(),
            "OBJECT_CORRUPT: chunk tag did not verify"
        );
    }

    #[test]
    fn the_abi_value_is_the_status_value() {
        let error = err!(AuthenticationFailed, "candidate root did not authenticate");
        assert_eq!(error.as_i32(), 100);
        assert_eq!(error.retry(), Retry::Yes);
    }

    #[test]
    fn ensure_passes_and_fails_on_the_stated_condition() {
        fn probe(ok: bool) -> Result<u8> {
            ensure!(ok, InvalidInput, "probe rejected");
            Ok(7)
        }
        assert_eq!(probe(true).unwrap(), 7);
        assert_eq!(probe(false).unwrap_err().status(), ChurStatus::InvalidInput);
    }
}
