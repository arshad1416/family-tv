//! Donor Unicode title comparison key.
use regex::Regex;
use std::sync::LazyLock;
use unicode_normalization::UnicodeNormalization;
static MARKS: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"\p{M}+").unwrap());
static NON_ALNUM: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"[^a-z0-9]+").unwrap());
/// Comparison key: lower case, no accents or punctuation, "&" as "and", no leading "the".
pub fn key(title: &str) -> String {
    let nfd: String = title.nfd().collect();
    let plain = MARKS.replace_all(&nfd, "");
    let lower = plain.to_lowercase().replace('&', " and ");
    let spaced = NON_ALNUM.replace_all(&lower, " ");
    let trimmed = spaced.trim();
    let no_the = trimmed.strip_prefix("the ").unwrap_or(trimmed);
    no_the.replace(' ', "")
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn comparison_keeps_donor_normalization() {
        assert_eq!(key("Amelie"), key("Amélie"));
        assert_eq!(
            key("Spider-Man: No Way Home"),
            key("Spider Man No Way Home")
        );
        assert_eq!(key("Fast & Furious"), key("Fast and Furious"));
        assert_eq!(key("The Office"), key("Office"));
        assert_eq!(key("Друзья"), "");
    }
}
