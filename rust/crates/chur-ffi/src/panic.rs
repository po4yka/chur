use std::panic::{AssertUnwindSafe, catch_unwind};
use std::sync::Once;

use chur_core::ChurStatus;

fn install_hook() {
    static ONCE: Once = Once::new();
    ONCE.call_once(|| {
        std::panic::set_hook(Box::new(|info| {
            let location = info
                .location()
                .map_or_else(|| "unknown".to_owned(), ToString::to_string);
            eprintln!("chur: contained panic at {location}");
        }));
    });
}

pub(crate) fn guard<T>(fallback: T, body: impl FnOnce() -> T) -> T {
    install_hook();
    catch_unwind(AssertUnwindSafe(body)).unwrap_or(fallback)
}

pub(crate) fn guard_status(body: impl FnOnce() -> chur_core::Result<()>) -> i32 {
    install_hook();
    match catch_unwind(AssertUnwindSafe(body)) {
        Ok(Ok(())) => chur_core::CHUR_OK,
        Ok(Err(error)) => error.as_i32(),
        Err(_) => ChurStatus::InternalFailure.as_i32(),
    }
}

pub(crate) fn guard_status_for(
    handle: crate::registry::Handle,
    body: impl FnOnce() -> chur_core::Result<()>,
) -> i32 {
    install_hook();
    match catch_unwind(AssertUnwindSafe(body)) {
        Ok(Ok(())) => chur_core::CHUR_OK,
        Ok(Err(error)) => error.as_i32(),
        Err(_) => {
            crate::registry::invalidate(handle);
            ChurStatus::InternalFailure.as_i32()
        }
    }
}

#[cfg(test)]
mod tests {
    #![allow(clippy::unwrap_used, clippy::panic, clippy::expect_used)]

    use super::*;

    fn quietly<T>(body: impl FnOnce() -> T) -> T {
        let previous = std::panic::take_hook();
        std::panic::set_hook(Box::new(|_| {}));
        let result = body();
        std::panic::set_hook(previous);
        result
    }

    #[test]
    fn a_panicking_body_returns_the_fallback() {
        assert_eq!(quietly(|| guard(0u32, || panic!("injected"))), 0);
        assert_eq!(quietly(|| guard(7u64, || panic!("injected"))), 7);
        assert_eq!(quietly(|| guard(0xffffu16, || panic!("injected"))), 0xffff);
        assert!(!quietly(|| guard(false, || panic!("injected"))));
    }

    #[test]
    fn a_body_that_does_not_panic_returns_its_value() {
        assert_eq!(guard(0u32, || 42), 42);
        assert_eq!(guard(0u64, || 1 << 3), 8);
        assert!(guard(false, || true));
    }

    #[test]
    fn a_status_body_that_panics_becomes_internal_failure() {
        assert_eq!(
            quietly(|| guard_status(|| panic!("injected"))),
            ChurStatus::InternalFailure.as_i32()
        );
        assert_eq!(
            guard_status(|| Err(chur_core::err!(AuthenticationFailed, "an ordinary refusal"))),
            ChurStatus::AuthenticationFailed.as_i32()
        );
        assert_eq!(guard_status(|| Ok(())), chur_core::CHUR_OK);
    }

    #[test]
    fn a_panic_carrying_a_value_does_not_return_it() {
        let secret = "a value a caller passed in";
        let observed = quietly(|| guard(0u32, move || panic!("{secret}")));
        assert_eq!(observed, 0);
    }

    fn registered_handle() -> (
        crate::registry::Handle,
        crate::registry::Handle,
        std::path::PathBuf,
    ) {
        let path = std::env::temp_dir().join(format!(
            "chur-panic-owner-{}",
            chur_crypto::random::id().expect("id").to_hex()
        ));
        std::fs::create_dir_all(&path).expect("directory");
        let runtime = crate::registry::insert(crate::registry::Entry::Runtime(
            std::sync::Mutex::new(crate::runtime::Runtime::open(path.clone()).expect("runtime")),
        ))
        .expect("runtime handle");
        let operation = crate::operation::Operation::spawn(
            crate::operation::OperationKind::Import,
            0,
            |_shared| Ok(None),
        )
        .expect("spawn");
        let handle = crate::registry::insert(crate::registry::Entry::Operation {
            owner: runtime,
            operation,
        })
        .expect("insert");
        (handle, runtime, path)
    }

    #[test]
    fn a_panicking_call_invalidates_the_handle_that_owned_it() {
        let (handle, runtime, path) = registered_handle();
        assert_eq!(
            quietly(|| guard_status_for(handle, || panic!("injected"))),
            ChurStatus::InternalFailure.as_i32()
        );
        assert_eq!(
            crate::registry::get(handle, crate::registry::Kind::Operation)
                .err()
                .map(|error| error.status()),
            Some(ChurStatus::SessionExpired)
        );
        drop(crate::registry::close(runtime).expect("close runtime"));
        std::fs::remove_dir_all(path).expect("remove directory");
    }

    #[test]
    fn an_ordinary_error_does_not_invalidate_the_handle() {
        let (handle, runtime, path) = registered_handle();
        assert_eq!(
            guard_status_for(handle, || Err(chur_core::err!(
                AuthenticationFailed,
                "an ordinary refusal"
            ))),
            ChurStatus::AuthenticationFailed.as_i32()
        );
        assert!(
            crate::registry::get(handle, crate::registry::Kind::Operation).is_ok(),
            "an ordinary error must not invalidate the handle"
        );
        drop(crate::registry::close(handle).expect("close"));
        drop(crate::registry::close(runtime).expect("close runtime"));
        std::fs::remove_dir_all(path).expect("remove directory");
    }
}
