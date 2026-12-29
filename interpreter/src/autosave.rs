// Automatic backups with rotation, see docs/adr/0007-autosave.md.
//
// Backup file name: "<Show name>-<6-digit number>.archx", for example "Testshow-000042.archx".
// The number always increases. Characters that file names cannot contain are replaced, see `file_stem`.

use crate::archx::Showfile;
use crate::container::{load_show, save_show, ContainerError};
use std::fs;
use std::path::{Path, PathBuf};

/// The show name as it appears in file names. Without this, "Tour 24/25" would end up in a folder that does not exist
/// and "../x" outside of the autosave folder.
fn file_stem(show_name: &str) -> String {
    let stem: String = show_name
        .chars()
        .map(|c| if c.is_control() || "/\\:*?\"<>|".contains(c) { '_' } else { c })
        .collect();
    if stem.trim().is_empty() { "Show".to_string() } else { stem }
}

/// Read the numeric suffix from a backup file name like "Testshow-000042.archx".
/// Returns `None` when the file name does not belong to this show.
fn autosave_number(file_name: &str, show_name: &str) -> Option<u64> {
    let rest = file_name.strip_prefix(show_name)?.strip_prefix('-')?;
    let digits = rest.strip_suffix(".archx")?;
    // parse() alone would also take "+5", and a shorter number was not written by this program.
    if digits.len() < 6 || !digits.bytes().all(|b| b.is_ascii_digit()) {
        return None;
    }
    digits.parse().ok()
}

/// All backups for this show with their numbers, newest first.
/// If the folder does not exist, the result is empty.
fn numbered_autosaves(dir: &Path, show_name: &str) -> Result<Vec<(u64, PathBuf)>, ContainerError> {
    if !dir.exists() {
        return Ok(Vec::new());
    }
    let show_name = &file_stem(show_name);
    let mut found: Vec<(u64, PathBuf)> = Vec::new();
    for entry in fs::read_dir(dir)? {
        let entry = entry?;
        let name = entry.file_name().to_string_lossy().into_owned();
        if let Some(number) = autosave_number(&name, show_name) {
            found.push((number, entry.path()));
        }
    }
    found.sort_by_key(|(number, _)| std::cmp::Reverse(*number)); // highest number first
    Ok(found)
}

/// Paths to all backups of this show, newest first.
pub fn list_autosaves(dir: &Path, show_name: &str) -> Result<Vec<PathBuf>, ContainerError> {
    let numbered = numbered_autosaves(dir, show_name)?;
    Ok(numbered.into_iter().map(|(_, path)| path).collect())
}

/// Write a new backup with the next higher number and create the directory if it is missing.
/// Returns the path to the new file.
pub fn write_autosave(dir: &Path, show_name: &str, show: &Showfile) -> Result<PathBuf, ContainerError> {
    fs::create_dir_all(dir)?;
    let newest = numbered_autosaves(dir, show_name)?.first().map_or(0, |(n, _)| *n);
    let next = newest
        .checked_add(1)
        .ok_or_else(|| std::io::Error::other("the backup numbers are used up"))?;
    let path = dir.join(format!("{}-{next:06}.archx", file_stem(show_name)));
    save_show(&path, show)?;
    Ok(path)
}

/// Write a backup unless the newest one already holds exactly this show, then keep only the newest `keep`.
/// Returns the new file, or `None` when nothing had changed.
pub fn autosave(dir: &Path, show_name: &str, show: &Showfile, keep: usize) -> Result<Option<PathBuf>, ContainerError> {
    if let Some(newest) = list_autosaves(dir, show_name)?.first() {
        if load_show(newest).is_ok_and(|saved| saved == *show) {
            return Ok(None);
        }
    }
    let path = write_autosave(dir, show_name, show)?;
    prune_autosaves(dir, show_name, keep.max(1))?; // never delete the one just written
    Ok(Some(path))
}

