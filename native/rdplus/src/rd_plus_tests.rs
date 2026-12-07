#[cfg(test)]
mod tests {
    #[test]
    fn infringement_and_451_have_terminal_fixed_code() {
        assert_eq!(super::provider_status(451).to_string(), "ProviderBlocked");
        assert_eq!(super::static_error("https://torrentio.strem.fun/videos/failed_infringement_v3.mp4").unwrap().to_string(), "ProviderBlocked");
    }
    use crate::discovery::Title;
    use super::*;
    use crate::test_server::{Reply, Server};
    use serde_json::json;
    const KEY: &str = "syntheticRDkey123456789";
    const HASH: &str = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    const FILE: &str = "Synthetic.Film.2020.1080p.x264.mkv";
    #[test]
    fn media_redirect_authority_accepts_only_absent_port_or_literal_443() {
        for host in ["download.real-debrid.com", "node.download.real-debrid.com", "NODE.DOWNLOAD.REAL-DEBRID.COM"] {
            for port in ["", ":443"] {
                let url = format!("https://{host}{port}/d/token/{FILE}");
                assert!(media_url_ok(&url, KEY, FILE), "valid authority: {host}{port}");
            }
            for port in [":", ":abc", ":99999", ":65536", ":-443", ":+443", ":0443", ":%34%34%33", ":443:443", ":80"] {
                let url = format!("https://{host}{port}/d/token/{FILE}");
                assert!(!media_url_ok(&url, KEY, FILE), "invalid authority: {host}{port}");
            }
        }
    }
    fn film() -> Identity {
        Identity {
            title: Title { id: 42, show: false, name: "Synthetic Film".into(), year: Some(2020), poster: None },
            imdb: "tt1234567".into(),
            season: 0,
            episode: 0,
        }
    }
    fn cached() -> Value {
        json!({"name":"[RD+] Torrentio 1080p", "title":FILE, "url": format!("{TORRENTIO}/resolve/realdebrid/{KEY}/{HASH}/null/2/{FILE}"), "behaviorHints":{"filename":FILE}})
    }
    #[test]
    fn configured_rd_plus_preserves_selected_hash_index_and_filename_without_key() {
        let parsed = parse_sources(&json!({"streams":[cached()]}), KEY, &film());
        assert_eq!(parsed.len(), 1, "configured cached streams must be discoverable");
        assert_eq!(parsed[0].source.hash, HASH);
        assert_eq!(parsed[0].source.file_index, Some(2));
        assert_eq!(parsed[0].source.filename.as_deref(), Some(FILE));
        assert!(!format!("{:?}", parsed[0]).contains(KEY));
    }
    #[test]
    fn rejects_download_static_foreign_key_and_wrong_episode_entries() {
        let mut bad = Vec::new();
        for name in ["[RD download] Torrentio", "Torrentio RD error"] {
            let mut v = cached();
            v["name"] = name.into();
            bad.push(v);
        }
        for url in [
            format!("https://evil.example/resolve/realdebrid/{KEY}/{HASH}/null/2/{FILE}"),
            format!("{TORRENTIO}/resolve/realdebrid/foreignkey12345678/{HASH}/null/2/{FILE}"),
            format!("{TORRENTIO}/videos/failed_infringement.mp4"),
            format!("{TORRENTIO}/resolve/realdebrid/{KEY}/{HASH}/null/-1/{FILE}"),
        ] {
            let mut v = cached();
            v["url"] = url.into();
            bad.push(v);
        }
        let mut wrong = cached();
        wrong["behaviorHints"]["filename"] = "Other.Film.2020.mkv".into();
        bad.push(wrong);
        assert!(parse_sources(&json!({"streams":bad}), KEY, &film()).is_empty());
        let mut identity = film();
        identity.title.show = true;
        identity.season = 2;
        identity.episode = 3;
        assert!(parse_sources(&json!({"streams":[cached()]}), KEY, &identity).is_empty());
    }
    #[test]
    fn authenticated_discovery_has_no_auth_header_and_uses_exact_identity() {
        let server = Server::start(|req| {
            assert_eq!(req.path, format!("/realdebrid={KEY}/stream/movie/tt1234567.json"));
            assert!(req.header("Authorization").is_none());
            assert_eq!(req.method, "GET");
            assert!(req.body.is_empty());
            Reply::ok(json!({"streams":[cached()]}).to_string())
        });
        let result = sources_at(&server.url(""), KEY, &film(), &Cancel::default(), || Ok(())).unwrap();
        assert_eq!(result.len(), 1);
        assert_eq!(server.requests().len(), 1);
    }
    #[test]
    fn cancellation_and_revocation_never_send_discovery_key() {
        let server = Server::start(|_| panic!("revoked scope must make no provider request"));
        let cancel = Cancel::default();
        cancel.cancel();
        assert!(sources_at(&server.url(""), KEY, &film(), &cancel, || Ok(())).is_err());
        assert!(sources_at(&server.url(""), KEY, &film(), &Cancel::default(), || Err(Error::msg("revoked"))).is_err());
        assert!(server.requests().is_empty());
    }
    #[test]
    fn provider_error_body_cannot_reflect_api_key_to_ui() {
        let server = Server::start(|_| Reply::status(451, format!("{KEY} infringement")));
        let error = sources_at(&server.url(""), KEY, &film(), &Cancel::default(), || Ok(())).unwrap_err().to_string();
        assert!(!error.contains(KEY));
        assert!(!error.contains("127.0.0.1"));
    }

