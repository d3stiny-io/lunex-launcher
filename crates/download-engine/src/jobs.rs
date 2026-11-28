//! Background download jobs for the JNI layer: start, poll, cancel.

use crate::{download, DownloadError, Progress, Request};
use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Arc, Mutex, OnceLock};

enum JobState {
    Running,
    Done,
    Cancelled,
    Failed(String),
}

struct Job {
    bytes: AtomicU64,
    total: AtomicU64,
    speed: AtomicU64,
    cancel: AtomicBool,
    state: Mutex<JobState>,
}

static NEXT_ID: AtomicU64 = AtomicU64::new(1);
static JOBS: OnceLock<Mutex<HashMap<u64, Arc<Job>>>> = OnceLock::new();

fn registry() -> &'static Mutex<HashMap<u64, Arc<Job>>> {
    JOBS.get_or_init(|| Mutex::new(HashMap::new()))
}

fn find(id: u64) -> Option<Arc<Job>> {
    registry().lock().unwrap().get(&id).cloned()
}

/// Start a download on a background thread and return its job id (never 0).
pub fn start(
    url: String,
    dest: PathBuf,
    expected_sha1: Option<String>,
    max_bytes: u64,
    expected_total: u64,
) -> u64 {
    start_inner(url, dest, expected_sha1, max_bytes, expected_total, false)
}

fn start_inner(
    url: String,
    dest: PathBuf,
    expected_sha1: Option<String>,
    max_bytes: u64,
    expected_total: u64,
    allow_http: bool,
) -> u64 {
    let id = NEXT_ID.fetch_add(1, Ordering::Relaxed);
    let job = Arc::new(Job {
        bytes: AtomicU64::new(0),
        total: AtomicU64::new(expected_total),
        speed: AtomicU64::new(0),
        cancel: AtomicBool::new(false),
        state: Mutex::new(JobState::Running),
    });
    registry().lock().unwrap().insert(id, Arc::clone(&job));

    std::thread::spawn(move || {
        let req = Request {
            url: &url,
            dest: &dest,
            expected_sha1: expected_sha1.as_deref(),
            max_bytes,
            expected_total,
            allow_http,
        };
        let mut on_progress = |p: Progress| {
            job.bytes.store(p.bytes, Ordering::Relaxed);
            job.total.store(p.total, Ordering::Relaxed);
            job.speed.store(p.bytes_per_sec, Ordering::Relaxed);
        };
        let result = download(&req, &job.cancel, &mut on_progress);
        let state = match result {
            Ok(()) => JobState::Done,
            Err(DownloadError::Cancelled) => JobState::Cancelled,
            Err(e) => JobState::Failed(e.to_string()),
        };
        *job.state.lock().unwrap() = state;
    });
    id
}

/// Current job status as JSON, or `{"error": "..."}` for an unknown id.
pub fn status_json(id: u64) -> String {
    let Some(job) = find(id) else {
        return serde_json::json!({ "error": "unknown download" }).to_string();
    };
    let (state, message) = match &*job.state.lock().unwrap() {
        JobState::Running => ("running", None),
        JobState::Done => ("done", None),
        JobState::Cancelled => ("cancelled", None),
        JobState::Failed(m) => ("failed", Some(m.clone())),
    };
    serde_json::json!({
        "state": state,
        "bytes": job.bytes.load(Ordering::Relaxed),
        "total": job.total.load(Ordering::Relaxed),
        "bytes_per_sec": job.speed.load(Ordering::Relaxed),
        "message": message,
    })
    .to_string()
}

pub fn cancel(id: u64) {
    if let Some(job) = find(id) {
        job.cancel.store(true, Ordering::Relaxed);
    }
}

/// Drop a finished job's bookkeeping.
pub fn forget(id: u64) {
    registry().lock().unwrap().remove(&id);
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::{Read, Write};
    use std::net::TcpListener;
    use std::time::Duration;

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

    #[test]
    fn job_runs_to_completion() {
        let url = serve_once(b"abc");
        let dest = std::env::temp_dir().join(format!("lunex-job-{}.bin", std::process::id()));
        let sha1 = "a9993e364706816aba3e25717850c26c9cd0d89d".to_string();
        let id = start_inner(url, dest.clone(), Some(sha1), 1 << 20, 0, true);

        let mut status = status_json(id);
        for _ in 0..100 {
            if !status.contains("\"running\"") {
                break;
            }
            std::thread::sleep(Duration::from_millis(50));
            status = status_json(id);
        }
        assert!(status.contains("\"done\""), "{status}");
        assert_eq!(std::fs::read(&dest).unwrap(), b"abc");
        forget(id);
        std::fs::remove_file(&dest).unwrap();
    }

    #[test]
    fn unknown_job_reports_an_error() {
        assert!(status_json(u64::MAX).contains("error"));
    }
}
