import java.io.File

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 릴리즈 서명 정보: 환경변수 → /workspace/.secrets/ai-call-radar-keystore.env → app/keystore.properties 순으로 읽는다.
// 비밀번호는 저장소에 남기지 않는다 (.gitignore 참고).
fun loadReleaseSigning(): Map<String, String> {
    val out = mutableMapOf<String, String>()
    val envFile = File(
        System.getenv("AICALL_KEYSTORE_ENV")
            ?: File(rootProject.projectDir.parentFile, ".secrets/ai-call-radar-keystore.env").absolutePath
    )
    val propsFile = File(projectDir, "keystore.properties")

    fun parse(file: File) {
        if (!file.isFile) return
        file.forEachLine { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#") || !line.contains('=')) return@forEachLine
            val k = line.substringBefore('=').trim()
            val v = line.substringAfter('=').trim().trim('"', '\'')
            if (k.isNotEmpty() && v.isNotEmpty()) out.putIfAbsent(k, v)
        }
    }

    parse(propsFile)
    parse(envFile)

    // 환경변수가 가장 우선
    System.getenv("AICALL_KEYSTORE_FILE")?.let { out["KEYSTORE_FILE"] = it }
    System.getenv("AICALL_KEYSTORE_PASSWORD")?.let { out["KEYSTORE_PASSWORD"] = it }
    System.getenv("AICALL_KEY_ALIAS")?.let { out["KEY_ALIAS"] = it }
    System.getenv("AICALL_KEY_PASSWORD")?.let { out["KEY_PASSWORD"] = it }
    return out
}

val releaseSigning = loadReleaseSigning()
val releaseStoreFile: File =
    releaseSigning["KEYSTORE_FILE"]?.let { File(it) } ?: File(projectDir, "ai-call-radar-release.jks")
val releaseSigningReady: Boolean =
    releaseStoreFile.isFile && !releaseSigning["KEYSTORE_PASSWORD"].isNullOrEmpty()

if (!releaseSigningReady) {
    logger.warn(
        "[AI-Call-Radar] 릴리즈 키스토어를 찾지 못해 release 빌드가 서명되지 않습니다: " +
            "${releaseStoreFile.absolutePath} (키스토어/비밀번호 환경파일: /workspace/.secrets/ai-call-radar-keystore.env)"
    )
}

android {
    namespace = "com.aicallradar.app"
    // Google Play 내부 테스트가 targetSdk 36 을 요구한다(2026-12-10).
    compileSdk = 36

    defaultConfig {
        applicationId = "com.aicallradar.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 30
        versionName = "1.0.28"
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (releaseSigningReady) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseSigning["KEYSTORE_PASSWORD"]
                keyAlias = releaseSigning["KEY_ALIAS"] ?: "ai_call_radar"
                keyPassword = releaseSigning["KEY_PASSWORD"] ?: releaseSigning["KEYSTORE_PASSWORD"]
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (releaseSigningReady) signingConfigs.getByName("release") else null
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.maxHeapSize = "900m"
            // 한 JVM 에 369개를 몰아 돌리면 Robolectric 메모리가 쌓여 OOM 이 난다 — 클래스마다 새 JVM.
            it.forkEvery = 1
            // 실행 환경에 따라 user.home 이 "?" 로 잡혀 Robolectric 캐시를 못 만드는 문제를 피한다.
            val cacheHome = File(rootProject.projectDir, ".test-home")
            if (!cacheHome.exists()) cacheHome.mkdirs()
            it.systemProperty("user.home", cacheHome.absolutePath)
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.12.2")
    // 웹 페이지의 플로팅 바 배선(toggleFloatBar / closeBottomFloatBar)을 단위 테스트에서 실제로 실행한다(v1.0.27).
    testImplementation("org.openjdk.nashorn:nashorn-core:15.4")
}
