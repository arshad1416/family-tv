import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.Test

plugins { id("com.android.library") }

android {
    namespace = "app.familytv.addon.rdplus"
    compileSdk = 35
    defaultConfig {
        minSdk = 23
        // JNI resolves these exact class and method names; the app's R8 must keep them.
        consumerProguardFiles("proguard-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies { implementation(project(":resolver-api")) }

// The real unit-test tasks execute this dependency-free main, even with no JUnit discovery.
listOf("Debug", "Release").forEach { variant ->
    val testCompile = "compile${variant}UnitTestJavaWithJavac"
    val mainCompile = "compile${variant}JavaWithJavac"
    val checks = tasks.register<JavaExec>("check${variant}Companion") {
        dependsOn(testCompile)
        classpath = files(
            providers.provider { tasks.named<JavaCompile>(testCompile).get().destinationDirectory.get().asFile },
            providers.provider { tasks.named<JavaCompile>(mainCompile).get().destinationDirectory.get().asFile }
        )
        mainClass.set("app.familytv.addon.rdplus.CompanionChecks")
        enableAssertions = true
    }
    tasks.withType<Test>().matching { it.name == "test${variant}UnitTest" }.configureEach {
        exclude("**/CompanionChecks.class", "**/CompanionChecks\$*.class")
        dependsOn(checks)
    }
}
