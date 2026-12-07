//! Extracted donor filename identity validation; no direct-RD preparation.
use crate::{
    http::{Error, Result},
    names,
};
use std::sync::LazyLock;
#[derive(Default)]
struct TorrentFile {
    id: i64,
    path: String,
    bytes: i64,
    selected: i32,
}
fn combined_episode_file(path: &str) -> bool {
    static EPISODE: LazyLock<regex::Regex> = LazyLock::new(|| {
        regex::Regex::new(r"(?i)(?:S\d{1,2}\s*E\d{1,3}|\d{1,2}x\d{1,3})").unwrap()
    });
    // Both continuation forms capture separator, marker and number at the same indices,
    // so the codec exception also applies to hyphen-separated tags.
    static SUFFIX: LazyLock<regex::Regex> =
        LazyLock::new(|| regex::Regex::new(r"(?i)^([ ._]*)([Ex])(\d{1,3})\b").unwrap());
    static RANGE: LazyLock<regex::Regex> =
        LazyLock::new(|| regex::Regex::new(r"(?i)^(\s*[-+]\s*)([Ex]?)(\d{1,3})\b").unwrap());
    let mut tokens = EPISODE.find_iter(path);
    let Some(first) = tokens.next() else {
        return false;
    };
    if tokens.next().is_some() {
        return true;
    }
    let tail = &path[first.end()..];
    let Some(suffix) = SUFFIX.captures(tail).or_else(|| RANGE.captures(tail)) else {
        return false;
    };
    let separated_codec = suffix.get(1).is_some_and(|s| !s.as_str().is_empty())
        && suffix
            .get(2)
            .is_some_and(|s| s.as_str().eq_ignore_ascii_case("x"))
        && suffix
            .get(3)
            .is_some_and(|s| matches!(s.as_str(), "264" | "265"));
    !separated_codec
}

fn validate_source_files(files: &[TorrentFile]) -> Result<()> {
    let mut ids = std::collections::HashSet::new();
    if files.len() > 10_000
        || files.iter().any(|f| {
            f.id <= 0
                || !ids.insert(f.id)
                || f.bytes < 0
                || f.path.trim().is_empty()
                || f.path.len() > 4096
                || f.path.chars().any(char::is_control)
                || !matches!(f.selected, 0 | 1)
        })
    {
        return Err(Error::msg("Invalid torrent file list"));
    }
    Ok(())
}
fn basename(path: &str) -> &str {
    path.rsplit(['/', '\\']).next().unwrap_or(path)
}

/// Apply the direct-RD filename identity rules to an RD+ provider's claimed filename.
/// This validates metadata, not the content bytes or a remote torrent's file list.
pub(crate) fn verify_source_filename(
    source: &crate::discovery::Source,
    identity: &crate::discovery::Identity,
    filename: &str,
) -> Result<()> {
    let id = source
        .file_index
        .and_then(|n| i64::try_from(n).ok())
        .and_then(|n| n.checked_add(1))
        .ok_or_else(|| Error::msg("Invalid source file index"))?;
    let files = [TorrentFile {
        id,
        path: filename.to_owned(),
        bytes: 0,
        selected: 1,
    }];
    select_source_file(&files, source, identity).map(|_| ())
}

