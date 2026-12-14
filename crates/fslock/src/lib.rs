//! File locks that also work on Android.
//!
//! Rust's `File::lock`, `lock_shared` and `try_lock` report "not supported"
//! on Android, so every metadata gate, session row lock and handoff lease
//! that relied on them fails there. On Android these helpers use the
//! kernel's `flock(2)` through bionic; every other platform keeps the
//! standard library's implementation.

use std::fs::File;
use std::io;

/// Why a non-blocking lock was not taken.
#[derive(Debug)]
pub enum TryLockError {
    WouldBlock,
    Error(io::Error),
}

impl std::fmt::Display for TryLockError {
    fn fmt(&self, formatter: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            Self::WouldBlock => formatter.write_str("file is already locked"),
            Self::Error(error) => error.fmt(formatter),
        }
    }
}

impl std::error::Error for TryLockError {}

pub trait FileLockExt {
    /// Exclusive lock, waiting if necessary.
    fn khor_lock(&self) -> io::Result<()>;
    /// Shared lock, waiting if necessary.
    fn khor_lock_shared(&self) -> io::Result<()>;
    /// Exclusive lock without waiting.
    fn khor_try_lock(&self) -> Result<(), TryLockError>;
    /// Shared lock without waiting.
    fn khor_try_lock_shared(&self) -> Result<(), TryLockError>;
    /// Release a lock held on this open file.
    fn khor_unlock(&self) -> io::Result<()>;
}

#[cfg(not(target_os = "android"))]
impl FileLockExt for File {
    fn khor_lock(&self) -> io::Result<()> {
        self.lock()
    }

    fn khor_lock_shared(&self) -> io::Result<()> {
        self.lock_shared()
    }

    fn khor_try_lock(&self) -> Result<(), TryLockError> {
        match self.try_lock() {
            Ok(()) => Ok(()),
            Err(std::fs::TryLockError::WouldBlock) => Err(TryLockError::WouldBlock),
            Err(std::fs::TryLockError::Error(error)) => Err(TryLockError::Error(error)),
        }
    }

    fn khor_try_lock_shared(&self) -> Result<(), TryLockError> {
        match self.try_lock_shared() {
            Ok(()) => Ok(()),
            Err(std::fs::TryLockError::WouldBlock) => Err(TryLockError::WouldBlock),
            Err(std::fs::TryLockError::Error(error)) => Err(TryLockError::Error(error)),
        }
    }

    fn khor_unlock(&self) -> io::Result<()> {
        self.unlock()
    }
}

#[cfg(target_os = "android")]
mod android {
    use std::fs::File;
    use std::io;
    use std::os::fd::AsRawFd;

    const LOCK_SH: i32 = 1;
    const LOCK_EX: i32 = 2;
    const LOCK_NB: i32 = 4;
    const LOCK_UN: i32 = 8;

    unsafe extern "C" {
        fn flock(fd: i32, operation: i32) -> i32;
    }

    fn call(file: &File, operation: i32) -> io::Result<()> {
        // SAFETY: `file` owns a live descriptor for the duration of the call.
        let result = unsafe { flock(file.as_raw_fd(), operation) };
        if result == 0 {
            Ok(())
        } else {
            Err(io::Error::last_os_error())
        }
    }

    pub(super) fn lock(file: &File, operation: i32) -> io::Result<()> {
        call(file, operation)
    }

    pub(super) fn try_lock(file: &File, operation: i32) -> Result<(), super::TryLockError> {
        match call(file, operation | LOCK_NB) {
            Ok(()) => Ok(()),
            Err(error) if error.kind() == io::ErrorKind::WouldBlock => {
                Err(super::TryLockError::WouldBlock)
            }
            Err(error) => Err(super::TryLockError::Error(error)),
        }
    }

    pub(super) const SHARED: i32 = LOCK_SH;
    pub(super) const EXCLUSIVE: i32 = LOCK_EX;
    pub(super) const UNLOCK: i32 = LOCK_UN;
}

#[cfg(target_os = "android")]
impl FileLockExt for File {
    fn khor_lock(&self) -> io::Result<()> {
        android::lock(self, android::EXCLUSIVE)
    }

    fn khor_lock_shared(&self) -> io::Result<()> {
        android::lock(self, android::SHARED)
    }

    fn khor_try_lock(&self) -> Result<(), TryLockError> {
        android::try_lock(self, android::EXCLUSIVE)
    }

    fn khor_try_lock_shared(&self) -> Result<(), TryLockError> {
        android::try_lock(self, android::SHARED)
    }

    fn khor_unlock(&self) -> io::Result<()> {
        android::lock(self, android::UNLOCK)
    }
}
