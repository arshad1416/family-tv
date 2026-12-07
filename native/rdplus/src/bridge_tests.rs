use super::*;
#[test]
fn rejects_oversized_malformed_and_unknown_inputs_before_provider_work() {
    assert!(decode_json::<Identity>(&" ".repeat(MAX_IDENTITY + 1), MAX_IDENTITY).is_err());
    assert!(decode_json::<Identity>("null", MAX_IDENTITY).is_err());
    assert!(decode_json::<Source>(r#"{"hash":"a","file_index":2,"filename":"x","label":"x","conservative":true,"url":"secret"}"#, MAX_SELECTION).is_err());
    assert!(validate_key(&"a".repeat(513)).is_err());
    assert!(validate_key("abcdefghijklmnop&credential").is_err());
}
#[test]
fn all_errors_are_fixed_json_without_untrusted_details() {
    assert_eq!(
        error_json(Error::msg("secret/provider/path")),
        r#"{"ok":false,"code":"ProviderFailure"}"#
    );
    assert_eq!(
        error_json(Error::SessionChanged),
        r#"{"ok":false,"code":"SessionChanged"}"#
    );
    assert_eq!(
        error_json(Error::InvalidResponse),
        r#"{"ok":false,"code":"InvalidResponse"}"#
    );
}
#[test]
fn panic_boundary_returns_only_a_safe_code() {
    assert_eq!(
        safe_call(|| panic!("synthetic private detail")),
        error_json(Error::ProviderFailure)
    );
}

#[test]
fn blocked_provider_code_is_fixed() {
    assert_eq!(
        error_json(Error::ProviderBlocked),
        r#"{"ok":false,"code":"ProviderBlocked"}"#
    );
}

#[test]
fn panic_hook_suppression_is_scoped_nested_and_thread_local() {
    let forwarded = std::cell::Cell::new(false);
    let initially_suppressed = std::cell::Cell::new(None);
    let other_thread_forwarded = std::cell::Cell::new(None);
    let suppressed_after_nested_unwind = std::cell::Cell::new(None);
    let nested_result = std::cell::RefCell::new(None);
    let reached_deliberate_outer_panic = std::cell::Cell::new(false);
    let result = safe_call(|| {
        // Collect observations here; assertions must stay outside the catch boundary.
        forward_panic_diagnostic(|| forwarded.set(true));
        initially_suppressed.set(Some(!forwarded.get()));
        other_thread_forwarded.set(
            std::thread::spawn(|| {
                let forwarded = std::cell::Cell::new(false);
                forward_panic_diagnostic(|| forwarded.set(true));
                forwarded.get()
            })
            .join()
            .ok(),
        );
        *nested_result.borrow_mut() = Some(safe_call(|| panic!("synthetic private nested detail")));
        forward_panic_diagnostic(|| forwarded.set(true));
        suppressed_after_nested_unwind.set(Some(!forwarded.get()));
        reached_deliberate_outer_panic.set(true);
        panic!("synthetic private outer detail");
    });
    assert!(
        reached_deliberate_outer_panic.get(),
        "unexpected panic before all observations were recorded"
    );
    assert_eq!(
        initially_suppressed.get(),
        Some(true),
        "JNI scope must not forward diagnostic payloads"
    );
    assert_eq!(
        other_thread_forwarded.get(),
        Some(true),
        "unrelated threads must retain their previous hook"
    );
    assert_eq!(
        nested_result.into_inner(),
        Some(error_json(Error::ProviderFailure))
    );
    assert_eq!(
        suppressed_after_nested_unwind.get(),
        Some(true),
        "nested unwind must preserve the outer suppression scope"
    );
    assert_eq!(result, error_json(Error::ProviderFailure));
    forwarded.set(false);
    forward_panic_diagnostic(|| forwarded.set(true));
    assert!(
        forwarded.get(),
        "leaving JNI must restore the previous diagnostic policy"
    );
}