/// Delete all backups for this show except the newest `keep` entries.
pub fn prune_autosaves(dir: &Path, show_name: &str, keep: usize) -> Result<(), ContainerError> {
    let autosaves = numbered_autosaves(dir, show_name)?;

    for backup_tuple in autosaves.iter().skip(keep) {
        let rmfile = &backup_tuple.1;

        std::fs::remove_file(rmfile).map_err(|e| {
            ContainerError::Io(e)
        })?;
    }

    Ok(())
}

/// Load the main file. If it is missing or damaged, use the newest readable autosave.
/// If no readable files are available, return the original main-file error.
///
/// A file from a newer program version is intact. Falling back to an old backup would hide that,
/// and saving it afterwards would destroy the newer show.
pub fn load_with_fallback(main_path: &Path, autosave_dir: &Path, show_name: &str) -> Result<Loaded, ContainerError> {
    let error = match load_show(main_path) {
        Ok(show) => return Ok(Loaded { show, backup: None }),
        Err(e @ ContainerError::UnsupportedVersion(_)) => return Err(e),
        Err(e) => e,
    };
    let backups = list_autosaves(autosave_dir, show_name).unwrap_or_default();
    for path in backups {
        if let Ok(show) = load_show(&path) {
            return Ok(Loaded { show, backup: Some((path, error)) });
        }
    }
    Err(error)
}

/// A loaded show and, if it came from a backup, which one and what was wrong with the main file.
#[derive(Debug)]
pub struct Loaded {
    pub show: Showfile,
    pub backup: Option<(PathBuf, ContainerError)>,
}

#[cfg(test)]
mod tests {
    use super::*;
    use tempfile::tempdir;

    fn show_named(name: &str) -> Showfile {
        Showfile {
            name: name.into(),
            next_patch_id: 1,
            ..Default::default()
        }
    }

    // ----- Write and list -----

    #[test]
    fn first_autosave_is_created_and_loadable() {
        let dir = tempdir().unwrap();
        let path = write_autosave(dir.path(), "Testshow", &show_named("Testshow")).unwrap();

        assert!(path.exists());
        assert_eq!(load_show(&path).unwrap().name, "Testshow");
    }

    #[test]
    fn missing_folder_is_created() {
        let dir = tempdir().unwrap();
        let sub = dir.path().join("autosave"); // does not exist yet

        write_autosave(&sub, "Testshow", &show_named("Testshow")).unwrap();

        assert!(sub.exists());
    }

    #[test]
    fn missing_folder_means_empty_list() {
        let dir = tempdir().unwrap();
        let sub = dir.path().join("does-not-exist");

        assert!(list_autosaves(&sub, "Testshow").unwrap().is_empty());
    }

    #[test]
    fn autosaves_are_listed_newest_first() {
        let dir = tempdir().unwrap();
        for name in ["eins", "zwei", "drei"] {
            write_autosave(dir.path(), "Testshow", &show_named(name)).unwrap();
        }

        let list = list_autosaves(dir.path(), "Testshow").unwrap();

        assert_eq!(list.len(), 3);
        assert_eq!(load_show(&list[0]).unwrap().name, "drei");
        assert_eq!(load_show(&list[2]).unwrap().name, "eins");
    }

    #[test]
    fn autosaves_of_other_shows_are_ignored() {
        let dir = tempdir().unwrap();
        write_autosave(dir.path(), "Testshow", &show_named("a")).unwrap();
        write_autosave(dir.path(), "Andere", &show_named("b")).unwrap();
        write_autosave(dir.path(), "Test", &show_named("c")).unwrap();

        assert_eq!(list_autosaves(dir.path(), "Testshow").unwrap().len(), 1);
        assert_eq!(list_autosaves(dir.path(), "Test").unwrap().len(), 1);
    }

    #[test]
    fn names_with_forbidden_characters_stay_in_the_folder() {
        let dir = tempdir().unwrap();
        for name in ["Tour 24/25", "../raus", ""] {
            let path = write_autosave(dir.path(), name, &show_named(name)).unwrap();

            assert_eq!(path.parent(), Some(dir.path()));
            assert_eq!(list_autosaves(dir.path(), name).unwrap(), vec![path]);
        }
    }

