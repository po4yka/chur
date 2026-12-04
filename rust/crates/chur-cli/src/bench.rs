use std::time::{Duration, Instant};

use chur_core::Id;
use chur_core::Result;
use chur_crypto::aead::Nonce;
use chur_crypto::password::{self, Argon2Params};
use chur_crypto::secret::Key;
use chur_format::constants::{MediaClass, StreamKind};
use chur_format::container::{
    CanonicalManifest, ContainerReader, MediaProperties, NONCE_PREFIX_LEN, StreamIdentity,
    encode_container,
};

struct Samples {
    values: Vec<Duration>,
}

impl Samples {
    fn new(values: Vec<Duration>) -> Self {
        let mut values = values;
        values.sort_unstable();
        Self { values }
    }

    fn quantile(&self, fraction: f64) -> Duration {
        if self.values.is_empty() {
            return Duration::ZERO;
        }
        let last = self.values.len() - 1;
        #[expect(
            clippy::cast_possible_truncation,
            clippy::cast_sign_loss,
            clippy::cast_precision_loss,
            reason = "an index into a sample vector that never exceeds a few thousand entries"
        )]
        let index = ((last as f64) * fraction).round() as usize;
        self.values[index.min(last)]
    }

    fn total(&self) -> Duration {
        self.values.iter().sum()
    }
}

fn millis(value: Duration) -> f64 {
    value.as_secs_f64() * 1_000.0
}

fn measure<F>(iterations: usize, mut body: F) -> Result<Samples>
where
    F: FnMut() -> Result<()>,
{
    let mut values = Vec::with_capacity(iterations);
    for _ in 0..iterations {
        let started = Instant::now();
        body()?;
        values.push(started.elapsed());
    }
    Ok(Samples::new(values))
}

fn pattern(length: usize) -> Vec<u8> {
    (0..length).map(|index| (index % 251) as u8).collect()
}

fn identity() -> Result<StreamIdentity> {
    Ok(StreamIdentity {
        object_id: Id::new([0x33; 16])?,
        stream_id: Id::new([0x34; 16])?,
        stream_kind: StreamKind::Original,
        stream_revision: 1,
    })
}

pub fn chunk_sizes(object_bytes: usize, iterations: usize) -> Result<()> {
    let object_key = Key::new([0x77; 32]);
    let plaintext = pattern(object_bytes);

    println!("chunk-size candidates");
    println!("  object plaintext       {object_bytes} bytes");
    println!("  samples per candidate  {iterations}");
    println!();
    println!(
        "{:>10}  {:>7}  {:>10}  {:>10}  {:>10}  {:>10}",
        "chunk", "chunks", "write p50", "verify p50", "seek p50", "seek p95"
    );

    for chunk_size in [65_536u32, 262_144, 1_048_576, 4_194_304, 8_388_608] {
        let manifest = CanonicalManifest::new(
            identity()?,
            None,
            chunk_size,
            [0x35; NONCE_PREFIX_LEN],
            1,
            MediaProperties::new(MediaClass::Opaque, 0, 0, 0)?,
        )?;
        let container = encode_container(
            &object_key,
            manifest.clone(),
            Nonce::new([0x36; 24]),
            &plaintext,
            Nonce::new([0x37; 24]),
            1,
        )?;
        let chunk_count = object_bytes.div_ceil(chunk_size as usize);

        let write = measure(iterations, || {
            encode_container(
                &object_key,
                manifest.clone(),
                Nonce::new([0x36; 24]),
                &plaintext,
                Nonce::new([0x37; 24]),
                1,
            )
            .map(|_| ())
        })?;

        let verify = measure(iterations, || {
            let reader = ContainerReader::open(&container, &object_key, &identity()?)?;
            reader.verify_complete().map(|_| ())
        })?;

        let reader = ContainerReader::open(&container, &object_key, &identity()?)?;
        let mut offset = 0u64;
        let seek = measure(iterations.max(16), || {
            offset = offset
                .wrapping_mul(6_364_136_223_846_793_005)
                .wrapping_add(1_442_695_040_888_963_407);
            let at = offset % object_bytes.max(1) as u64;
            reader.read_range(at, 1).map(|_| ())
        })?;

        println!(
            "{:>10}  {:>7}  {:>9.2}m  {:>9.2}m  {:>9.2}m  {:>9.2}m",
            chunk_size,
            chunk_count,
            millis(write.quantile(0.50)),
            millis(verify.quantile(0.50)),
            millis(seek.quantile(0.50)),
            millis(seek.quantile(0.95)),
        );
    }
    println!();
    println!("Times are milliseconds. A larger chunk lowers per-record overhead");
    println!("and raises the cost of a single-byte read, which is the trade the");
    println!("candidates in OBJECT_CONTAINER_V1.md section 6 are choosing between.");
    Ok(())
}