fn select_source_file<'a>(
    files: &'a [TorrentFile],
    source: &crate::discovery::Source,
    identity: &crate::discovery::Identity,
) -> Result<&'a TorrentFile> {
    validate_source_files(files)?;
    let candidates: Vec<_> = files
        .iter()
        .filter(|f| names::is_video(&f.path) && !names::is_sample(&f.path))
        .filter(|f| {
            let p = names::parse(&f.path);
            let lower = f.path.to_ascii_lowercase();
            // Combined episodes cannot safely share an individual episode resume identity.
            let multi = combined_episode_file(&lower);
            if identity.title.show {
                !multi
                    && p.season == identity.season
                    && p.episode == identity.episode
                    && crate::title_match::key(&p.title)
                        == crate::title_match::key(&identity.title.name)
                    && match (identity.title.year, p.year) {
                        (Some(a), Some(b)) => a.abs_diff(b) <= 1,
                        _ => true,
                    }
            } else {
                p.season == 0
                    && p.episode == 0
                    && crate::title_match::key(&p.title)
                        == crate::title_match::key(&identity.title.name)
                    && match (identity.title.year, p.year) {
                        (Some(a), Some(b)) => a.abs_diff(b) <= 1,
                        _ => true,
                    }
            }
        })
        .collect();
    let f = match source.file_index {
        Some(index) => {
            let id = i64::try_from(index)
                .ok()
                .and_then(|n| n.checked_add(1))
                .ok_or_else(|| Error::msg("Invalid file index"))?;
            candidates.iter().copied().find(|f| f.id == id)
        }
        None if candidates.len() == 1 => candidates.first().copied(),
        None => None,
    }
    .ok_or_else(|| {
        Error::msg("Cannot verify the requested movie/episode file; choose another source")
    })?;
    if let Some(expected) = &source.filename
        && basename(expected) != basename(&f.path)
    {
        return Err(Error::msg(
            "Source filename does not match the torrent file",
        ));
    }
    Ok(f)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::discovery::{Identity, Source, Title};
    fn identity(show: bool) -> Identity {
        Identity {
            title: Title {
                id: 42,
                show,
                name: "Synthetic Film".into(),
                year: Some(2020),
                poster: None,
            },
            imdb: "tt1234567".into(),
            season: 1,
            episode: 1,
        }
    }
    fn source(path: &str) -> Source {
        Source {
            hash: "a".repeat(40),
            file_index: Some(0),
            filename: Some(path.into()),
            label: String::new(),
            conservative: false,
        }
    }
    #[test]
    fn retained_filename_validation_rejects_samples_year_title_and_index_mismatches() {
        for path in [
            "Other.Film.2020.mkv",
            "Synthetic.Film.2010.mkv",
            "Synthetic.Film.2020.sample.mkv",
            "Synthetic.Film.2020.nfo",
            "Synthetic.Film.S01E01.mkv",
        ] {
            assert!(
                verify_source_filename(&source(path), &identity(false), path).is_err(),
                "{path}"
            );
        }
        for year in [2019, 2020, 2021] {
            let path = format!("Synthetic.Film.{year}.mkv");
            assert!(verify_source_filename(&source(&path), &identity(false), &path).is_ok());
        }
        let path = "Synthetic.Film.2020.mkv";
        let mut selected = source(path);
        selected.file_index = None;
        assert!(verify_source_filename(&selected, &identity(false), path).is_err());
        selected.file_index = Some(usize::MAX);
        assert!(verify_source_filename(&selected, &identity(false), path).is_err());
        selected.file_index = Some(0);
        selected.filename = Some("Different.mkv".into());
        assert!(verify_source_filename(&selected, &identity(false), path).is_err());
    }
    #[test]
    fn combined_episode_grammars_never_receive_single_episode_identity() {
        for path in [
            "Synthetic.Film.S01E01E02.mkv",
            "Synthetic.Film.S01E01-E02.mkv",
            "Synthetic.Film.S01E1E2.mkv",
            "Synthetic.Film.1x01-02.mkv",
            "Synthetic.Film.S01E01.S01E02.mkv",
            "Synthetic.Film.S01E01 - S01E02.mkv",
            "Synthetic.Film.1x01.1x02.mkv",
            "Synthetic.Film.1x01.x02.mkv",
            "Synthetic.Film.1x01x02.mkv",
            "Synthetic.Film.S01E01x02.mkv",
        ] {
            assert!(
                verify_source_filename(&source(path), &identity(true), path).is_err(),
                "{path}"
            );
        }
        for episode in ["S01E01", "1x01"] {
            for suffix in [".x02", "-02", "-E02", "-x02", ".E02", "+02"] {
                let path = format!("Synthetic.Film.{episode}{suffix}.mkv");
                assert!(combined_episode_file(&path), "{path}");
                assert!(verify_source_filename(&source(&path), &identity(true), &path).is_err());
            }
            for suffix in [".x264", ".x265", "-x264", "-x265", ".1080p.x264", "-1080p"] {
                let path = format!("Synthetic.Film.{episode}{suffix}.mkv");
                assert!(!combined_episode_file(&path), "{path}");
                assert!(verify_source_filename(&source(&path), &identity(true), &path).is_ok());
            }
        }
    }
}