    #[test]
    fn similar_file_names_are_not_backups() {
        assert_eq!(autosave_number("Test-000042.archx", "Test"), Some(42));
        assert_eq!(autosave_number("Test-1000000.archx", "Test"), Some(1_000_000));
        for other in ["Test-+00005.archx", "Test-5.archx", "Test-000005.archx.tmp", "Test-a00005.archx"] {
            assert_eq!(autosave_number(other, "Test"), None, "{other}");
        }
    }

    // ----- Rotation -----

    #[test]
    fn prune_keeps_only_the_newest() {
        let dir = tempdir().unwrap();
        for name in ["eins", "zwei", "drei", "vier", "fuenf"] {
            write_autosave(dir.path(), "Testshow", &show_named(name)).unwrap();
        }

        prune_autosaves(dir.path(), "Testshow", 2).unwrap();

        let list = list_autosaves(dir.path(), "Testshow").unwrap();
        assert_eq!(list.len(), 2);
        assert_eq!(load_show(&list[0]).unwrap().name, "fuenf");
        assert_eq!(load_show(&list[1]).unwrap().name, "vier");
    }

    #[test]
    fn prune_with_fewer_files_than_limit_changes_nothing() {
        let dir = tempdir().unwrap();
        write_autosave(dir.path(), "Testshow", &show_named("eins")).unwrap();
        write_autosave(dir.path(), "Testshow", &show_named("zwei")).unwrap();

        prune_autosaves(dir.path(), "Testshow", 5).unwrap();

        assert_eq!(list_autosaves(dir.path(), "Testshow").unwrap().len(), 2);
    }

    // After deleting old files, numbering must not restart from the beginning.
    #[test]
    fn numbers_keep_growing_after_pruning() {
        let dir = tempdir().unwrap();
        for name in ["eins", "zwei", "drei"] {
            write_autosave(dir.path(), "Testshow", &show_named(name)).unwrap();
        }
        prune_autosaves(dir.path(), "Testshow", 1).unwrap(); // only "drei" remains

        write_autosave(dir.path(), "Testshow", &show_named("vier")).unwrap();

        let list = list_autosaves(dir.path(), "Testshow").unwrap();
        assert_eq!(load_show(&list[0]).unwrap().name, "vier");
        assert_eq!(load_show(&list[1]).unwrap().name, "drei");
    }

    // ----- Recovery -----

    #[test]
    fn healthy_main_file_is_preferred() {
        let dir = tempdir().unwrap();
        let main = dir.path().join("Testshow.archx");
        let autosaves = dir.path().join("autosave");
        save_show(&main, &show_named("Haupt")).unwrap();
        write_autosave(&autosaves, "Testshow", &show_named("Sicherung")).unwrap();

        let show = load_with_fallback(&main, &autosaves, "Testshow").unwrap();

        assert_eq!(show.show.name, "Haupt");
    }

    #[test]
    fn corrupt_main_file_falls_back_to_newest_autosave() {
        let dir = tempdir().unwrap();
        let main = dir.path().join("Testshow.archx");
        let autosaves = dir.path().join("autosave");
        fs::write(&main, b"kaputt").unwrap();
        write_autosave(&autosaves, "Testshow", &show_named("alt")).unwrap();
        write_autosave(&autosaves, "Testshow", &show_named("neu")).unwrap();

        let show = load_with_fallback(&main, &autosaves, "Testshow").unwrap();

        assert_eq!(show.show.name, "neu");
    }

    #[test]
    fn missing_main_file_falls_back_to_autosave() {
        let dir = tempdir().unwrap();
        let main = dir.path().join("gibt-es-nicht.archx");
        let autosaves = dir.path().join("autosave");
        write_autosave(&autosaves, "Testshow", &show_named("Sicherung")).unwrap();

        let show = load_with_fallback(&main, &autosaves, "Testshow").unwrap();

        assert_eq!(show.show.name, "Sicherung");
    }

