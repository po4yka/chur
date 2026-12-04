use chur_ffi::api::Status;
use jni::objects::{JByteArray, JByteBuffer, JIntArray, JLongArray, JString};
use jni::sys::{jint, jlong};
use jni::{Env, EnvUnowned, Outcome};
use zeroize::Zeroizing;

pub const INVALID_INPUT: Status = 201;

pub const INTERNAL_FAILURE: Status = 900;

pub(crate) fn contain<R>(default: R, body: impl FnOnce() -> R) -> R {
    match std::panic::catch_unwind(std::panic::AssertUnwindSafe(body)) {
        Ok(value) => value,
        Err(payload) => {
            drop(payload);
            default
        }
    }
}

pub(crate) fn contain_env<'local, R>(
    default: R,
    mut unowned: EnvUnowned<'local>,
    body: impl FnOnce(&mut Env<'local>) -> R,
) -> R {
    match unowned
        .with_env(|env| Ok::<R, jni::errors::Error>(body(env)))
        .into_outcome()
    {
        Outcome::Ok(value) => value,
        Outcome::Err(_) => default,
        Outcome::Panic(payload) => {
            drop(payload);
            default
        }
    }
}

pub fn string_bytes(env: &mut Env<'_>, value: &JString<'_>) -> Option<Zeroizing<Vec<u8>>> {
    if value.is_null() {
        return None;
    }
    value
        .try_to_string(env)
        .ok()
        .map(|text| Zeroizing::new(text.into_bytes()))
}

pub fn byte_array(env: &mut Env<'_>, value: &JByteArray<'_>) -> Option<Zeroizing<Vec<u8>>> {
    if value.is_null() {
        return None;
    }
    env.convert_byte_array(value).ok().map(Zeroizing::new)
}

pub fn fixed_array(
    env: &mut Env<'_>,
    value: &JByteArray<'_>,
    length: usize,
) -> Option<Zeroizing<Vec<u8>>> {
    let bytes = byte_array(env, value)?;
    (bytes.len() == length).then_some(bytes)
}

pub fn write_bytes(env: &mut Env<'_>, target: &JByteArray<'_>, bytes: &[u8]) -> bool {
    if target.is_null() {
        return false;
    }
    let Ok(length) = target.len(env) else {
        return false;
    };
    if length < bytes.len() {
        return false;
    }
    let signed: Zeroizing<Vec<i8>> = Zeroizing::new(bytes.iter().map(|byte| *byte as i8).collect());
    target.set_region(env, 0, &signed).is_ok()
}

pub fn write_long(env: &mut Env<'_>, target: &JLongArray<'_>, at: usize, value: jlong) -> bool {
    write_longs(env, target, &[value], at)
}

pub fn write_longs(
    env: &mut Env<'_>,
    target: &JLongArray<'_>,
    values: &[jlong],
    at: usize,
) -> bool {
    if target.is_null() {
        return false;
    }
    let Ok(length) = target.len(env) else {
        return false;
    };
    if length < at + values.len() {
        return false;
    }
    let Ok(index) = jint::try_from(at) else {
        return false;
    };
    target.set_region(env, index, values).is_ok()
}

pub fn write_ints(env: &mut Env<'_>, target: &JIntArray<'_>, values: &[jint]) -> bool {
    if target.is_null() {
        return false;
    }
    let Ok(length) = target.len(env) else {
        return false;
    };
    if length < values.len() {
        return false;
    }
    target.set_region(env, 0, values).is_ok()
}

pub fn direct_buffer(env: &Env<'_>, buffer: &JByteBuffer<'_>) -> Option<(*mut u8, usize)> {
    if buffer.is_null() {
        return None;
    }
    let address = env.get_direct_buffer_address(buffer).ok()?;
    let capacity = env.get_direct_buffer_capacity(buffer).ok()?;
    Some((address, capacity))
}

#[cfg(test)]
mod tests {
    #![allow(clippy::unwrap_used, clippy::panic, clippy::expect_used)]

    use super::contain;

    #[test]
    fn contain_returns_the_body_value() {
        assert_eq!(contain(7, || 3), 3);
    }

    #[test]
    fn contain_maps_a_panic_to_the_default() {
        assert_eq!(contain(9, || panic!("contained")), 9);
    }
}
