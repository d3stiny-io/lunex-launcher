//! Streaming HTTPS downloads with SHA-1 verification, progress and cancel.

pub mod jobs;

use integrity_verifier::IntegrityError;
use std::fs::File;
use std::io::{Read, Write};
use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::{Duration, Instant};
use thiserror::Error;

#[derive(Debug, Error)]
pub enum DownloadError {
    #[error("refusing to download over an insecure connection")]
    Insecure,
    #[error("request failed: {0}")]
    Request(String),
    #[error("server returned HTTP {0}")]
    Status(u16),
    #[error("file is larger than the allowed limit")]
    TooLarge,
    #[error("download cancelled")]
    Cancelled,
    #[error("file error: {0}")]
    Io(#[from] std::io::Error),
    #[error("integrity check failed: {0}")]
    Integrity(#[from] IntegrityError),
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Progress {
    pub bytes: u64,
    pub total: u64,
    pub bytes_per_sec: u64,
}

pub struct Request<'a> {
    pub url: &'a str,
    pub dest: &'a Path,
    /// When set, the file is hash-checked and deleted on mismatch.
    pub expected_sha1: Option<&'a str>,
    pub max_bytes: u64,
    /// Used for progress when the server sends no Content-Length.
    pub expected_total: u64,
    /// Only for tests with a local server. The JNI layer never sets this.
    pub allow_http: bool,
}

/// Download `req.url` to `req.dest`. On any error the partial file is removed.
pub fn download(
    req: &Request,
    cancel: &AtomicBool,
    on_progress: &mut dyn FnMut(Progress),
) -> Result<(), DownloadError> {
    if !req.url.starts_with("https://") && !req.allow_http {
        return Err(DownloadError::Insecure);
    }
    let result = run(req, cancel, on_progress);
    if result.is_err() {
        let _ = std::fs::remove_file(req.dest);
    }
    result
}

fn run(
    req: &Request,
    cancel: &AtomicBool,
    on_progress: &mut dyn FnMut(Progress),
) -> Result<(), DownloadError> {
    let agent = ureq::AgentBuilder::new()
        .timeout_connect(Duration::from_secs(15))
        .timeout_read(Duration::from_secs(30))
        .user_agent("LunexLauncher/0.1")
        .build();
    let response = match agent.get(req.url).call() {
        Ok(r) => r,
        Err(ureq::Error::Status(code, _)) => return Err(DownloadError::Status(code)),
        Err(e) => return Err(DownloadError::Request(e.to_string())),
    };
    let total = response
        .header("Content-Length")
        .and_then(|v| v.parse::<u64>().ok())
        .filter(|&n| n > 0)
        .unwrap_or(req.expected_total);
    if total > req.max_bytes {
        return Err(DownloadError::TooLarge);
    }

    let mut reader = response.into_reader();
    let mut file = File::create(req.dest)?;
    let mut buf = vec![0u8; 64 * 1024];
    let mut done = 0u64;
    let mut window_start = Instant::now();
    let mut window_bytes = 0u64;
    loop {
        if cancel.load(Ordering::Relaxed) {
            return Err(DownloadError::Cancelled);
        }
        let n = reader.read(&mut buf)?;
        if n == 0 {
            break;
        }
        file.write_all(&buf[..n])?;
        done += n as u64;
        window_bytes += n as u64;
        if done > req.max_bytes {
            return Err(DownloadError::TooLarge);
        }
        let elapsed = window_start.elapsed();
        if elapsed >= Duration::from_millis(500) {
            let bytes_per_sec = (window_bytes as f64 / elapsed.as_secs_f64()) as u64;
            on_progress(Progress {
                bytes: done,
                total,
                bytes_per_sec,
            });
            window_start = Instant::now();
            window_bytes = 0;
        }
    }
    file.flush()?;
    drop(file);
    on_progress(Progress {
        bytes: done,
        total,
        bytes_per_sec: 0,
    });
    if let Some(expected) = req.expected_sha1 {
        integrity_verifier::verify_sha1_file(req.dest, expected)?;
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::net::TcpListener;

    const ABC_SHA1: &str = "a9993e364706816aba3e25717850c26c9cd0d89d";

    /// Serve one HTTP response on localhost and return its URL.
    fn serve_once(body: &'static [u8]) -> String {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let addr = listener.local_addr().unwrap();
        std::thread::spawn(move || {
            if let Ok((mut stream, _)) = listener.accept() {
                let mut buf = [0u8; 1024];
                let _ = stream.read(&mut buf);
                let head = format!(
                    "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                    body.len()
                );
                let _ = stream.write_all(head.as_bytes());
                let _ = stream.write_all(body);
            }
        });
        format!("http://{addr}/file")
    }

    fn temp(name: &str) -> std::path::PathBuf {
        std::env::temp_dir().join(format!("lunex-dl-{}-{name}", std::process::id()))
    }

    fn request<'a>(url: &'a str, dest: &'a Path) -> Request<'a> {
        Request {
            url,
            dest,
            expected_sha1: None,
            max_bytes: 1 << 20,
            expected_total: 0,
            allow_http: true,
        }
    }

    #[test]
    fn downloads_and_verifies() {
        let url = serve_once(b"abc");
        let dest = temp("ok");
        let mut req = request(&url, &dest);
        req.expected_sha1 = Some(ABC_SHA1);
        download(&req, &AtomicBool::new(false), &mut |_| {}).unwrap();
        assert_eq!(std::fs::read(&dest).unwrap(), b"abc");
        std::fs::remove_file(&dest).unwrap();
    }

    #[test]
    fn hash_mismatch_deletes_the_file() {
        let url = serve_once(b"abc");
        let dest = temp("bad");
        let mut req = request(&url, &dest);
        req.expected_sha1 = Some("0000000000000000000000000000000000000000");
        let r = download(&req, &AtomicBool::new(false), &mut |_| {});
        assert!(matches!(r, Err(DownloadError::Integrity(_))));
        assert!(!dest.exists());
    }

    #[test]
    fn refuses_http_by_default() {
        let dest = temp("http");
        let mut req = request("http://127.0.0.1:1/x", &dest);
        req.allow_http = false;
        let r = download(&req, &AtomicBool::new(false), &mut |_| {});
        assert!(matches!(r, Err(DownloadError::Insecure)));
    }

    #[test]
    fn cancel_stops_the_download() {
        let url = serve_once(b"abc");
        let dest = temp("cancel");
        let req = request(&url, &dest);
        let r = download(&req, &AtomicBool::new(true), &mut |_| {});
        assert!(matches!(r, Err(DownloadError::Cancelled)));
        assert!(!dest.exists());
    }

    #[test]
    fn oversized_file_is_rejected() {
        let url = serve_once(b"abc");
        let dest = temp("big");
        let mut req = request(&url, &dest);
        req.max_bytes = 2;
        let r = download(&req, &AtomicBool::new(false), &mut |_| {});
        assert!(matches!(r, Err(DownloadError::TooLarge)));
    }
}
