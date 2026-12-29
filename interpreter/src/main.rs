// The code generated from schema/showfile.proto; it is produced during the build via build.rs.
pub mod archx {
    include!(concat!(env!("OUT_DIR"), "/archx.rs"));
}

mod autosave;
mod container;

use archx::Showfile;
use prost::Message;
use std::fs;
use std::io::{Read, Write};
use std::path::Path;
use std::process::ExitCode;

const USAGE: &str = "Usage:
  archx-interpreter pack <show.bin> <show.archx>     pack raw Protobuf bytes into a .archx file
  archx-interpreter unpack <show.archx> <show.bin>   unpack a .archx file back into raw bytes
  archx-interpreter info <show.archx>                display the contents of a .archx file

For the master (raw Protobuf bytes on standard input and output):
  archx-interpreter load <show.archx> [<autosave-dir>]          print the show; falls back to the newest readable backup
  archx-interpreter save <show.archx>                           save the show from standard input
  archx-interpreter autosave <show.archx> <autosave-dir> <keep> back up the show from standard input if it has changed";

fn main() -> ExitCode {
    let args: Vec<String> = std::env::args().collect();
    match run(&args) {
        Ok(()) => ExitCode::SUCCESS,
        Err(message) => {
            eprintln!("Error: {message}");
            ExitCode::FAILURE
        }
    }
}

// Select the command based on the first argument.
fn run(args: &[String]) -> Result<(), String> {
    match args.get(1).map(String::as_str) {
        Some("pack") if args.len() == 4 => pack(Path::new(&args[2]), Path::new(&args[3])),
        Some("unpack") if args.len() == 4 => unpack(Path::new(&args[2]), Path::new(&args[3])),
        Some("info") if args.len() == 3 => info(Path::new(&args[2])),
        Some("load") if args.len() == 3 || args.len() == 4 => {
            load(Path::new(&args[2]), args.get(3).map(Path::new), &mut std::io::stdout().lock())
        }
        Some("save") if args.len() == 3 => save(&mut std::io::stdin().lock(), Path::new(&args[2])),
        Some("autosave") if args.len() == 5 => {
            let keep = args[4].parse().map_err(|_| format!("{} is not a number of backups", args[4]))?;
            back_up(&mut std::io::stdin().lock(), Path::new(&args[2]), Path::new(&args[3]), keep)
        }
        _ => Err(USAGE.to_string()),
    }
}

// Pack raw Protobuf bytes (for example exported from Kotlin) into a .archx file.
fn pack(input: &Path, output: &Path) -> Result<(), String> {
    let bytes = fs::read(input)
        .map_err(|e| format!("{} cannot be read: {e}", input.display()))?;
    let show = Showfile::decode(bytes.as_slice())
        .map_err(|e| format!("This is not a valid show: {e}"))?;
    container::save_show(output, &show)
        .map_err(|e| format!("Save failed: {e}"))?;
    println!("{} bytes from {} to {} packed", bytes.len(), input.display(), output.display());
    Ok(())
}

// Unpack a .archx file back to raw Protobuf bytes.
fn unpack(input: &Path, output: &Path) -> Result<(), String> {
    let show = container::load_show(input)
        .map_err(|e| format!("Load failed: {e}"))?;
    let bytes = show.encode_to_vec();
    container::write_atomically(output, &bytes)
        .map_err(|e| format!("{} cannot be written: {e}", output.display()))?;
    println!("{} bytes from {} to {} unpacked", bytes.len(), input.display(), output.display());
    Ok(())
}

// Display the contents of a .archx file.
fn info(path: &Path) -> Result<(), String> {
    let show = container::load_show(path)
        .map_err(|e| format!("Load failed: {e}"))?;
    print!("{}", describe(&show));
    Ok(())
}

// Print a show as raw Protobuf bytes. Standard output carries nothing else; remarks go to standard error.
fn load(path: &Path, autosave_dir: Option<&Path>, output: &mut impl Write) -> Result<(), String> {
    let show = match autosave_dir {
        None => container::load_show(path),
        Some(dir) => autosave::load_with_fallback(path, dir, &backup_name(path)).map(|loaded| {
            if let Some((backup, error)) = &loaded.backup {
                eprintln!("{}: {error}. Using the backup {}", path.display(), backup.display());
            }
            loaded.show
        }),
    }
    .map_err(|e| format!("{} cannot be loaded: {e}", path.display()))?;
    output
        .write_all(&show.encode_to_vec())
        .and_then(|()| output.flush())
        .map_err(|e| format!("The show cannot be passed on: {e}"))
}

fn save(input: &mut impl Read, path: &Path) -> Result<(), String> {
    container::save_show(path, &read_show(input)?)
        .map_err(|e| format!("{} cannot be saved: {e}", path.display()))
}

fn back_up(input: &mut impl Read, path: &Path, autosave_dir: &Path, keep: usize) -> Result<(), String> {
    autosave::autosave(autosave_dir, &backup_name(path), &read_show(input)?, keep)
        .map(|_| ())
        .map_err(|e| format!("The backup in {} failed: {e}", autosave_dir.display()))
}

// Backups are found by the file name, because the name inside a damaged show can no longer be read.
fn backup_name(path: &Path) -> String {
    path.file_stem().unwrap_or_default().to_string_lossy().into_owned()
}

fn read_show(input: &mut impl Read) -> Result<Showfile, String> {
    let mut bytes = Vec::new();
    input.read_to_end(&mut bytes).map_err(|e| format!("The show cannot be read: {e}"))?;
    // Zero bytes are a valid but empty message. They mean that the sender died, not that the show is empty.
    if bytes.is_empty() {
        return Err("No show received, nothing was written".to_string());
    }
    Showfile::decode(bytes.as_slice()).map_err(|e| format!("This is not a valid show: {e}"))
}

