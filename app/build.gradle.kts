import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    id("com.android.application")
    id("io.github.takahirom.roborazzi")
    id("com.github.triplet.play") version "4.1.1"
}

// 2026-08-16 発見: releaseビルドが長らく signingConfigs.getByName("debug") (マシン依存の使い捨て鍵)
// で署名されており、Play Console が実際に登録してる正規のアップロード鍵 (TriangleListKey.jks,
// SHA1 89:AD:18:BB:...) と一致していなかった (アップロード時に「署名鍵が違う」で拒否されて発覚)。
// keystore.properties (gitignore 済み、リポジトリには入れない) が存在すればそれを正規鍵として使う。
// 無ければ debug 鍵にフォールバックする (ローカルの動作確認用ビルドはこれで壊れない、
// 実際に Play Console へ上げる時だけ keystore.properties が必須)。
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties()
val hasReleaseKeystore = keystorePropertiesFile.exists()
if (hasReleaseKeystore) {
    keystoreProperties.load(keystorePropertiesFile.inputStream())
}

android {
    compileSdk = 36

    defaultConfig {
        applicationId = "com.jpaver.myapplication"
        minSdk = 26
        targetSdk = 36
        versionCode = 1395
        versionName = "7.99.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        multiDexEnabled = true
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (hasReleaseKeystore) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }
    
    flavorDimensions.add("mode")

    productFlavors {
        create("dev") {
            dimension = "mode"
            applicationId = "com.jpaver.myapplication"
            targetSdk = 36
        }
        create("free") {
            dimension = "mode"
            applicationId = "com.jpaver.myapplication"
            targetSdk = 36
        }
        create("full") {
            dimension = "mode"
            applicationId = "com.paver.myapplication"
            targetSdk = 36
        }
        create("perf") {
            dimension = "mode"
            applicationIdSuffix = ".perf"
            targetSdk = 36
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    namespace = "com.jpaver.trianglelist"
    
    buildFeatures {
        buildConfig = true
        viewBinding = true
    }
    
    lint {
        // baseline = file("lint-baseline.xml")  // 一時的に無効化して全警告を確認
        abortOnError = false  // 警告調査のため一時的にfalse
        warningsAsErrors = false
    }

    testOptions {
        unitTests {
            // Robolectric が実レイアウト/テーマ/文字列リソースを inflate するために必須
            isIncludeAndroidResources = true
            all {
                // Roborazzi 推奨: スクリーンショットの描画精度を上げる
                it.systemProperties["robolectric.pixelCopyRenderMode"] = "hardware"
                // 既定 512MB では、書き出しを最後まで走らせる Robolectric テストの後でヒープが尽き、
                // 後続の画面起動テストが連鎖して落ちる (2026-12-18 dev 版で再現)。
                it.maxHeapSize = "2g"
                it.minHeapSize = "128m" // 既定は物理メモリの 1/64 (64GB 機で 1GB) を起動時に予約する
                // クラスごとに別の JVM へ振り分ける。CI の 4 コアでは 1 のまま。
                it.maxParallelForks = (Runtime.getRuntime().availableProcessors() / 4).coerceIn(1, 4)
            }
        }
    }
}

androidComponents {
    beforeVariants { variant ->
        if (variant.buildType == "release" && variant.productFlavors.any { it.second == "perf" }) {
            variant.enable = false
        }
    }
}

dependencies {
    implementation(kotlin("reflect"))
    implementation(kotlin("stdlib-jdk8"))
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.activity:activity-ktx:1.12.2")
    implementation("androidx.navigation:navigation-fragment-ktx:2.9.6")
    implementation("androidx.navigation:navigation-ui-ktx:2.9.6")
    implementation("androidx.constraintlayout:constraintlayout:2.2.1")
    implementation("com.google.android.material:material:1.14.0-alpha08")
    implementation("androidx.preference:preference-ktx:1.2.1")
    implementation("com.android.billingclient:billing-ktx:8.2.0")
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar", "*.jar"))))
    implementation("org.apache.poi:poi-ooxml:5.4.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("io.mockk:mockk:1.14.5")
    testImplementation("org.powermock:powermock-module-junit4:2.0.9")
    testImplementation("org.powermock:powermock-api-mockito:1.7.4")
    testImplementation("org.mockito:mockito-core:5.18.0")
    testImplementation("org.mockito:mockito-inline:5.2.0")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation("androidx.test.ext:junit:1.3.0")
    testImplementation("androidx.test.espresso:espresso-core:3.7.0")
    testImplementation("androidx.compose.ui:ui-test-junit4:1.7.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.60.0")
    implementation(project(":common"))
    // implementation(project(":core"))  // 一時的にコメントアウト (lint警告確認用)
    testImplementation(project(":common"))
    androidTestImplementation("androidx.test:rules:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("androidx.test.espresso:espresso-intents:3.7.0")
}

// カスタムタスク: コミット前チェック
tasks.register("preCommitChecks") {
    group = "verification"
    description = "コミット前の全チェックを実行"
    dependsOn("lintDevDebug", "testDevDebugUnitTest")
    
    doLast {
        println("✅ 全てのpre-commitチェックが完了しました！")
    }
}

// カスタムタスク: リリース準備
tasks.register("prepareRelease") {
    group = "release"
    description = "リリース準備: versionCode自動更新"
    notCompatibleWithConfigurationCache("Modifies version fields in build script at execution time")
    
    doLast {
        val buildFile = file("build.gradle.kts")
        val content = buildFile.readText()
        
        // 現在のバージョン取得
        val currentVersionCode = Regex("versionCode = (\\d+)").find(content)?.groupValues?.get(1)?.toInt()
        val currentVersionName = Regex("versionName = \"([^\"]+)\"").find(content)?.groupValues?.get(1)
        
        println("📱 現在のバージョン:")
        println("   versionCode: $currentVersionCode")
        println("   versionName: $currentVersionName")
        println("")
        
        if (currentVersionCode != null) {
            val newVersionCode = currentVersionCode + 1
            
            // versionCodeのみ自動更新
            val newContent = content.replace(
                Regex("versionCode = \\d+"),
                "versionCode = $newVersionCode"
            )
            buildFile.writeText(newContent)
            
            println("🔄 versionCode を $currentVersionCode → $newVersionCode に更新しました")
            println("⚠️  versionName は手動で確認・変更してください")
            println("")
            println("次の手順:")
            println("1. versionName を手動で更新")
            println("2. ./gradlew assembleRelease でビルド")
        } else {
            println("❌ versionCode の取得に失敗しました")
        }
    }
}

// Play Console への公開 (gradle-play-publisher, ADR: 2026-08-15 「CI自動化」)。
// service account JSON は ANDROID_PUBLISHER_CREDENTIALS 環境変数から読む (未設定時は
// publish 系タスクの実行時にのみ失敗する、通常の build/test には影響しない)。
// devフレーバーはPlay非公開のためpublish対象外 (free/fullのみ自動でタスクが生える)。
// track の既定は internal (事故防止)。ここを素で叩くと必ず internal に行く。
// production へは .github/workflows/android-release.yml の track 入力で
// --track production を明示した時だけ出る。CI から本番に出せるので
// 「Play Console 側の手作業でしか昇格できない」わけではない ── 昇格を止めているのは
// 仕組みではなく運用 (user の明示指示が要る、CLAUDE.md Rule 3 の外部 action 認可)。
// 実績: 2026-08-27 に 7.65 (versionCode 1354) を free/full とも CI から production へ公開。
play {
    track.set("internal")
    defaultToAppBundles.set(true)
}
