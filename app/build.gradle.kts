import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystoreProps = Properties().apply {
    val propsFile = rootProject.file("keystore.properties")
    if (propsFile.exists()) propsFile.inputStream().use { load(it) }
}

// A tag-triggered GitHub Actions build uses that tag (v1.2.0 -> 1.2.0), so the APK
// version matches the release name even when the same commit has an older tag.
// Other builds follow the nearest plain vX.Y.Z tag. git describe ignores prerelease
// tags (v1.2.0-rc1) and any other non-release tag. Commits after the tag append
// distance plus hash. versionCode is derived from the same numbers so a newer tag
// always installs over an older one (1000 commits of room before the next patch).
val appVersion = resolveAppVersion()

fun resolveAppVersion(): Pair<Int, String> {
    releaseTagFromCi()?.let { return it }

    val described = gitDescribe()
    val match = Regex("""^v?(\d+)\.(\d+)\.(\d+)-(\d+)-g([0-9a-f]+)(-dirty)?$""")
        .matchEntire(described)
    if (match != null) {
        val major = match.groupValues[1].toInt()
        val minor = match.groupValues[2].toInt()
        val patch = match.groupValues[3].toInt()
        val ahead = match.groupValues[4].toInt()
        val hash = match.groupValues[5]
        val dirty = match.groupValues[6].isNotEmpty()
        val name = buildString {
            append(major).append('.').append(minor).append('.').append(patch)
            if (ahead > 0) append('-').append(ahead).append("-g").append(hash)
            if (dirty) append("-dirty")
        }
        return appVersionCode(major, minor, patch, ahead) to name
    }

    // No release tag at all (missing .git, or only a raw commit id). An unparsed
    // describe result is a tag we cannot version, and must not be published as 1.0.0.
    if (described.isEmpty() || described.matches(Regex("""^[0-9a-f]+(-dirty)?$"""))) {
        return 1 to "1.0.0"
    }
    error("git describe returned '$described', which is not a vX.Y.Z release tag")
}

fun releaseTagFromCi(): Pair<Int, String>? {
    val refName = providers.environmentVariable("GITHUB_REF_NAME").getOrElse("")
    if (refName.isEmpty()) return null
    val refType = providers.environmentVariable("GITHUB_REF_TYPE").getOrElse("")
    val ref = providers.environmentVariable("GITHUB_REF").getOrElse("")
    val tagTriggered = refType == "tag" || ref.startsWith("refs/tags/")
    if (!tagTriggered) return null
    val tag = Regex("""^v(\d+)\.(\d+)\.(\d+)$""").matchEntire(refName)
        ?: error("Release tag '$refName' is not vX.Y.Z; refusing to fall back to version 1.0.0")
    val major = tag.groupValues[1].toInt()
    val minor = tag.groupValues[2].toInt()
    val patch = tag.groupValues[3].toInt()
    return appVersionCode(major, minor, patch, 0) to "$major.$minor.$patch"
}

fun appVersionCode(major: Int, minor: Int, patch: Int, ahead: Int): Int =
    major * 10_000_000 + minor * 100_000 + patch * 1_000 + ahead.coerceAtMost(999)

fun gitDescribe(): String {
    return try {
        val exec = providers.exec {
            commandLine(
                "git",
                "-C",
                rootProject.projectDir.absolutePath,
                "describe",
                "--tags",
                "--long",
                "--dirty",
                "--always",
                "--match",
                "v[0-9]*.[0-9]*.[0-9]*",
                "--match",
                "[0-9]*.[0-9]*.[0-9]*",
                "--exclude",
                "*-*",
            )
            isIgnoreExitValue = true
        }
        val output = exec.standardOutput.asText.get().trim()
        if (exec.result.get().exitValue == 0) output else ""
    } catch (_: Exception) {
        ""
    }
}

android {
    namespace = "com.hiwtata.melique"
    compileSdk = 37
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "com.hiwtata.melique"
        minSdk = 26
        targetSdk = 37
        versionCode = appVersion.first
        versionName = appVersion.second
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            storeFile = keystoreProps.getProperty("storeFile")?.let { file(it) }
            storePassword = keystoreProps.getProperty("storePassword")
            keyAlias = keystoreProps.getProperty("keyAlias")
            keyPassword = keystoreProps.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            if (keystoreProps.getProperty("storeFile") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.activity:activity-ktx:1.13.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.palette:palette-ktx:1.0.0")

    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-session:1.11.1")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    testImplementation("junit:junit:4.13.2")
}
