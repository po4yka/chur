pub trait Progress {
    fn cancelled(&self) -> bool;

    fn advance(&mut self, processed: u64);
}

#[derive(Debug, Clone, Copy, Default)]
pub struct Uninterrupted;

impl Progress for Uninterrupted {
    fn cancelled(&self) -> bool {
        false
    }

    fn advance(&mut self, _processed: u64) {}
}

#[must_use]
pub fn cancelled(what: &'static str) -> chur_core::Error {
    chur_core::Error::new(chur_core::ChurStatus::Cancelled, what)
}
