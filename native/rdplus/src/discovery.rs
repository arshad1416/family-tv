//! Donor data types and bounded pure source parser; no TMDB or direct-RD requests.
use crate::http::{Error, Result};
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::collections::HashSet;
use std::sync::Arc;
pub const MAX_SOURCES: usize = 40;
pub const TORRENTIO: &str = "https://torrentio.strem.fun";
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Title {
    pub id: u64,
    pub show: bool,
    pub name: String,
    pub year: Option<i32>,
    pub poster: Option<String>,
}
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Identity {
    pub title: Title,
    pub imdb: String,
    pub season: i32,
    pub episode: i32,
}
impl Identity {
    pub fn stream_id(&self) -> String {
        if self.title.show {
            format!("{}:{}:{}", self.imdb, self.season, self.episode)
        } else {
            self.imdb.clone()
        }
    }
}
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct Source {
    pub hash: String,
    /// Torrentio's zero-based torrent index. This is NOT a Real-Debrid file id.
    pub file_index: Option<usize>,
    pub filename: Option<String>,
    pub label: String,
    pub conservative: bool,
}
#[derive(Clone, Debug, Default)]
pub struct Cancel(Arc<(std::sync::Mutex<bool>, std::sync::Condvar)>);
impl Cancel {
    #[cfg(test)]
    pub fn cancel(&self) {
        let (lock, wake) = &*self.0;
        *lock.lock().unwrap_or_else(|e| e.into_inner()) = true;
        wake.notify_all();
    }
    pub fn check(&self) -> Result<()> {
        if *self.0.0.lock().unwrap_or_else(|e| e.into_inner()) {
            Err(Error::msg("Cancelled"))
        } else {
            Ok(())
        }
    }
}

pub fn valid_imdb(s: &str) -> bool {
    s.strip_prefix("tt")
        .is_some_and(|n| (7..=10).contains(&n.len()) && n.bytes().all(|b| b.is_ascii_digit()))
}
pub fn valid_hash(s: &str) -> bool {
    s.len() == 40 && s.bytes().all(|b| b.is_ascii_hexdigit())
}

pub fn safe_https(s: &str) -> bool {
    if s.len() > 8192 || s.contains('#') || s.chars().any(char::is_control) {
        return false;
    }
    let Ok(uri) = s.parse::<ureq::http::Uri>() else {
        return false;
    };
    uri.scheme_str() == Some("https")
        && uri
            .authority()
            .is_some_and(|a| !a.host().is_empty() && !a.as_str().contains('@'))
}
pub fn parse_sources(v: &Value) -> Vec<Source> {
    let mut seen = HashSet::new();
    let mut out: Vec<_> = v["streams"]
        .as_array()
        .into_iter()
        .flatten()
        .take(500)
        .filter_map(|s| {
            let hash = s["infoHash"].as_str()?.to_ascii_lowercase();
            if !valid_hash(&hash) {
                return None;
            }
            let file_index = match s.get("fileIdx") {
                None | Some(Value::Null) => None,
                Some(v) => Some(usize::try_from(v.as_u64()?).ok().filter(|n| *n < 100_000)?),
            };
            if !seen.insert((hash.clone(), file_index)) {
                return None;
            }
            let text = format!(
                "{} {}",
                s["name"].as_str().unwrap_or("Source"),
                s["title"].as_str().unwrap_or("")
            );
            let lower = text.to_ascii_lowercase();
            // Name-based hints, not hardware detection. Unknown/advanced sources remain manual.
            let advanced = [
                "2160",
                "4k",
                "uhd",
                "hdr",
                "dolby vision",
                " dv ",
                "hevc",
                "x265",
                "h265",
                "h.265",
                "av1",
                "10bit",
                "10-bit",
                "remux",
            ]
            .iter()
            .any(|t| lower.contains(t));
            let conservative = !advanced
                && (lower.contains("1080") || lower.contains("720"))
                && ["x264", "h264", "h.264", "avc"]
                    .iter()
                    .any(|t| lower.contains(t));
            let filename = s["behaviorHints"]["filename"]
                .as_str()
                .filter(|s| s.len() < 1024)
                .map(str::to_owned);
            let label: String = format!(
                "RD availability unverified · {} · {}",
                if conservative {
                    "AVC / SDR preference"
                } else {
                    "Compatibility not verified"
                },
                text
            )
            .chars()
            .filter(|c| !c.is_control() || *c == '\n')
            .take(320)
            .collect();
            Some(Source {
                hash,
                file_index,
                filename,
                conservative,
                label,
            })
        })
        .collect();
    out.sort_by_key(|s| !s.conservative);
    out.truncate(MAX_SOURCES);
    out
}
