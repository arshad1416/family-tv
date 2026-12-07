//! Reading a release name ("Northern.Lights.S01E04.1080p.WEB-DL.x264-GRP.mkv",
//! "The Last Convoy (2023) 2160p.mkv") for its title, year, season, episode, picture height and
//! sound, so a file in the Real-Debrid account can be matched with a catalog title. Pure functions.

use std::sync::LazyLock;

use regex::Regex;

/// What a release name says about itself. Season and episode are 0 when the name has none.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct FileName {
    pub title: String,
    pub year: Option<i32>,
    pub season: i32,
    pub episode: i32,
    /// Picture height from "1080p", "4K"…; 0 when the name doesn't say.
    pub height: i32,
    /// The name says the sound is surround ([surround]).
    pub surround: bool,
}

const VIDEO: &[&str] = &[
    "mkv", "mp4", "m4v", "avi", "mov", "ts", "m2ts", "webm", "wmv", "mpg", "mpeg",
];

static LEADING_JUNK: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"(?i)^\s*(?:\[[^\]]*\]|www\.[a-z0-9-]+\.[a-z]{2,4})\s*-?\s*").unwrap()
});
static YEAR_IN_BRACKETS: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"[(\[]\s*((?:19|20)[0-9]{2})\s*[)\]]").unwrap());
static EPISODE: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"(?i)\bS(\d{1,2}) ?E(\d{1,3})(?:-?E\d{1,3})*\b").unwrap());
static CROSS: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"(?i)\b(\d{1,2})x(\d{2,3})\b").unwrap());
static SEASON: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"(?i)\b(?:S(\d{1,2})|Season ?(\d{1,2}))\b").unwrap());
static EPISODE_ONLY: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"(?i)\b(?:E|Ep|Episode) ?(\d{1,3})\b").unwrap());
static YEAR: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"\b((?:19|20)[0-9]{2})\b").unwrap());
static HEIGHT: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"(?i)\b(2160|1080|720|576|480)[pi]\b").unwrap());
static UHD: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"(?i)\b(?:4k|uhd)\b").unwrap());
static TAGS: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(
        r"(?i)\b(?:complete|web ?dl|web ?rip|web|blu ?ray|bdrip|brrip|dvdrip|hdtv|hdrip|x26[45]|h ?26[45]|hevc|avc|remux|proper|repack|multi|dual|internal|extended|unrated|imax|hdr|dv|10bit)\b|[\[(]",
    )
    .unwrap()
});
// Surround sound: "Atmos", "TrueHD", "DTS-HD", "DDP5.1", "AAC5.1", "7.1" (the Kotlin app's rule,
// its look-arounds written as a neighbouring character or the end).
static SURROUND: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"(?i)(?:^|[^a-z])(?:atmos|truehd|dts|ddp|dd\+|e-?ac-?3|ac-?3)(?:[^a-z]|$)|(?:^|\D)[57][. ]1(?:\D|$)")
        .unwrap()
});
static SAMPLE: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"(?i)(?:^|[/ ._-])(?:sample|trailer|featurettes?|extras)(?:[/ ._-]|$)").unwrap()
});

/// A video file by its extension.
pub fn is_video(path: &str) -> bool {
    extension(path).is_some_and(|e| VIDEO.contains(&e.to_ascii_lowercase().as_str()))
}

/// A sample, trailer or extra rather than the film or episode itself.
pub fn is_sample(path: &str) -> bool {
    SAMPLE.is_match(path)
}

/// Whether the name says the sound is surround (5.1, 7.1, Atmos…).
pub fn surround(name: &str) -> bool {
    SURROUND.is_match(name)
}

fn extension(path: &str) -> Option<&str> {
    let name = path.rsplit(['/', '\\']).next().unwrap_or(path);
    name.rsplit_once('.')
        .map(|(_, e)| e)
        .filter(|e| !e.is_empty() && e.len() <= 4)
}

/// Reads a file or torrent name. Folders in a path are ignored, and so is a video extension.
pub fn parse(raw: &str) -> FileName {
    let mut name = raw.rsplit(['/', '\\']).next().unwrap_or(raw);
    if is_video(name)
        && let Some((stem, _)) = name.rsplit_once('.')
    {
        name = stem;
    }
    let text = name.replace(['.', '_'], " ");
    let text = LEADING_JUNK.replace(&text, "");
    let text = YEAR_IN_BRACKETS.replace_all(&text, " $1 ");
    let text: &str = &text;

    let (mut season, mut episode) = (0, 0);
    let mut cut = text.len();
    let mut cut_at = |start: usize| cut = cut.min(start);
    if let Some(c) = EPISODE.captures(text).or_else(|| CROSS.captures(text)) {
        season = c[1].parse().unwrap_or(0);
        episode = c[2].parse().unwrap_or(0);
        cut_at(c.get(0).unwrap().start());
    } else {
        if let Some(c) = SEASON.captures(text) {
            season = c
                .get(1)
                .or(c.get(2))
                .and_then(|m| m.as_str().parse().ok())
                .unwrap_or(0);
            cut_at(c.get(0).unwrap().start());
        }
        if let Some(c) = EPISODE_ONLY.captures(text) {
            episode = c[1].parse().unwrap_or(0);
            cut_at(c.get(0).unwrap().start());
        }
    }
    let mut height = 0;
    if let Some(c) = HEIGHT.captures(text) {
        height = c[1].parse().unwrap_or(0);
        cut_at(c.get(0).unwrap().start());
    }
    if let Some(m) = UHD.find(text) {
        height = height.max(2160);
        cut_at(m.start());
    }
    if let Some(m) = TAGS.find(text) {
        cut_at(m.start());
    }
    // The last year before the tags, unless the name starts with it ("1917 2019", "2001 A Space
    // Odyssey 1968", "Blade Runner 2049 2017").
    let head = &text[..cut];
    let year = YEAR
        .captures_iter(head)
        .filter(|c| c.get(0).unwrap().start() > 0)
        .last();
    let (title, year) = match year {
        Some(c) => (&head[..c.get(0).unwrap().start()], c[1].parse().ok()),
        None => (head, None),
    };
    FileName {
        title: clean(title),
        year,
        season,
        episode,
        height,
        surround: surround(name),
    }
}

