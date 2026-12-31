use crate::protocol::{
    classify_file, guess_mime, is_dotfile_name, DirectoryListing, FileCategory, FileEntry,
};
use std::fs;
use std::path::{Path, PathBuf};
use std::time::UNIX_EPOCH;

/// Strips Windows extended-length path prefixes (`\\?\` and `\\?\UNC\`) for clean UI display.
pub fn clean_display_path(raw: &str) -> String {
    if let Some(rest) = raw.strip_prefix(r"\\?\UNC\") {
        return format!(r"\\{rest}");
    }
    if let Some(rest) = raw.strip_prefix(r"\\?\") {
        return rest.to_string();
    }
    raw.to_string()
}

/// Checks whether a path entry is hidden on the current OS (dotfiles on all platforms + FILE_ATTRIBUTE_HIDDEN on Windows).
pub fn is_hidden_entry(name: &str, metadata: &fs::Metadata) -> bool {
    if is_dotfile_name(name) {
        return true;
    }
    #[cfg(windows)]
    {
        use std::os::windows::fs::MetadataExt;
        const FILE_ATTRIBUTE_HIDDEN: u32 = 0x2;
        return (metadata.file_attributes() & FILE_ATTRIBUTE_HIDDEN) != 0;
    }
    #[cfg(not(windows))]
    {
        let _ = metadata;
        false
    }
}

/// Lists directory contents including hidden `.` dotfiles when `show_hidden` is true.
pub fn list_directory(
    dir_path: &Path,
    show_hidden: bool,
    category_filter: Option<FileCategory>,
) -> std::io::Result<DirectoryListing> {
    let canonical = if dir_path.exists() {
        dir_path.canonicalize().unwrap_or_else(|_| dir_path.to_path_buf())
    } else {
        return Err(std::io::Error::new(
            std::io::ErrorKind::NotFound,
            format!("Directory not found: {}", clean_display_path(&dir_path.to_string_lossy())),
        ));
    };

    let mut entries = Vec::new();
    for item in fs::read_dir(&canonical)? {
        let item = match item {
            Ok(i) => i,
            Err(_) => continue,
        };
        let path = item.path();
        let name = item.file_name().to_string_lossy().to_string();
        let meta = match item.metadata() {
            Ok(m) => m,
            Err(_) => continue,
        };

        let hidden = is_hidden_entry(&name, &meta);
        if hidden && !show_hidden {
            continue;
        }

        let is_dir = meta.is_dir();
        let category = if is_dir {
            if hidden {
                FileCategory::Hidden
            } else {
                FileCategory::All
            }
        } else {
            classify_file(&name, hidden)
        };

        if let Some(ref filter) = category_filter {
            if *filter != FileCategory::All && !is_dir {
                match filter {
                    FileCategory::Hidden if !hidden => continue,
                    other if *other != FileCategory::Hidden && category != *other => continue,
                    _ => {}
                }
            }
        }

        let modified_ms = meta
            .modified()
            .ok()
            .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
            .map(|d| d.as_millis() as u64)
            .unwrap_or(0);

        entries.push(FileEntry {
            mime_type: if is_dir {
                "inode/directory".to_string()
            } else {
                guess_mime(&name).to_string()
            },
            name,
            path: clean_display_path(&path.to_string_lossy()),
            is_dir,
            is_hidden: hidden,
            category,
            size_bytes: if is_dir { 0 } else { meta.len() },
            modified_ms,
        });
    }

    entries.sort_by(|a, b| {
        b.is_dir
            .cmp(&a.is_dir)
            .then_with(|| a.name.to_lowercase().cmp(&b.name.to_lowercase()))
    });

    let parent = canonical
        .parent()
        .map(|p| clean_display_path(&p.to_string_lossy()));
    Ok(DirectoryListing {
        path: clean_display_path(&canonical.to_string_lossy()),
        parent,
        show_hidden,
        entries,
    })
}

/// Ensures target upload filenames cannot escape the destination directory while preserving dotfiles (e.g. `.nomedia`).
pub fn sanitize_filename(raw: &str) -> String {
    let base = Path::new(raw)
        .file_name()
        .and_then(|n| n.to_str())
        .unwrap_or("transfer.bin")
        .trim();
    if base.is_empty() || base == "." || base == ".." {
        "transfer.bin".to_string()
    } else {
        base.to_string()
    }
}

pub fn default_receive_dir() -> PathBuf {
    #[cfg(windows)]
    {
        if let Ok(profile) = std::env::var("USERPROFILE") {
            return PathBuf::from(profile).join("Downloads").join("LinkPulse");
        }
    }
    if let Ok(home) = std::env::var("HOME") {
        return PathBuf::from(home).join("Downloads").join("LinkPulse");
    }
    std::env::current_dir().unwrap_or_else(|_| PathBuf::from("."))
}

/// Computes a streaming SHA-256 digest without buffering the entire file in RAM.
pub fn sha256_file(path: &Path) -> std::io::Result<String> {
    use sha2::{Digest, Sha256};
    use std::io::Read;
    let mut file = fs::File::open(path)?;
    let mut hasher = Sha256::new();
    let mut buf = [0u8; 64 * 1024];
    loop {
        let n = file.read(&mut buf)?;
        if n == 0 {
            break;
        }
        hasher.update(&buf[..n]);
    }
    Ok(hex::encode(hasher.finalize()))
}