    struct RedirectServer {
        addr: std::net::SocketAddr,
        thread: Option<std::thread::JoinHandle<()>>,
        stop: std::sync::Arc<std::sync::atomic::AtomicBool>,
        requests: std::sync::Arc<std::sync::Mutex<Vec<String>>>,
    }
    impl RedirectServer {
        fn start(status: u16, location: String) -> Self {
            use std::io::{Read, Write};
            let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
            let addr = listener.local_addr().unwrap();
            let stop = std::sync::Arc::new(std::sync::atomic::AtomicBool::new(false));
            let requests = std::sync::Arc::new(std::sync::Mutex::new(Vec::new()));
            let (stop2, requests2) = (stop.clone(), requests.clone());
            let thread = std::thread::spawn(move || {
                for stream in listener.incoming() {
                    if stop2.load(std::sync::atomic::Ordering::SeqCst) {
                        break;
                    }
                    let mut stream = stream.unwrap();
                    stream.set_read_timeout(Some(std::time::Duration::from_secs(5))).unwrap();
                    let mut request = Vec::new();
                    loop {
                        let mut byte = [0];
                        if stream.read(&mut byte).unwrap_or(0) == 0 {
                            break;
                        }
                        request.push(byte[0]);
                        if request.ends_with(b"\r\n\r\n") {
                            break;
                        }
                        assert!(request.len() < 8192);
                    }
                    requests2.lock().unwrap().push(String::from_utf8(request).unwrap());
                    write!(
                        stream,
                        "HTTP/1.1 {status} X\r\nLocation: {location}\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                    )
                    .unwrap();
                }
            });
            Self { addr, thread: Some(thread), stop, requests }
        }
        fn base(&self) -> String {
            format!("http://{}", self.addr)
        }
    }
    impl Drop for RedirectServer {
        fn drop(&mut self) {
            self.stop.store(true, std::sync::atomic::Ordering::SeqCst);
            let _ = std::net::TcpStream::connect(self.addr);
            self.thread.take().unwrap().join().unwrap();
        }
    }
    fn selection() -> CachedSource {
        CachedSource {
            source: Source {
                hash: HASH.into(),
                file_index: Some(2),
                filename: Some(FILE.into()),
                label: "[RD+] synthetic".into(),
                conservative: true,
            },
            details: ReleaseDetails::default(),
        }
    }
    #[test]
    fn resolves_one_redirect_to_exact_media_without_following_or_forwarding_auth() {
        let url = format!("https://example.download.real-debrid.com/d/mediaToken/{FILE}");
        let server = RedirectServer::start(302, url.clone());
        let media = resolve_at(&server.base(), KEY, &selection(), &film(), &Cancel::default(), || Ok(())).unwrap();
        assert_eq!(media, url);
        let requests = server.requests.lock().unwrap();
        assert_eq!(requests.len(), 1);
        assert!(requests[0].starts_with(&format!("GET /resolve/realdebrid/{KEY}/{HASH}/null/2/")));
        assert!(!requests[0].to_ascii_lowercase().contains("authorization:"));
    }
    #[test]
    fn rejects_infringement_video_wrong_file_http_foreign_and_reflected_key() {
        for url in [
            format!("{TORRENTIO}/videos/failed_infringement.mp4"),
            "https://example.download.real-debrid.com/d/token/Other.Film.mkv".into(),
            format!("http://example.download.real-debrid.com/d/token/{FILE}"),
            format!("https://evil.example/d/token/{FILE}"),
            format!("https://example.download.real-debrid.com/d/{KEY}/{FILE}"),
        ] {
            let server = RedirectServer::start(302, url);
            let err = resolve_at(&server.base(), KEY, &selection(), &film(), &Cancel::default(), || Ok(()))
                .unwrap_err()
                .to_string();
            assert!(!err.contains(KEY));
        }
    }
    #[test]
    fn response_arriving_after_revocation_never_reaches_player() {
        let server = RedirectServer::start(302, format!("https://example.download.real-debrid.com/d/token/{FILE}"));
        let checks = std::sync::atomic::AtomicUsize::new(0);
        let result = resolve_at(&server.base(), KEY, &selection(), &film(), &Cancel::default(), || {
            if checks.fetch_add(1, std::sync::atomic::Ordering::SeqCst) == 0 {
                Ok(())
            } else {
                Err(Error::msg("key revision changed"))
            }
        });
        assert!(result.is_err());
        assert_eq!(server.requests.lock().unwrap().len(), 1);
    }
    #[test]
    fn error_status_is_terminal_without_retry_or_redirect_following() {
        for status in [401, 403, 429, 451, 500] {
            let server = RedirectServer::start(status, format!("https://evil.example/{KEY}"));
            let error = resolve_at(&server.base(), KEY, &selection(), &film(), &Cancel::default(), || Ok(()))
                .unwrap_err()
                .to_string();
            assert_eq!(error, if status == 451 { "ProviderBlocked" } else { "ProviderFailure" });
            assert!(!error.contains(KEY));
            assert_eq!(server.requests.lock().unwrap().len(), 1);
        }
    }
    #[test]
    fn retained_hash_cannot_embed_a_supported_short_hexadecimal_key() {
        let key = "0123456789abcdef0123456789abcdef";
        let hash = format!("{key}aaaaaaaa");
        let mut stream = cached();
        stream["url"] = format!("{TORRENTIO}/resolve/realdebrid/{key}/{hash}/null/2/{FILE}").into();
        assert!(
            parse_sources(&json!({"streams":[stream]}), key, &film()).is_empty(),
            "retained hash must not carry the API key into Debug"
        );
    }
    #[test]
    fn removing_provider_controls_cannot_reconstruct_api_key_in_retained_label() {
        let mut stream = cached();
        stream["name"] = format!("[RD+] {}\0{}", &KEY[..KEY.len() - 3], &KEY[KEY.len() - 3..]).into();
        let parsed = parse_sources(&json!({"streams":[stream]}), KEY, &film());
        assert!(parsed.is_empty(), "control removal must not reconstruct a secret in retained label/Debug/UI");
    }
    #[test]
    fn malformed_escape_cannot_hide_an_encoded_key_in_successful_labels() {
        let mut stream = cached();
        stream["name"] = format!("[RD+] %73{} %ZZ", &KEY[1..]).into();
        assert!(
            parse_sources(&json!({"streams":[stream]}), KEY, &film()).is_empty(),
            "encoded key must not escape in labels even beside malformed percent escapes"
        );
    }
    #[test]
    fn success_fields_cannot_reflect_raw_or_encoded_key_or_resolver_address() {
        let mut streams = Vec::new();
        for field in ["name", "title"] {
            for secret in [
                KEY.to_owned(),
                KEY.bytes().map(|b| format!("%{b:02X}")).collect::<String>(),
                format!("{TORRENTIO}/resolve/realdebrid/private"),
            ] {
                let mut stream = cached();
                stream[field] = format!("[RD+] {secret}").into();
                streams.push(stream);
            }
        }
        let mut stream = cached();
        stream["behaviorHints"]["filename"] = format!("Synthetic.Film.2020.{KEY}.mkv").into();
        streams.push(stream);
        assert!(parse_sources(&json!({"streams":streams}), KEY, &film()).is_empty());
    }
    #[test]
    fn unsupported_configuration_key_is_rejected_without_network() {
        let server = Server::start(|_| panic!("unsupported config key must not be transmitted"));
        for key in ["synthetic|providers=evil", "synthetic/pathkey12345", "synthetic=key123456789"] {
            assert!(sources_at(&server.url(""), key, &film(), &Cancel::default(), || Ok(())).is_err());
        }
        assert!(server.requests().is_empty());
    }
    #[test]
    fn encoded_filename_round_trip_and_route_fallback_remain_exact() {
        let filename = "Synthetic.Film.2020.1080p.x264.[français & subs].mkv";
        let mut stream = cached();
        stream["behaviorHints"]["filename"] = filename.into();
        stream["url"] = format!(
            "{TORRENTIO}/resolve/realdebrid/{KEY}/{HASH}/null/2/{}",
            utf8_percent_encode(filename, NON_ALPHANUMERIC)
        )
        .into();
        let parsed = parse_sources(&json!({"streams":[stream.clone()]}), KEY, &film());
        assert_eq!(parsed.len(), 1);
        assert_eq!(parsed[0].source.filename.as_deref(), Some(filename));
        stream["behaviorHints"] = json!({});
        assert_eq!(parse_sources(&json!({"streams":[stream]}), KEY, &film()).len(), 1);
        assert!(media_url_ok(
            &format!(
                "https://cdn.download.real-debrid.com/d/token/{}",
                utf8_percent_encode(filename, NON_ALPHANUMERIC)
            ),
            KEY,
            filename
        ));
    }
    #[test]
    fn malformed_uri_components_samples_and_combined_episodes_are_rejected() {
        for suffix in ["Bad%ZZ.mkv", "Bad%FF.mkv", "Synthetic%2FFilm.mkv", "Synthetic%5CFilm.mkv"] {
            let mut stream = cached();
            stream["behaviorHints"] = json!({});
            stream["url"] = format!("{TORRENTIO}/resolve/realdebrid/{KEY}/{HASH}/null/2/{suffix}").into();
            assert!(parse_sources(&json!({"streams":[stream]}), KEY, &film()).is_empty());
        }
        let mut identity = film();
        identity.title.show = true;
        identity.season = 1;
        identity.episode = 2;
        for filename in
            ["Synthetic.Film.S01E02E03.mkv", "Synthetic.Film.S01E02.sample.mkv", "Synthetic.Film.S01E03.mkv"]
        {
            let mut stream = cached();
            stream["behaviorHints"]["filename"] = filename.into();
            stream["url"] = format!("{TORRENTIO}/resolve/realdebrid/{KEY}/{HASH}/null/2/{filename}").into();
            assert!(parse_sources(&json!({"streams":[stream]}), KEY, &identity).is_empty());
        }
    }
    #[test]
    fn body_size_and_discovery_redirect_are_bounded_without_leaking_or_following() {
        let oversized = Server::start(|_| Reply::ok("x".repeat(2 * 1024 * 1024 + 1)));
        let error =
            sources_at(&oversized.url(""), KEY, &film(), &Cancel::default(), || Ok(())).unwrap_err().to_string();
        assert!(!error.contains(KEY));
        let redirect = RedirectServer::start(302, format!("https://evil.example/{KEY}"));
        assert!(sources_at(&redirect.base(), KEY, &film(), &Cancel::default(), || Ok(())).is_err());
        assert_eq!(redirect.requests.lock().unwrap().len(), 1);
    }
    fn release(filename: &str, title: &str, number: usize) -> Value {
        let hash = format!("{number:040x}");
        json!({"name":"[RD+] Torrentio", "title":title,
            "url": format!("{TORRENTIO}/resolve/realdebrid/{KEY}/{hash}/null/2/{filename}"),
            "behaviorHints":{"filename":filename}})
    }
    #[test]
    fn rd_plus_release_row_shows_movie_video_audio_and_reported_seeders() {
        let file = "Synthetic.Film.2020.2160p.TrueHD.7.1.Atmos.mkv";
        let title = format!("{file}\n👤 124 💾 4.3 GB ⚙️ Example");
        let parsed = parse_sources(&json!({"streams":[release(file, &title, 1)]}), KEY, &film());
        assert_eq!(parsed.len(), 1);
        assert_eq!(
            parsed[0].menu_label(&film()),
            format!("{file}\nMovie · Video: 4K\nAudio: TrueHD 7.1 Atmos · Seeders: 124")
        );
    }
    #[test]
    fn rd_plus_release_row_uses_exact_selected_episode() {
        let mut identity = film();
        identity.title.name = "Synthetic Show".into();
        identity.title.show = true;
        identity.season = 2;
        identity.episode = 3;
        let file = "Synthetic.Show.S02E03.1080p.DDP5.1.mkv";
        let parsed = parse_sources(&json!({"streams":[release(file, "👤 0", 2)]}), KEY, &identity);
        assert_eq!(parsed.len(), 1);
        assert_eq!(
            parsed[0].menu_label(&identity),
            format!("{file}\nS02/E03 · Video: 1080p\nAudio: E-AC3 5.1 · Seeders: 0")
        );
    }
    #[test]
    fn rd_plus_quality_order_is_descending_and_equal_resolutions_stay_stable() {
        let files = [
            "Synthetic.Film.2020.720p.x264.mkv",
            "Synthetic.Film.2020.1080p.HEVC.mkv",
            "Synthetic.Film.2020.4320p.mkv",
            "Synthetic.Film.2020.2160p.mkv",
            "Synthetic.Film.2020.1080p.x264.mkv",
            "Synthetic.Film.2020.mkv",
            "Synthetic.Film.2020.480p.mkv",
            "Synthetic.Film.2020.1440p.mkv",
        ];
        let streams: Vec<_> = files.iter().enumerate().map(|(i, f)| release(f, f, i + 1)).collect();
        let parsed = parse_sources(&json!({"streams":streams}), KEY, &film());
        let actual: Vec<_> = parsed.iter().map(|s| s.source().filename.as_deref().unwrap()).collect();
        assert_eq!(actual, [files[2], files[3], files[7], files[1], files[4], files[0], files[6], files[5]]);
    }
    #[test]
    fn rd_plus_unknown_details_are_explicit_and_zero_seeders_is_not_unknown() {
        let file = "Synthetic.Film.2020.mkv";
        for (title, expected) in [
            ("", "Unknown"),
            ("👤 -1", "Unknown"),
            ("👤 0", "0"),
            ("👤 1,234 💾 2 GB", "1234"),
            ("👤 999999999999999999999", "Unknown"),
        ] {
            let parsed = parse_sources(&json!({"streams":[release(file, title, 1)]}), KEY, &film());
            assert_eq!(parsed.len(), 1);
            assert_eq!(
                parsed[0].menu_label(&film()),
                format!("{file}\nMovie · Video: Unknown\nAudio: Unknown · Seeders: {expected}")
            );
        }
    }
    #[test]
    fn rd_plus_audio_hints_support_common_codecs_without_confusing_avc_level() {
        for (tag, expected) in [
            ("DTS-HD.MA.5.1", "DTS-HD MA 5.1"),
            ("DTS.X.7.1", "DTS:X 7.1"),
            ("AC3.2.0", "AC3 2.0"),
            ("DD5.1", "AC3 5.1"),
            ("DD+5.1", "E-AC3 5.1"),
            ("EAC3.5.1", "E-AC3 5.1"),
            ("AAC.2.0", "AAC 2.0"),
            ("FLAC.2.0", "FLAC 2.0"),
            ("x264.L5.1.AAC", "AAC"),
        ] {
            let file = format!("Synthetic.Film.2020.1080p.{tag}.mkv");
            let parsed = parse_sources(&json!({"streams":[release(&file, &file, 1)]}), KEY, &film());
            assert_eq!(parsed.len(), 1);
            assert!(
                parsed[0].menu_label(&film()).contains(&format!("Audio: {expected} · Seeders:")),
                "{tag}: {}",
                parsed[0].menu_label(&film())
            );
        }
    }
    #[test]
    fn rd_plus_highest_quality_is_ranked_before_the_result_limit() {
        let mut streams: Vec<_> = (1..=45).map(|i| release(FILE, FILE, i)).collect();
        let file = "Synthetic.Film.2020.2160p.HEVC.mkv";
        streams.push(release(file, file, 46));
        let parsed = parse_sources(&json!({"streams":streams}), KEY, &film());
        assert_eq!(parsed.len(), discovery::MAX_SOURCES);
        assert_eq!(parsed[0].source().filename.as_deref(), Some(file));
    }
    #[test]
    fn rd_plus_seeders_reject_partial_tokens_and_conflicting_markers() {
        let file = "Synthetic.Film.2020.mkv";
        for title in ["👤 1.5", "👤 1,23", "👤 12abc", "👤 12 👤 99"] {
            let parsed = parse_sources(&json!({"streams":[release(file, title, 1)]}), KEY, &film());
            assert_eq!(parsed.len(), 1);
            assert!(parsed[0].menu_label(&film()).ends_with("Seeders: Unknown"), "{title}");
        }
    }
    #[test]
    fn rd_plus_filename_quality_wins_and_resolution_tokens_are_not_substrings() {
        let file = "Synthetic.Film.2020.720p.mkv";
        let mut stream = release(file, "1080p", 1);
        stream["name"] = "[RD+] Torrentio 4K".into();
        let parsed = parse_sources(&json!({"streams":[stream]}), KEY, &film());
        assert!(parsed[0].menu_label(&film()).contains("Video: 720p\n"));
        let file = "Synthetic.Film.2020.mkv";
        let mut stream = release(file, "1080pocalypse", 2);
        stream["name"] = "[RD+] 4knight".into();
        let parsed = parse_sources(&json!({"streams":[stream]}), KEY, &film());
        assert!(parsed[0].menu_label(&film()).contains("Video: Unknown\n"));
    }
    #[test]
    fn rd_plus_checks_the_final_detail_row_for_reconstructed_keys() {
        let key = "MovieVideo1080pAudioAACSeeders0";
        let file = "Synthetic.Film.2020.1080p.AAC.mkv";
        let mut stream = release(file, "👤 0", 1);
        stream["url"] = format!("{TORRENTIO}/resolve/realdebrid/{key}/{HASH}/null/2/{file}").into();
        assert!(parse_sources(&json!({"streams":[stream]}), key, &film()).is_empty());
    }
    #[test]
    fn rd_plus_detail_parsing_rejects_unbounded_provider_fields() {
        for field in ["name", "title"] {
            let mut stream = cached();
            stream[field] =
                if field == "name" { format!("[RD+] {}", "x".repeat(256)) } else { "x".repeat(4097) }.into();
            assert!(parse_sources(&json!({"streams":[stream]}), KEY, &film()).is_empty());
        }
    }
    #[test]
    fn rd_plus_audio_hd_tag_is_not_a_video_resolution() {
        let file = "Synthetic.Film.2020.DTS-HD.MA.5.1.mkv";
        let mut stream = release(file, file, 1);
        stream["name"] = "[RD+] Torrentio 4K".into();
        let parsed = parse_sources(&json!({"streams":[stream]}), KEY, &film());
        assert!(parsed[0].menu_label(&film()).contains("Video: 4K\n"));
        let parsed = parse_sources(&json!({"streams":[release(file, file, 2)]}), KEY, &film());
        assert!(parsed[0].menu_label(&film()).contains("Video: Unknown\n"));
    }
    #[test]
    fn rd_plus_audio_codec_channels_and_atmos_stay_with_the_same_track() {
        for (tags, expected) in [
            ("AC3.5.1.TrueHD.7.1", "AC3 5.1"),
            ("TrueHD.7.1.AC3.5.1", "TrueHD 7.1"),
            ("AC3.5.1.TrueHD.7.1.Atmos", "AC3 5.1"),
        ] {
            let file = format!("Synthetic.Film.2020.1080p.{tags}.mkv");
            let parsed = parse_sources(&json!({"streams":[release(&file, &file, 1)]}), KEY, &film());
            assert!(
                parsed[0].menu_label(&film()).contains(&format!("Audio: {expected} · Seeders:")),
                "{}",
                parsed[0].menu_label(&film())
            );
        }
    }
}