    #[test]
    fn corrupt_newest_autosave_falls_back_to_the_one_before() {
        let dir = tempdir().unwrap();
        let main = dir.path().join("Testshow.archx");
        let autosaves = dir.path().join("autosave");
        fs::write(&main, b"kaputt").unwrap();
        write_autosave(&autosaves, "Testshow", &show_named("alt")).unwrap();
        write_autosave(&autosaves, "Testshow", &show_named("neu")).unwrap();

        // Corrupt the newest backup.
        let newest = list_autosaves(&autosaves, "Testshow").unwrap().remove(0);
        fs::write(&newest, b"kaputt").unwrap();

        let show = load_with_fallback(&main, &autosaves, "Testshow").unwrap();

        assert_eq!(show.show.name, "alt");
    }

    #[test]
    fn nothing_usable_returns_the_error_of_the_main_file() {
        let dir = tempdir().unwrap();
        let main = dir.path().join("Testshow.archx");
        let autosaves = dir.path().join("autosave");
        fs::write(&main, b"kaputt").unwrap(); // fewer bytes than header, therefore "Truncated"

        let result = load_with_fallback(&main, &autosaves, "Testshow");

        assert!(matches!(result, Err(ContainerError::Truncated)));
    }

    // This used to report "all backups are corrupt" instead of what is wrong with the show itself.
    #[test]
    fn unreadable_backups_do_not_hide_the_error_of_the_main_file() {
        let dir = tempdir().unwrap();
        let main = dir.path().join("missing.archx");
        let backup = write_autosave(dir.path(), "Testshow", &show_named("x")).unwrap();
        fs::write(&backup, b"kaputt").unwrap();

        let result = load_with_fallback(&main, dir.path(), "Testshow");

        assert!(matches!(result, Err(ContainerError::Io(_))));
    }

    #[test]
    fn an_unreadable_backup_folder_does_not_block_a_healthy_show() {
        let dir = tempdir().unwrap();
        let main = dir.path().join("Testshow.archx");
        let not_a_folder = dir.path().join("autosave");
        save_show(&main, &show_named("Haupt")).unwrap();
        fs::write(&not_a_folder, b"").unwrap();

        assert_eq!(load_with_fallback(&main, &not_a_folder, "Testshow").unwrap().show.name, "Haupt");
    }

    #[test]
    fn a_show_from_a_newer_version_is_not_replaced_by_a_backup() {
        let dir = tempdir().unwrap();
        let main = dir.path().join("Testshow.archx");
        save_show(&main, &show_named("neu")).unwrap();
        let mut bytes = fs::read(&main).unwrap();
        bytes[5] = 99;
        fs::write(&main, bytes).unwrap();
        write_autosave(dir.path(), "Testshow", &show_named("alt")).unwrap();

        let result = load_with_fallback(&main, dir.path(), "Testshow");

        assert!(matches!(result, Err(ContainerError::UnsupportedVersion(99))));
    }

    // ----- Backup when changed -----

    #[test]
    fn an_unchanged_show_is_not_saved_again() {
        let dir = tempdir().unwrap();
        assert!(autosave(dir.path(), "T", &show_named("eins"), 5).unwrap().is_some());
        assert!(autosave(dir.path(), "T", &show_named("eins"), 5).unwrap().is_none());
        assert!(autosave(dir.path(), "T", &show_named("zwei"), 5).unwrap().is_some());

        assert_eq!(list_autosaves(dir.path(), "T").unwrap().len(), 2);
    }

    #[test]
    fn autosave_rotates_but_never_deletes_the_new_backup() {
        let dir = tempdir().unwrap();
        for name in ["eins", "zwei", "drei"] {
            autosave(dir.path(), "T", &show_named(name), 0).unwrap();
        }
        let list = list_autosaves(dir.path(), "T").unwrap();
        assert_eq!(list.len(), 1);
        assert_eq!(load_show(&list[0]).unwrap().name, "drei");
    }
}
