package app.familytv.rdplus

import org.junit.Test

/** Gradle's normal JUnit task must execute the same dependency-free host regression checks. */
class RdplusHostTest {
    @Test fun resolverDeathInvalidatesEnteredResultsAndStaleListeners() { ResolverBoundaryCheck.main(emptyArray()) }
    @Test fun missingIdsUseOnlyConfiguredBoundedHttpsMetadata() { ProviderIdentityCheck.main(emptyArray()) }
    @Test fun plusSwitchIdentityReleaseAndUrlPolicies() { RdplusPolicyCheck.main(emptyArray()) }
    @Test fun freshScopedAuthorityAndTransientKeyLease() { AuthorityReaderCheck.main(emptyArray()) }
    @Test fun canonicalIdentityAndHttpsTransportDenyUnsafeInputs() { CanonicalIdentityCheck.main(emptyArray()) }
}
