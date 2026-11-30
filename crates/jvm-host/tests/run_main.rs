//! Runs a real JVM through `run_main`. Needs LUNEX_TEST_LIBJVM (a libjvm.so),
//! LUNEX_TEST_JAVA_HOME and LUNEX_TEST_CLASSDIR (holds game/TestGame.class and
//! game/Boom.class). Skipped when they are not set.

use jvm_host::{run_main, MainSpec};
use std::path::{Path, PathBuf};

fn env_paths() -> Option<(PathBuf, PathBuf, PathBuf)> {
    Some((
        std::env::var_os("LUNEX_TEST_LIBJVM")?.into(),
        std::env::var_os("LUNEX_TEST_JAVA_HOME")?.into(),
        std::env::var_os("LUNEX_TEST_CLASSDIR")?.into(),
    ))
}

fn spec(main: &str, classdir: &Path, args: &[&str]) -> MainSpec {
    MainSpec {
        jvm_options: vec!["-cp".into(), classdir.display().to_string()],
        main_class: main.into(),
        program_args: args.iter().map(|s| s.to_string()).collect(),
    }
}

#[test]
fn runs_main_and_waits_for_threads() {
    let Some((lib, home, classdir)) = env_paths() else {
        return;
    };
    let log = std::env::temp_dir().join("lunex-run-main.log");
    let _ = std::fs::remove_file(&log);
    run_main(
        &lib,
        &home,
        &log,
        &spec("game.TestGame", &classdir, &["--demo", "x"]),
    )
    .expect("the game should run to the end");
    let text = std::fs::read_to_string(&log).unwrap();
    assert!(
        text.contains("HELLO args=2 first=--demo"),
        "log was: {text}"
    );
    assert!(
        text.contains("WORKER done"),
        "the worker thread was not waited for: {text}"
    );
}

#[test]
fn reports_an_uncaught_exception() {
    let Some((lib, home, classdir)) = env_paths() else {
        return;
    };
    let log = std::env::temp_dir().join("lunex-run-boom.log");
    let err = run_main(&lib, &home, &log, &spec("game.Boom", &classdir, &[]))
        .expect_err("an exception must be reported");
    assert!(err.to_string().contains("exception"), "got: {err}");
    let text = std::fs::read_to_string(&log).unwrap();
    assert!(
        text.contains("BEFORE") && text.contains("boom for test"),
        "log was: {text}"
    );
}

#[test]
fn reports_a_missing_main_class() {
    let Some((lib, home, classdir)) = env_paths() else {
        return;
    };
    let log = std::env::temp_dir().join("lunex-run-missing.log");
    let err = run_main(&lib, &home, &log, &spec("game.Nope", &classdir, &[]))
        .expect_err("a missing class must be reported");
    assert!(err.to_string().contains("game.Nope"), "got: {err}");
}
