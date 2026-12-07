//! Bounded provider hints for source cards; these are not measured media properties.
use regex::Regex;
use std::sync::LazyLock;

#[derive(Clone, Debug, PartialEq, Eq)]
pub(super) struct ReleaseDetails {
    pub(super) resolution: u16,
    pub(super) video: &'static str,
    pub(super) audio: String,
    pub(super) seeders: Option<u32>,
}
impl Default for ReleaseDetails {
    fn default() -> Self {
        Self {
            resolution: 0,
            video: "Unknown",
            audio: "Unknown".into(),
            seeders: None,
        }
    }
}
impl ReleaseDetails {
    pub(super) fn parse(name: &str, title: &str, filename: &str) -> Self {
        let release_title = title.split('👤').next().unwrap_or_default();
        let (resolution, video) = video_hint(filename)
            .or_else(|| video_hint(name))
            .or_else(|| video_hint(release_title))
            .unwrap_or((0, "Unknown"));
        Self {
            resolution,
            video,
            audio: audio_hint(filename)
                .or_else(|| audio_hint(release_title))
                .unwrap_or_else(|| "Unknown".into()),
            seeders: seeders(title),
        }
    }
    pub(super) fn subtitle(&self, episode: Option<(i32, i32)>) -> String {
        let identity = episode
            .map(|(s, e)| format!("S{s:02}/E{e:02}"))
            .unwrap_or_else(|| "Movie".into());
        let seeders = self
            .seeders
            .map(|n| n.to_string())
            .unwrap_or_else(|| "Unknown".into());
        format!(
            "{identity} · Video: {}\nAudio: {} · Seeders: {seeders}",
            self.video, self.audio
        )
    }
}
fn video_hint(text: &str) -> Option<(u16, &'static str)> {
    let mut audio_prefix = false;
    text.split(|c: char| !c.is_ascii_alphanumeric())
        .filter(|word| !word.is_empty())
        .filter_map(|word| {
            let audio_hd = audio_prefix && word.eq_ignore_ascii_case("hd");
            audio_prefix = word.eq_ignore_ascii_case("dts") || word.eq_ignore_ascii_case("true");
            if audio_hd {
                return None;
            }
            Some(match word.to_ascii_lowercase().as_str() {
                "4320p" | "8k" => (4320, "8K"),
                "2160p" | "4k" | "uhd" => (2160, "4K"),
                "1440p" | "qhd" => (1440, "1440p"),
                "1080p" | "fhd" => (1080, "1080p"),
                "1080i" => (1080, "1080i"),
                "720p" => (720, "720p"),
                "hd" => (720, "HD"),
                "576p" => (576, "576p"),
                "480p" => (480, "480p"),
                "sd" => (480, "SD"),
                "360p" => (360, "360p"),
                "240p" => (240, "240p"),
                _ => return None,
            })
        })
        .max_by_key(|(height, _)| *height)
}
static CODECS: LazyLock<Vec<(Regex, &'static str)>> = LazyLock::new(|| {
    [
        (r"true[ ._-]*hd", "TrueHD"),
        (r"dts[ ._-]*hd[ ._-]*ma", "DTS-HD MA"),
        (r"dts[ ._-]*hd", "DTS-HD"),
        (r"dts[ ._:-]*x", "DTS:X"),
        (r"dts", "DTS"),
        (
            r"e[ ._-]*ac[ ._-]*3|ddp|dd\+|dolby[ ._-]*digital[ ._-]*plus",
            "E-AC3",
        ),
        (r"ac[ ._-]*3|dd|dolby[ ._-]*digital", "AC3"),
        (r"flac", "FLAC"),
        (r"aac", "AAC"),
        (r"opus", "Opus"),
        (r"l?pcm", "PCM"),
        (r"mp3", "MP3"),
    ]
    .into_iter()
    .map(|(pattern, label)| {
        (
            Regex::new(&format!("(?i)(?:^|[^a-z0-9])({pattern})(?:$|[^a-z])")).unwrap(),
            label,
        )
    })
    .collect()
});
static CHANNELS: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"(?:1[._]0|2[._]0|5[._]1|6[._]1|7[._]1)(?:[._][24])?").unwrap());
fn audio_hint(text: &str) -> Option<String> {
    let mut codecs = Vec::new();
    for (priority, (pattern, label)) in CODECS.iter().enumerate() {
        for captures in pattern.captures_iter(text) {
            let codec = captures.get(1).unwrap();
            codecs.push((codec.start(), priority, codec.end(), *label));
        }
    }
    codecs.sort_unstable_by_key(|(start, priority, _, _)| (*start, *priority));
    // Keep codec, channels and Atmos within the first named audio track. More
    // specific codec patterns win overlapping matches at the same position.
    let (codec, scope, codec_end) = if let Some(&(start, _, end, label)) = codecs.first() {
        let stop = codecs
            .iter()
            .find(|candidate| candidate.0 >= end)
            .map_or(text.len(), |candidate| candidate.0);
        (Some(label), &text[start..stop], Some(end - start))
    } else {
        (None, text, None)
    };
    let atmos = scope
        .split(|c: char| !c.is_ascii_alphanumeric())
        .any(|s| s.eq_ignore_ascii_case("atmos"));
    if codec.is_none() && !atmos {
        return None;
    }
    let channels = CHANNELS.find_iter(scope).find(|m| {
        let before = &scope[..m.start()];
        let after = &scope[m.end()..];
        if after
            .chars()
            .next()
            .is_some_and(|c| c.is_ascii_alphanumeric())
        {
            return false;
        }
        // A channel count may touch its codec (DDP5.1), but an AVC level such
        // as L5.1 must not be presented as audio channels.
        codec_end == Some(m.start())
            || !before
                .chars()
                .next_back()
                .is_some_and(|c| c.is_ascii_alphanumeric())
    });
    let mut parts = Vec::new();
    if let Some(codec) = codec {
        parts.push(codec.to_string());
    }
    if let Some(channels) = channels {
        parts.push(channels.as_str().replace('_', "."));
    }
    if atmos {
        parts.push("Atmos".into());
    }
    Some(parts.join(" "))
}
fn seeders(title: &str) -> Option<u32> {
    let (_, tail) = title.split_once('👤')?;
    if tail.contains('👤') {
        return None;
    }
    let token = tail
        .trim_start_matches(|c: char| c.is_whitespace() || c == '\u{fe0f}')
        .split_whitespace()
        .next()?;
    if token.len() > 13 {
        return None;
    }
    let groups: Vec<_> = token.split(',').collect();
    if !groups
        .iter()
        .all(|g| !g.is_empty() && g.bytes().all(|b| b.is_ascii_digit()))
        || (groups.len() > 1
            && (!(1..=3).contains(&groups[0].len()) || groups[1..].iter().any(|g| g.len() != 3)))
    {
        return None;
    }
    groups.concat().parse().ok()
}
