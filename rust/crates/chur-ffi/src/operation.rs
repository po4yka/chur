use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};

use chur_core::{Id, Result};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(u32)]
pub enum OperationKind {
    Import = 1,
    Export = 2,
    IntegrityScan = 3,
    Backup = 4,
    Restore = 5,
    Reencryption = 6,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(u32)]
pub enum Stage {
    Starting = 1,
    Running = 2,
    Committing = 3,
    Terminal = 4,
}

#[derive(Debug, Clone, Copy)]
pub struct Progress {
    pub kind: OperationKind,
    pub processed: u64,
    pub total: u64,
    pub stage: Stage,
    pub terminal: bool,
    pub status: i32,
    pub object_id: Option<Id>,
}

impl Progress {
    const fn starting(kind: OperationKind, total: u64) -> Self {
        Self {
            kind,
            processed: 0,
            total,
            stage: Stage::Starting,
            terminal: false,
            status: chur_core::CHUR_OK,
            object_id: None,
        }
    }
}

pub struct Shared {
    progress: Mutex<Progress>,
    cancelled: AtomicBool,
}

impl Shared {
    #[must_use]
    pub fn cancelled(&self) -> bool {
        self.cancelled.load(Ordering::Relaxed)
    }

    pub fn set_total(&self, total: u64) {
        let mut progress = crate::registry::lock(&self.progress);
        if !progress.terminal {
            progress.total = total;
        }
    }

    pub fn advance(&self, processed: u64, stage: Stage) {
        let mut progress = crate::registry::lock(&self.progress);
        if progress.terminal {
            return;
        }
        progress.processed = processed;
        progress.stage = stage;
    }

    pub fn finish(&self, status: i32, object_id: Option<Id>) {
        let mut progress = crate::registry::lock(&self.progress);
        if progress.terminal {
            return;
        }
        progress.stage = Stage::Terminal;
        progress.terminal = true;
        progress.status = status;
        progress.object_id = object_id;
    }

    #[must_use]
    pub fn snapshot(&self) -> Progress {
        *crate::registry::lock(&self.progress)
    }
}

pub struct SharedProgress<'a> {
    shared: &'a Shared,
    stage: Stage,
}

impl<'a> SharedProgress<'a> {
    #[must_use]
    pub const fn new(shared: &'a Shared, stage: Stage) -> Self {
        Self { shared, stage }
    }
}

impl chur_media::progress::Progress for SharedProgress<'_> {
    fn cancelled(&self) -> bool {
        self.shared.cancelled()
    }

    fn advance(&mut self, processed: u64) {
        self.shared.advance(processed, self.stage);
    }
}

pub struct Operation {
    shared: Arc<Shared>,
    worker: Mutex<Option<std::thread::JoinHandle<()>>>,
}

impl Operation {
    pub fn spawn(
        kind: OperationKind,
        total: u64,
        body: impl FnOnce(&Shared) -> Result<Option<Id>> + Send + 'static,
    ) -> Result<Self> {
        let shared = Arc::new(Shared {
            progress: Mutex::new(Progress::starting(kind, total)),
            cancelled: AtomicBool::new(false),
        });
        let worker_state = Arc::clone(&shared);
        let worker = std::thread::Builder::new()
            .name(String::from("chur-operation"))
            .spawn(move || {
                match std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| body(&worker_state)))
                {
                    Ok(Ok(object_id)) => worker_state.finish(chur_core::CHUR_OK, object_id),
                    Ok(Err(error)) => {
                        let status = if error.status() == chur_core::ChurStatus::IoFailure
                            && worker_state.cancelled()
                        {
                            chur_core::ChurStatus::Cancelled.as_i32()
                        } else {
                            error.as_i32()
                        };
                        worker_state.finish(status, None);
                    }
                    Err(_) => {
                        worker_state.finish(chur_core::ChurStatus::InternalFailure.as_i32(), None)
                    }
                };
            })
            .map_err(|_| chur_core::err!(InternalFailure, "an operation worker could not start"))?;
        Ok(Self {
            shared,
            worker: Mutex::new(Some(worker)),
        })
    }

    #[must_use]
    pub fn poll(&self) -> Progress {
        self.shared.snapshot()
    }

    pub fn cancel(&self) {
        self.shared.cancelled.store(true, Ordering::Relaxed);
    }

    pub fn join(&self) {
        let handle = crate::registry::lock(&self.worker).take();
        if let Some(handle) = handle {
            let _ = handle.join();
        }
    }
}

impl Drop for Operation {
    fn drop(&mut self) {
        self.cancel();
        self.join();
    }
}

#[cfg(test)]
mod tests {
    #![allow(clippy::expect_used, clippy::panic)]

    use super::*;

    #[test]
    fn a_panicking_worker_still_produces_a_terminal_internal_failure() {
        let operation = Operation::spawn(OperationKind::Import, 100, |_shared| {
            panic!("the import body failed");
        })
        .expect("spawn");
        operation.join();
        let progress = operation.poll();
        assert!(progress.terminal);
        assert_eq!(
            progress.status,
            chur_core::ChurStatus::InternalFailure.as_i32()
        );
        assert_eq!(progress.object_id, None);
    }

    #[test]
    fn a_failing_worker_reports_the_error_status() {
        let operation = Operation::spawn(OperationKind::Import, 100, |_shared| {
            Err(chur_core::err!(InvalidInput, "the body refused its input"))
        })
        .expect("spawn");
        operation.join();
        let progress = operation.poll();
        assert!(progress.terminal);
        assert_eq!(
            progress.status,
            chur_core::ChurStatus::InvalidInput.as_i32()
        );
        assert_eq!(progress.object_id, None);
    }

    #[test]
    fn a_successful_import_reports_the_object_it_activated() {
        let activated = chur_core::Id::new([7; 16]).expect("id");
        let operation = Operation::spawn(OperationKind::Import, 100, move |_shared| {
            Ok(Some(activated))
        })
        .expect("spawn");
        operation.join();
        let progress = operation.poll();
        assert!(progress.terminal);
        assert_eq!(progress.status, chur_core::CHUR_OK);
        assert_eq!(progress.object_id, Some(activated));
    }

    #[test]
    fn a_successful_non_import_operation_names_no_object() {
        let operation =
            Operation::spawn(OperationKind::Export, 100, |_shared| Ok(None)).expect("spawn");
        operation.join();
        let progress = operation.poll();
        assert!(progress.terminal);
        assert_eq!(progress.status, chur_core::CHUR_OK);
        assert_eq!(progress.object_id, None);
    }
}
