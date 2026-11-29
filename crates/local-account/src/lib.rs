use md5::{Digest, Md5};
use serde::Serialize;
use thiserror::Error;

#[derive(Debug, Error, PartialEq, Eq)]
pub enum AccountError {
    #[error("a name is required")]
    Empty,
    #[error("a name can have at most 16 characters")]
    TooLong,
    #[error("a name can only use letters, digits and underscores")]
    BadCharacter,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct LocalAccount {
    pub name: String,
    pub uuid: String,
    pub uuid_dashed: String,
}

pub fn validate_name(name: &str) -> Result<(), AccountError> {
    if name.is_empty() {
        return Err(AccountError::Empty);
    }
    if name.chars().count() > 16 {
        return Err(AccountError::TooLong);
    }
    if !name.chars().all(|c| c.is_ascii_alphanumeric() || c == '_') {
        return Err(AccountError::BadCharacter);
    }
    Ok(())
}

pub fn offline_uuid_bytes(name: &str) -> [u8; 16] {
    let mut hasher = Md5::new();
    hasher.update(b"OfflinePlayer:");
    hasher.update(name.as_bytes());
    let mut bytes: [u8; 16] = hasher.finalize().into();
    bytes[6] = (bytes[6] & 0x0f) | 0x30;
    bytes[8] = (bytes[8] & 0x3f) | 0x80;
    bytes
}

fn hex(bytes: &[u8]) -> String {
    let digits = b"0123456789abcdef";
    let mut out = String::with_capacity(bytes.len() * 2);
    for b in bytes {
        out.push(char::from(digits[usize::from(b >> 4)]));
        out.push(char::from(digits[usize::from(b & 0x0f)]));
    }
    out
}

impl LocalAccount {
    pub fn new(name: &str) -> Result<Self, AccountError> {
        let name = name.trim();
        validate_name(name)?;
        let plain = hex(&offline_uuid_bytes(name));
        let dashed = format!(
            "{}-{}-{}-{}-{}",
            &plain[0..8],
            &plain[8..12],
            &plain[12..16],
            &plain[16..20],
            &plain[20..32]
        );
        Ok(Self {
            name: name.to_string(),
            uuid: plain,
            uuid_dashed: dashed,
        })
    }
}

pub fn create_json(name: &str) -> String {
    match LocalAccount::new(name) {
        Ok(account) => {
            serde_json::to_string(&account).unwrap_or_else(|e| error_json(&e.to_string()))
        }
        Err(e) => error_json(&e.to_string()),
    }
}

fn error_json(message: &str) -> String {
    serde_json::json!({ "error": message }).to_string()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn matches_known_vanilla_offline_uuids() {
        let notch = LocalAccount::new("Notch").unwrap();
        assert_eq!(notch.uuid_dashed, "b50ad385-829d-3141-a216-7e7d7539ba7f");
        assert_eq!(notch.uuid, "b50ad385829d3141a2167e7d7539ba7f");
        let steve = LocalAccount::new("Steve").unwrap();
        assert_eq!(steve.uuid_dashed, "5627dd98-e6be-3c21-b8a8-e92344183641");
    }

    #[test]
    fn uuid_is_stable_and_case_sensitive() {
        assert_eq!(LocalAccount::new("Alex"), LocalAccount::new("Alex"));
        assert_ne!(
            LocalAccount::new("Alex").unwrap().uuid,
            LocalAccount::new("alex").unwrap().uuid
        );
    }

    #[test]
    fn uuid_has_version_3_and_variant_bits() {
        let bytes = offline_uuid_bytes("jeb_");
        assert_eq!(bytes[6] >> 4, 3);
        assert_eq!(bytes[8] >> 6, 0b10);
    }

    #[test]
    fn names_are_trimmed_and_validated() {
        assert_eq!(LocalAccount::new("  Steve ").unwrap().name, "Steve");
        assert_eq!(LocalAccount::new(""), Err(AccountError::Empty));
        assert_eq!(LocalAccount::new("   "), Err(AccountError::Empty));
        assert_eq!(
            LocalAccount::new("abcdefghijklmnopq"),
            Err(AccountError::TooLong)
        );
        assert_eq!(
            LocalAccount::new("Bad Name"),
            Err(AccountError::BadCharacter)
        );
        assert_eq!(LocalAccount::new("Ünï"), Err(AccountError::BadCharacter));
        assert!(LocalAccount::new("a_1").is_ok());
        assert!(LocalAccount::new("abcdefghijklmnop").is_ok());
    }

    #[test]
    fn json_reports_success_and_errors() {
        let ok = create_json("Steve");
        assert!(ok.contains("\"name\":\"Steve\""), "{ok}");
        assert!(ok.contains("5627dd98e6be3c21b8a8e92344183641"), "{ok}");
        let bad = create_json("no way");
        assert!(bad.starts_with("{\"error\":"), "{bad}");
    }
}
