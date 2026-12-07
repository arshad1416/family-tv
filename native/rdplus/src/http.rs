//! Fixed error codes; never retain provider URLs, bodies, credentials or raw errors.
#[derive(Debug)]
pub(crate) enum Error {
    InvalidResponse,
    SessionChanged,
    ProviderFailure,
    ProviderBlocked,
}
pub(crate) type Result<T> = std::result::Result<T, Error>;
impl Error {
    pub(crate) fn msg(_discarded: impl AsRef<str>) -> Self {
        Self::ProviderFailure
    }
    pub(crate) fn code(&self) -> &'static str {
        match self {
            Self::InvalidResponse => "InvalidResponse",
            Self::SessionChanged => "SessionChanged",
            Self::ProviderFailure => "ProviderFailure",
            Self::ProviderBlocked => "ProviderBlocked",
        }
    }
}
impl std::fmt::Display for Error {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(self.code())
    }
}
impl std::error::Error for Error {}
