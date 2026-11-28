//! SHA-1 verification of downloaded files (Mojang publishes SHA-1 hashes).

use sha1::{Digest, Sha1};
use std::fs::File;
use std::io::Read;
use std::path::Path;
use thiserror::Error;

#[derive(Debug, Error)]
pub enum IntegrityError {
    #[error("could not read file: {0}")]
    Io(#[from] std::io::Error),
    #[error("checksum mismatch: expected {expected}, got {actual}")]
    Mismatch { expected: String, actual: String },
}

/// Hash everything a reader yields and return the lowercase hex digest.
pub fn sha1_hex_of_reader<R: Read>(mut reader: R) -> std::io::Result<String> {
    let mut hasher = Sha1::new();
    let mut buf = [0u8; 64 * 1024];
    loop {
        let n = reader.read(&mut buf)?;
        if n == 0 {
            break;
        }
        hasher.update(&buf[..n]);
    }
    Ok(hasher
        .finalize()
        .iter()
        .map(|b| format!("{b:02x}"))
        .collect())
}

/// Check that a file's SHA-1 matches `expected` (case-insensitive).
pub fn verify_sha1_file(path: &Path, expected: &str) -> Result<(), IntegrityError> {
    let file = File::open(path)?;
    let actual = sha1_hex_of_reader(file)?;
    let expected = expected.trim();
    if actual.eq_ignore_ascii_case(expected) {
        Ok(())
    } else {
        Err(IntegrityError::Mismatch {
            expected: expected.to_string(),
            actual,
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn known_digests() {
        assert_eq!(
            sha1_hex_of_reader(&b"abc"[..]).unwrap(),
            "a9993e364706816aba3e25717850c26c9cd0d89d"
        );
        assert_eq!(
            sha1_hex_of_reader(&b""[..]).unwrap(),
            "da39a3ee5e6b4b0d3255bfef95601890afd80709"
        );
    }

    #[test]
    fn verifies_file_and_detects_tampering() {
        let path = std::env::temp_dir().join(format!("lunex-verify-{}.bin", std::process::id()));
        std::fs::write(&path, b"abc").unwrap();
        assert!(verify_sha1_file(&path, "A9993E364706816ABA3E25717850C26C9CD0D89D").is_ok());
        assert!(matches!(
            verify_sha1_file(&path, "00"),
            Err(IntegrityError::Mismatch { .. })
        ));
        std::fs::remove_file(&path).unwrap();
    }

    #[test]
    fn missing_file_is_an_io_error() {
        let r = verify_sha1_file(Path::new("/definitely/not/here"), "00");
        assert!(matches!(r, Err(IntegrityError::Io(_))));
    }
}