fn clean(title: &str) -> String {
    let t = title.split_whitespace().collect::<Vec<_>>().join(" ");
    t.trim_matches(|c: char| c.is_whitespace() || matches!(c, '-' | '–' | ':' | ',' | '+'))
        .to_string()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn p(title: &str, year: Option<i32>, season: i32, episode: i32, height: i32) -> FileName {
        FileName {
            title: title.into(),
            year,
            season,
            episode,
            height,
            surround: false,
        }
    }

    #[test]
    fn reads_episode_names() {
        assert_eq!(
            parse("Northern.Lights.S01E04.1080p.WEB-DL.x264-GRP.mkv"),
            p("Northern Lights", None, 1, 4, 1080)
        );
        assert_eq!(
            parse("The Office US S02E04 720p HDTV.mkv"),
            p("The Office US", None, 2, 4, 720)
        );
        assert_eq!(
            parse("Breaking Bad - 1x04 - Cancer Man.avi"),
            p("Breaking Bad", None, 1, 4, 0)
        );
        assert_eq!(
            parse("Doctor.Who.2005.S03E01E02.1080p.mkv"),
            p("Doctor Who", Some(2005), 3, 1, 1080)
        );
        assert_eq!(
            parse("Show Name (2019) S01 E02 [1080p].mp4"),
            p("Show Name", Some(2019), 1, 2, 1080)
        );
    }

    #[test]
    fn reads_movie_names() {
        assert_eq!(
            parse("The.Last.Convoy.2023.1080p.BluRay.x264.mkv"),
            p("The Last Convoy", Some(2023), 0, 0, 1080)
        );
        assert_eq!(
            parse("Dune Part Two (2024) 4K HDR.mkv"),
            p("Dune Part Two", Some(2024), 0, 0, 2160)
        );
        assert_eq!(
            parse("1917.2019.2160p.UHD.mkv"),
            p("1917", Some(2019), 0, 0, 2160)
        );
        assert_eq!(
            parse("2001.A.Space.Odyssey.1968.1080p.mkv"),
            p("2001 A Space Odyssey", Some(1968), 0, 0, 1080)
        );
        assert_eq!(
            parse("Blade.Runner.2049.2017.720p.mkv"),
            p("Blade Runner 2049", Some(2017), 0, 0, 720)
        );
        assert_eq!(
            parse("[TGx] Glass Harbor 2022 WEBRip.mp4"),
            p("Glass Harbor", Some(2022), 0, 0, 0)
        );
        assert_eq!(
            parse("Movies/Cold Front.mkv"),
            p("Cold Front", None, 0, 0, 0)
        );
    }

    #[test]
    fn hears_surround_sound() {
        assert!(surround("Dune.Part.Two.2024.2160p.WEB-DL.DDP5.1.Atmos.mkv"));
        assert!(surround("The.Last.Convoy.2023.1080p.BluRay.DTS-HD.MA.mkv"));
        assert!(surround("Cold Front 2021 720p AAC5.1.mp4"));
        assert!(surround("Glass Harbor (2022) [1080p] [7.1].mkv"));
        assert!(!surround("Cold.Front.2021.1080p.WEB.H264.AAC2.0.mkv"));
        assert!(!surround("Northern.Lights.S05.1080p.WEB-DL.mkv"));
        assert!(!surround("Blade.Runner.2049.2017.1080p.x265.mkv"));
        assert!(!surround("Credits.Roll.2020.mkv"));
        assert!(!surround("Ice.Road.DTSHD.mkv"));
    }

    #[test]
    fn knows_videos_and_samples() {
        assert!(is_video("a/b/Movie.2020.MKV"));
        assert!(!is_video("Movie.2020.nfo"));
        assert!(!is_video("Movie 2020"));
        assert!(is_sample("Movie.2020/Sample/movie-sample.mkv"));
        assert!(is_sample("movie.2020.sample.mkv"));
        assert!(!is_sample("Sampler.Of.Doom.2020.mkv"));
    }
}