pub fn argon2(iterations: usize) -> Result<()> {
    let salt = [0x77u8; 16];
    let password = b"correct horse battery staple";

    println!("Argon2id profiles");
    println!("  samples per profile    {iterations}");
    println!("  interactive target     350 to 750 ms per derivation");
    println!("  attempt cost           two derivations, KEY_SLOTS.md section 8");
    println!();
    println!(
        "{:>10}  {:>5}  {:>5}  {:>11}  {:>11}  {:>11}  {:>13}",
        "memory KiB", "iter", "lanes", "p50", "p95", "p99", "attempt p50"
    );

    let candidates = [
        (65_536u32, 3u32, 1u32),
        (65_536, 4, 1),
        (65_536, 6, 1),
        (131_072, 3, 1),
        (131_072, 4, 1),
        (262_144, 3, 1),
        (524_288, 3, 1),
        (65_536, 3, 2),
        (65_536, 3, 4),
    ];

    for (memory_kib, passes, lanes) in candidates {
        let params = Argon2Params::validated(memory_kib, passes, lanes)?;
        let samples = measure(iterations, || {
            password::derive_kek(password, &salt, params).map(|_| ())
        })?;
        let p50 = samples.quantile(0.50);
        println!(
            "{:>10}  {:>5}  {:>5}  {:>10.1}m  {:>10.1}m  {:>10.1}m  {:>12.1}m",
            memory_kib,
            passes,
            lanes,
            millis(p50),
            millis(samples.quantile(0.95)),
            millis(samples.quantile(0.99)),
            millis(p50 * 2),
        );
        let _ = samples.total();
    }
    println!();
    println!("Times are milliseconds on this host, which is not a device from");
    println!("ADR-0017. PERFORMANCE_BUDGETS.md section 6 approves a candidate");
    println!("against the floor device, so these numbers rank candidates and");
    println!("approve none. A candidate that fits only a fast host is rejected.");
    Ok(())
}

pub fn random_seek(object_bytes: usize, iterations: usize, range_bytes: usize) -> Result<()> {
    let object_key = Key::new([0x77; 32]);
    let plaintext = pattern(object_bytes);
    let chunk_size = 1_048_576u32;
    let manifest = CanonicalManifest::new(
        identity()?,
        None,
        chunk_size,
        [0x35; NONCE_PREFIX_LEN],
        1,
        MediaProperties::new(MediaClass::Video, 1_920, 1_080, 600_000)?,
    )?;
    let container = encode_container(
        &object_key,
        manifest,
        Nonce::new([0x36; 24]),
        &plaintext,
        Nonce::new([0x37; 24]),
        1,
    )?;

    println!("random seek");
    println!("  object plaintext  {object_bytes} bytes");
    println!("  chunk size        {chunk_size} bytes");
    println!("  range per seek    {range_bytes} bytes");
    println!("  samples           {iterations}");
    println!();

    let reader = ContainerReader::open(&container, &object_key, &identity()?)?;
    let span = (object_bytes - range_bytes) as u64;
    let mut offset: u64 = 1;
    let warm = measure(iterations, || {
        offset = offset
            .wrapping_mul(6_364_136_223_846_793_005)
            .wrapping_add(1_442_695_040_888_963_407);
        reader
            .read_range(offset % span, range_bytes as u64)
            .map(|_| ())
    })?;

    let cold = measure(iterations, || {
        offset = offset
            .wrapping_mul(6_364_136_223_846_793_005)
            .wrapping_add(1_442_695_040_888_963_407);
        let reader = ContainerReader::open(&container, &object_key, &identity()?)?;
        reader
            .read_range(offset % span, range_bytes as u64)
            .map(|_| ())
    })?;

    println!("{:>12}  {:>9}  {:>9}  {:>9}", "seek", "p50", "p95", "p99");
    for (name, samples) in [("warm", &warm), ("cold", &cold)] {
        println!(
            "{:>12}  {:>8.3}m  {:>8.3}m  {:>8.3}m",
            name,
            millis(samples.quantile(0.50)),
            millis(samples.quantile(0.95)),
            millis(samples.quantile(0.99))
        );
    }
    println!();
    println!("§2's row is p95 under 150 ms excluding codec and network. This host is");
    println!("not a device from ADR-0017, so the numbers rank the work and approve no");
    println!("budget; §1 requires a release-like build on the frozen device set.");
    Ok(())
}

pub fn lock_invalidation(iterations: usize) -> Result<()> {
    use chur_catalog::paths::VaultRoot;

    let password = b"correct horse battery staple";
    let now = crate::vault::now_ms();

    println!("lock invalidation");
    println!("  samples  {iterations}");
    println!();

    let mut values = Vec::with_capacity(iterations);
    for _ in 0..iterations {
        let mut path = std::env::temp_dir();
        path.push(format!(
            "chur-lock-bench-{}",
            chur_crypto::random::id()?.to_hex()
        ));
        let root = VaultRoot::new(path.clone());
        let mut session = chur_catalog::vault::create(&root, password, now)?.activate()?;
        let _ = chur_catalog::store::albums(session.catalog_ref()?)?;

        let started = Instant::now();
        session.lock()?;
        values.push(started.elapsed());

        drop(session);
        let _ = std::fs::remove_dir_all(&path);
    }
    let samples = Samples::new(values);

    println!("{:>12}  {:>9}  {:>9}  {:>9}", "lock", "p50", "p95", "p99");
    println!(
        "{:>12}  {:>8.3}m  {:>8.3}m  {:>8.3}m",
        "native",
        millis(samples.quantile(0.50)),
        millis(samples.quantile(0.95)),
        millis(samples.quantile(0.99))
    );
    println!();
    println!("§2's row is p95 under 100 ms. This covers PLAINTEXT_LIFECYCLE.md §8 steps");
    println!("5 and 8: the catalog closes and the scratch directory is cleared. Step 6,");
    println!("zeroizing the root, runs on Drop and is not in the number. The host is not");
    println!("a device from ADR-0017, so this approves no budget.");
    Ok(())
}
