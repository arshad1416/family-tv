import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.Test

plugins { id("com.android.library") }

android {
    namespace = "app.familytv.resolver.api"
    compileSdk = 35
    defaultConfig {
        minSdk = 23
        consumerProguardFiles("consumer-rules.pro")
    }
    buildFeatures { aidl = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// The actual testReleaseUnitTest CI gate must execute these dependency-free checks.
// Resolve compiler destination providers after AGP has registered variant tasks.
listOf("Debug", "Release").forEach { variant ->
    val testCompile = "compile${variant}UnitTestJavaWithJavac"
    val mainCompile = "compile${variant}JavaWithJavac"
    val checks = tasks.register<JavaExec>("check${variant}ResolverSdk") {
        dependsOn(testCompile)
        classpath = files(
            providers.provider { tasks.named<JavaCompile>(testCompile).get().destinationDirectory.get().asFile },
            providers.provider { tasks.named<JavaCompile>(mainCompile).get().destinationDirectory.get().asFile }
        )
        mainClass.set("app.familytv.resolver.api.ResolverSdkChecks")
        enableAssertions = true
    }
    tasks.withType<Test>().matching { it.name == "test${variant}UnitTest" }.configureEach {
        // These are executable regression suites, not JUnit classes. Their JavaExec
        // dependency still runs when this discovery-only task becomes NO-SOURCE.
        listOf("ResolverPolicyTest", "ResponsePolicyTest", "GuardExecutorTest", "CancelTeardownTest", "ConnectionLifecycleTest", "ResolverSdkChecks").forEach { suite ->
            exclude("**/$suite.class", "**/${suite}\$*.class")
        }
        dependsOn(checks)
    }
}
