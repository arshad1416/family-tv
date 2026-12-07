//! Configured Torrentio RD+ resolution. Credential-bearing URLs never leave this module.
mod release_details;
use release_details::ReleaseDetails;

use crate::discovery::{self, Cancel, Identity, Source, TORRENTIO};
use crate::http::{Error, Result};
use percent_encoding::{NON_ALPHANUMERIC, percent_decode_str, utf8_percent_encode};
use serde_json::{Value, json};
use std::collections::HashSet;
use std::time::Duration;

/// Only validated nonsecret selection metadata crosses the worker/UI boundary.
#[derive(Clone, Debug, PartialEq, Eq)]
struct CachedSource {
    source: Source,
    details: ReleaseDetails,
}
impl CachedSource {
    #[cfg(test)]
    fn source(&self) -> &Source {
        &self.source
    }
    /// Compact release row for the manually selected title or episode.
    pub fn menu_label(&self, identity: &Identity) -> String {
        let filename = self.source.filename.as_deref().unwrap_or("Cached release");
        let episode = identity
            .title
            .show
            .then_some((identity.season, identity.episode));
        format!("{filename}\n{}", self.details.subtitle(episode))
    }
}

fn sources(
    key: &str,
    identity: &Identity,
    cancel: &Cancel,
    verify: impl Fn() -> Result<()>,
) -> Result<Vec<CachedSource>> {
    sources_at(TORRENTIO, key, identity, cancel, verify)
}
fn resolve(
    key: &str,
    source: &CachedSource,
    identity: &Identity,
    cancel: &Cancel,
    verify: impl Fn() -> Result<()>,
) -> Result<String> {
    resolve_at(TORRENTIO, key, source, identity, cancel, verify)
}
fn agent() -> ureq::Agent {
    ureq::Agent::config_builder()
        .timeout_connect(Some(Duration::from_secs(10)))
        .timeout_global(Some(Duration::from_secs(75)))
        .max_redirects(0)
        .proxy(None)
        .http_status_as_error(false)
        .user_agent("FamilyTV-Stremio-Lab RD+ resolver")
        .build()
        .into()
}
fn validate(key: &str, identity: &Identity) -> Result<()> {
    // Torrentio splits decoded configuration on | and =. Do not reinterpret arbitrary
    // editor punctuation as configuration. This restriction applies only to configured RD+.
    if !(16..=512).contains(&key.len()) || !key.bytes().all(|b| b.is_ascii_alphanumeric()) {
        return Err(Error::msg(
            "Torrentio RD+ needs an alphanumeric RD API key. Check the profile key in Settings or choose IPTV.",
        ));
    }
    if !discovery::valid_imdb(&identity.imdb)
        || (identity.title.show && (identity.season < 0 || identity.episode <= 0))
    {
        return Err(Error::msg("Invalid title identity"));
    }
    Ok(())
}
fn sources_at(
    base: &str,
    key: &str,
    identity: &Identity,
    cancel: &Cancel,
    verify: impl Fn() -> Result<()>,
) -> Result<Vec<CachedSource>> {
    validate(key, identity)?;
    cancel.check()?;
    verify()?;
    cancel.check()?;
    let url = format!(
        "{base}/realdebrid={key}/stream/{}/{}.json",
        if identity.title.show {
            "series"
        } else {
            "movie"
        },
        identity.stream_id()
    );
    let mut response = agent()
        .get(&url)
        .header("Accept", "application/json")
        .call()
        .map_err(|_| {
            Error::msg("Torrentio RD+ discovery is unavailable. Try again later or choose IPTV.")
        })?;
    let status = response.status().as_u16();
    cancel.check()?;
    verify()?;
    cancel.check()?;
    if status != 200 {
        return Err(provider_status(status));
    }
    let body = response
        .body_mut()
        .with_config()
        .limit(2 * 1024 * 1024)
        .read_to_string()
        .map_err(|_| Error::msg("Torrentio RD+ response was unreadable or too large"))?;
    cancel.check()?;
    verify()?;
    cancel.check()?;
    let value = serde_json::from_str(&body)
        .map_err(|_| Error::msg("Torrentio RD+ returned unreadable source data"))?;
    Ok(parse_sources(&value, key, identity))
}
fn provider_status(status: u16) -> Error {
    if status == 451 {
        return Error::ProviderBlocked;
    }
    // Never format a ureq error, response body, Location or secret endpoint.
    Error::msg(format!(
        "Torrentio RD+ returned HTTP {status}. No automatic retry. Check the account or choose IPTV."
    ))
}
fn decode(component: &str) -> Option<String> {
    let bytes = component.as_bytes();
    for (i, b) in bytes.iter().enumerate() {
        if *b == b'%'
            && (i + 2 >= bytes.len()
                || !bytes[i + 1].is_ascii_hexdigit()
                || !bytes[i + 2].is_ascii_hexdigit())
        {
            return None;
        }
    }
    percent_decode_str(component)
        .decode_utf8()
        .ok()
        .map(|s| s.into_owned())
}
fn secret_in(text: &str, key: &str) -> bool {
    let key = key.to_ascii_lowercase();
    // Secret detection must tolerate malformed unrelated escapes. Rendering also strips
    // controls: scan across separators so normalization cannot reconstruct a hidden key.
    let decoded = percent_decode_str(text).decode_utf8_lossy();
    [text, decoded.as_ref()].into_iter().any(|value| {
        let lower = value.to_ascii_lowercase();
        let compact: String = lower
            .chars()
            .filter(|c| c.is_ascii_alphanumeric())
            .collect();
        compact.contains(&key)
            || lower.contains("/resolve/realdebrid/")
            || lower.contains("realdebrid=")
    })
}
fn filename_ok(filename: &str, key: &str) -> bool {
    !filename.is_empty()
        && filename.len() < 1024
        && !filename.contains(['/', '\\'])
        && !filename.chars().any(char::is_control)
        && !secret_in(filename, key)
}
fn parse_sources(value: &Value, key: &str, identity: &Identity) -> Vec<CachedSource> {
    let mut seen = HashSet::new();
    let mut out = Vec::new();
    for stream in value["streams"].as_array().into_iter().flatten().take(500) {
        let Some(name) = stream["name"].as_str().filter(|s| s.starts_with("[RD+]")) else {
            continue;
        };
        let Some(url) = stream["url"].as_str().filter(|s| discovery::safe_https(s)) else {
            continue;
        };
        let Ok(uri) = url.parse::<ureq::http::Uri>() else {
            continue;
        };
        if uri
            .authority()
            .is_none_or(|a| a.as_str() != "torrentio.strem.fun")
            || uri.query().is_some()
        {
            continue;
        }
        let parts: Vec<_> = uri.path().split('/').collect();
        if !(7..=8).contains(&parts.len())
            || parts[1] != "resolve"
            || parts[2] != "realdebrid"
            || decode(parts[3]).as_deref() != Some(key)
            || !discovery::valid_hash(parts[4])
            || parts[5] != "null"
        {
            continue;
        }
        let Ok(index) = parts[6].parse::<usize>() else {
            continue;
        };
        if index >= 100_000 || !parts[6].bytes().all(|b| b.is_ascii_digit()) {
            continue;
        }
        let route_filename = parts.get(7).and_then(|s| decode(s));
        let filename = match stream["behaviorHints"]["filename"].as_str() {
            Some(filename) => filename.to_string(),
            None => match &route_filename {
                Some(filename) => filename.clone(),
                None => continue,
            },
        };
        if !filename_ok(&filename, key)
            || (parts.len() == 8 && route_filename.as_deref() != Some(&filename))
        {
            continue;
        }
        let title = stream["title"].as_str().unwrap_or("");
        // Successful JSON is untrusted too. Do not retain reflected keys/URLs in Debug/UI.
        if name.len() > 256 || title.len() > 4096 || secret_in(name, key) || secret_in(title, key) {
            continue;
        }
        let hash = parts[4].to_ascii_lowercase();
        let synthetic = json!({"streams":[{"infoHash": hash,"fileIdx":index,"name":name,"title":title,"behaviorHints":{"filename":filename}}]});
        let Some(mut source) = discovery::parse_sources(&synthetic).pop() else {
            continue;
        };
        if crate::filename::verify_source_filename(&source, identity, &filename).is_err() {
            continue;
        }
        if !seen.insert((source.hash.clone(), index)) {
            continue;
        }
        source.label = source.label.replacen(
            "RD availability unverified",
            "[RD+] cached listing · availability rechecked on selection",
            1,
        );
        // Check the actual retained representation after all formatting/normalization.
        if [&source.hash, &source.label, &filename]
            .into_iter()
            .any(|s| secret_in(s, key))
        {
            continue;
        }
        let details = ReleaseDetails::parse(name, title, &filename);
        let cached = CachedSource { source, details };
        if secret_in(&cached.menu_label(identity), key) {
            continue;
        }
        out.push(cached);
    }
    // Stable sort preserves provider order for equal resolutions; rank before the cap.
    out.sort_by_key(|s| std::cmp::Reverse(s.details.resolution));
    out.truncate(discovery::MAX_SOURCES);
    out
}
fn resolve_at(
    base: &str,
    key: &str,
    source: &CachedSource,
    identity: &Identity,
    cancel: &Cancel,
    verify: impl Fn() -> Result<()>,
) -> Result<String> {
    validate(key, identity)?;
    let source = &source.source;
    let filename = source
        .filename
        .as_deref()
        .filter(|s| filename_ok(s, key))
        .ok_or_else(|| {
            Error::msg("RD+ source filename is unavailable. Choose the release again.")
        })?;
    let index = source
        .file_index
        .filter(|n| *n < 100_000)
        .ok_or_else(|| Error::msg("RD+ source file index is invalid"))?;
    if !discovery::valid_hash(&source.hash) {
        return Err(Error::msg("RD+ source hash is invalid"));
    }
    crate::filename::verify_source_filename(source, identity, filename)?;
    cancel.check()?;
    verify()?;
    cancel.check()?;
    let url = format!(
        "{base}/resolve/realdebrid/{key}/{}/null/{index}/{}",
        source.hash,
        utf8_percent_encode(filename, NON_ALPHANUMERIC)
    );
    let response = agent().get(&url).call().map_err(|_| {
        Error::msg("Torrentio RD+ resolution is unavailable. Choose the release again or use IPTV.")
    })?;
    cancel.check()?;
    verify()?;
    cancel.check()?;
    if response.status().as_u16() != 302 {
        return Err(provider_status(response.status().as_u16()));
    }
    let location = response
        .headers()
        .get("Location")
        .and_then(|v| v.to_str().ok())
        .ok_or_else(|| Error::msg("Torrentio RD+ did not return a media address"))?;
    if let Some(error) = static_error(location) {
        return Err(error);
    }
    if !media_url_ok(location, key, filename) {
        return Err(Error::msg(
            "Torrentio RD+ returned an unverified media address or a different filename. Choose another release or IPTV.",
        ));
    }
    Ok(location.to_string())
}
fn media_url_ok(url: &str, key: &str, filename: &str) -> bool {
    if !discovery::safe_https(url) || secret_in(url, key) {
        return false;
    }
    let Ok(uri) = url.parse::<ureq::http::Uri>() else {
        return false;
    };
    let Some(authority) = uri.authority() else {
        return false;
    };
    let host = authority.host().to_ascii_lowercase();
    // port_u16() returns None for both missing and malformed explicit ports.
    // Compare the full authority so malformed, empty, or encoded ports fail closed.
    let exact_authority = authority.as_str().eq_ignore_ascii_case(&host)
        || authority
            .as_str()
            .eq_ignore_ascii_case(&format!("{host}:443"));
    if !(host == "download.real-debrid.com" || host.ends_with(".download.real-debrid.com"))
        || !exact_authority
    {
        return false;
    }
    uri.path().rsplit('/').next().and_then(decode).as_deref() == Some(filename)
}
fn static_error(url: &str) -> Option<Error> {
    let uri = url.parse::<ureq::http::Uri>().ok()?;
    if uri.scheme_str() != Some("https") || uri.authority()?.as_str() != "torrentio.strem.fun" {
        return None;
    }
    let message = match uri.path() {
        "/videos/failed_infringement_v3.mp4" => return Some(Error::ProviderBlocked),
        "/videos/failed_access_v3.mp4" | "/videos/blocked_access_v2.mp4" => {
            "Torrentio reports an RD account/key access problem. Check the account or use IPTV."
        }
        "/videos/downloading_v3.mp4" => {
            "Torrentio reports this source is still downloading. Choose another cached release or try again later."
        }
        p if p.starts_with("/videos/") => {
            "Torrentio could not resolve this cached source. Choose another release or IPTV."
        }
        _ => return None,
    };
    Some(Error::msg(message))
}

/// Bridge serialization contains only retained nonsecret donor metadata.
pub(crate) fn list_json(
    key: &str,
    identity: &Identity,
    verify: impl Fn() -> Result<()>,
) -> Result<String> {
    let items: Vec<_> = sources(key, identity, &Cancel::default(), &verify)?
        .into_iter()
        .map(|cached| {
            json!({"filename":cached.source.filename,"selection":cached.source,
            "season":identity.season,"episode":identity.episode,
            "resolution":cached.details.resolution,"video":cached.details.video,
            "audio":cached.details.audio,"seeders":cached.details.seeders})
        })
        .collect();
    verify()?;
    Ok(json!({"ok":true,"items":items}).to_string())
}
pub(crate) fn resolve_selection(
    key: &str,
    source: Source,
    identity: &Identity,
    verify: impl Fn() -> Result<()>,
) -> Result<String> {
    let cached = CachedSource {
        source,
        details: ReleaseDetails::default(),
    };
    let url = resolve(key, &cached, identity, &Cancel::default(), &verify)?;
    verify()?;
    Ok(json!({"ok":true,"url":url}).to_string())
}
include!("rd_plus_tests.rs");
