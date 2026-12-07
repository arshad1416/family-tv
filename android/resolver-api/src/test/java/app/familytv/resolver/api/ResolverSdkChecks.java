package app.familytv.resolver.api;

/** Invoked by each variant's actual unit-test gate, including release. */
public final class ResolverSdkChecks {
    public static void main(String[] args) throws Exception {
        ResolverPolicyTest.main(args);
        ResponsePolicyTest.main(args);
        GuardExecutorTest.main(args);
        CancelTeardownTest.main(args);
        ConnectionLifecycleTest.main(args);
    }
}