/// Describe a show as text. The format is:
///
/// ```text
/// Show: Testshow
/// Typen: 1
/// Patches: 2
/// Patch 1: Par 1 (Universum 1, Adresse 1)
/// Patch 2: Par 2 (Universum 1, Adresse 7)
/// ```
fn describe(show: &Showfile) -> String {
    let mut text = String::new();
    text.push_str(&format!("Show: {}\n", show.name));
    text.push_str(&format!("Typen: {}\n", show.fixture_types.len()));
    text.push_str(&format!("Patches: {}\n", show.patch.len()));

    for patch in &show.patch {
        text.push_str(&format!("Patch {}: {} (Universum {}, Adresse {})\n", patch.id, patch.name, patch.universe, patch.address));
    }
    text
}

#[cfg(test)]
mod tests {
    use super::archx::{Attribute, Precedence};
    use super::*;
    use tempfile::tempdir;

    const GOLDEN_BIN: &str = "../schema/testdata/showfile_example.bin";

    // Read the file written by the Kotlin program and verify the values.
    #[test]
    fn reads_showfile_written_by_kotlin() {
        let bytes = fs::read(GOLDEN_BIN)
            .expect("Test datei missing: run exportToBinary in Kotlin first");
        let show = Showfile::decode(bytes.as_slice()).expect("The bytes are not a valid Showfile");

        assert_eq!(show.name, "Testshow");
        assert_eq!(show.next_patch_id, 3);

        // One type, two patches
        assert_eq!(show.fixture_types.len(), 1);
        assert_eq!(show.patch.len(), 2);
        assert_eq!(show.patch[0].fixture_type_id, show.patch[1].fixture_type_id);
        assert_eq!(show.patch[0].address, 1);
        assert_eq!(show.patch[1].address, 7);

        // The type and its channels
        let typ = &show.fixture_types[0];
        assert_eq!(typ.name, "Platinum Mini TRI-PAR");
        assert_eq!(typ.channel_count, 6);
        assert_eq!(typ.channels.len(), 6);

        let intensity = &typ.channels[0];
        assert_eq!(intensity.offset, 1);
        assert_eq!(intensity.attribute(), Attribute::Intensity);
        assert_eq!(intensity.highlight_value, 255);
        assert_eq!(intensity.precedence(), Precedence::Htp);
    }

    // Packing and unpacking yields the same show again.
    #[test]
    fn pack_then_unpack_keeps_the_show() {
        let dir = tempdir().unwrap();
        let packed = dir.path().join("test.archx");
        let unpacked = dir.path().join("test.bin");

        pack(Path::new(GOLDEN_BIN), &packed).unwrap();
        unpack(&packed, &unpacked).unwrap();

        let original = Showfile::decode(fs::read(GOLDEN_BIN).unwrap().as_slice()).unwrap();
        let result = Showfile::decode(fs::read(&unpacked).unwrap().as_slice()).unwrap();
        assert_eq!(original, result);
    }

    #[test]
    fn pack_rejects_a_file_that_is_not_a_show() {
        let dir = tempdir().unwrap();
        let input = dir.path().join("kein-show.bin");
        fs::write(&input, [0xFFu8; 10]).unwrap();

        assert!(pack(&input, &dir.path().join("out.archx")).is_err());
    }

    #[test]
    fn describe_lists_name_counts_and_patches() {
        let show = Showfile::decode(fs::read(GOLDEN_BIN).unwrap().as_slice()).unwrap();

        let text = describe(&show);

        assert!(text.contains("Show: Testshow"));
        assert!(text.contains("Typen: 1"));
        assert!(text.contains("Patches: 2"));
        assert!(text.contains("Patch 1: Par 1 (Universum 1, Adresse 1)"));
        assert!(text.contains("Patch 2: Par 2 (Universum 1, Adresse 7)"));
        assert!(text.lines().all(|line| line == line.trim_end()));
    }

    // ----- Commands for the master -----

    #[test]
    fn save_and_load_pass_the_show_through() {
        let dir = tempdir().unwrap();
        let path = dir.path().join("show.archx");
        let bytes = fs::read(GOLDEN_BIN).unwrap();

        save(&mut bytes.as_slice(), &path).unwrap();
        let mut output = Vec::new();
        load(&path, None, &mut output).unwrap();

        assert_eq!(Showfile::decode(output.as_slice()), Showfile::decode(bytes.as_slice()));
    }

    #[test]
    fn a_damaged_show_is_loaded_from_its_backup() {
        let dir = tempdir().unwrap();
        let path = dir.path().join("show.archx");
        let backups = dir.path().join("autosave");
        back_up(&mut fs::read(GOLDEN_BIN).unwrap().as_slice(), &path, &backups, 3).unwrap();
        fs::write(&path, b"kaputt").unwrap();

        let mut output = Vec::new();
        load(&path, Some(&backups), &mut output).unwrap();

        assert_eq!(Showfile::decode(output.as_slice()).unwrap().name, "Testshow");
        assert!(load(&path, None, &mut Vec::new()).is_err());
    }

    #[test]
    fn empty_input_never_overwrites_a_show() {
        let dir = tempdir().unwrap();
        let path = dir.path().join("show.archx");
        pack(Path::new(GOLDEN_BIN), &path).unwrap();

        assert!(save(&mut [].as_slice(), &path).is_err());

        assert_eq!(container::load_show(&path).unwrap().name, "Testshow");
    }
}
