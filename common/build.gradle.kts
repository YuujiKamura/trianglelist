import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

// compose 依存は android/desktop の source set にしか無い (wasm から skiko を外すため)。
// compose compiler を wasmJs にも適用すると runtime 不在でエラーになるので JVM 系に限定する
composeCompiler {
    targetKotlinPlatforms.set(
        setOf(
            org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType.androidJvm,
            org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType.jvm
        )
    )
}

kotlin {
    android {
        namespace = "com.jpaver.trianglelist.common"
        compileSdk = 36
        minSdk = 26
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_1_8)
        }
        androidResources {
            enable = false
        }
        withHostTestBuilder {}.configure {}
    }

    jvm("desktop")

    // Web 段階1 (insight #61): wasmJs ターゲット。境界は @JsExport の文字列 JSON 1 本
    // (WebFacade.kt)。binaries.executable() で common.mjs + .wasm を生成し、
    // web/ の Vite シェルが static asset として取り込む (kotlin-wasm-browser-template の流儀)。
    @OptIn(org.jetbrains.kotlin.gradle.targets.js.dsl.ExperimentalWasmDsl::class)
    wasmJs {
        // Kotlin 2.2.x で既定の出力名が "<project>" に変わった (旧: "<project>-wasm-js")。
        // web/ の import・fetch パス (sync-wasm.mjs / main.ts / uninstantiated の wasm 相対参照)
        // は旧名で固定済みなので、出力名を明示して互換を維持する
        outputModuleName.set("TriangleList-common-wasm-js")
        browser()
        // テスト実行ホストとして Node も宣言する (2026-08-27)。
        // browser() しか無いと wasmJsTest が karma + webpack + ヘッドレス Chrome を
        // 毎回立ち上げる wasmJsBrowserTest 一択になり、中身が軽くても数分かかっていた。
        // commonTest はモデル層だけで DOM に触らないので Node で十分で、
        // wasm バックエンド固有の差 (例: String.format が無い) も同じように捕まる。
        // 配信物は従来どおり browser 側の成果物を使う。
        nodejs()
        binaries.executable()
        generateTypeScriptDefinitions()
    }

    sourceSets {
        // compose 依存は JVM 側 (android/desktop) のみに置く。commonMain に置くと
        // wasmJs 実行物に skiko / @js-joda/core がリンクされ、Web 段階1 の
        // 「成果物を static asset として dynamic import」が bare import で壊れるため。
        // commonMain で compose を使っていたのは TextAlignUtils.kt (Offset) のみで、
        // 利用者が desktop だけだったので desktopMain へ移設済み
        val commonTest by getting {
            dependencies {
                implementation(kotlin("test"))
            }
        }
        val commonMain by getting
        val jvmMain by creating {
            dependsOn(commonMain)
            dependencies {
                implementation(compose.runtime)
                implementation(compose.foundation)
                implementation(compose.material)
                implementation(compose.ui)
                implementation(compose.material3)
                // XlsxWriter が共通 jvm で使う (app / desktop の両方から呼ぶ)
                implementation("org.apache.poi:poi-ooxml:5.4.1")
            }
        }
        val androidMain by getting { dependsOn(jvmMain) }
        val desktopMain by getting { dependsOn(jvmMain) }
    }
}

// IDE Gradle panel から 1 クリックで web dev に wasm 反映するための束ね task。
// chain: (1) wasmJsBrowserDistribution で wasm build → (2) web/wasm に sync → (3) vite reload trigger。
val syncWebWasmExec = tasks.register<Exec>("syncWebWasmExec") {
    workingDir = layout.projectDirectory.dir("../web").asFile
    val isWindows = System.getProperty("os.name").lowercase().contains("windows")
    commandLine = if (isWindows) listOf("cmd", "/c", "npm", "run", "sync-wasm")
                  else listOf("npm", "run", "sync-wasm")
    dependsOn("wasmJsBrowserDistribution")
}

abstract class TouchFileTask : DefaultTask() {
    @get:Internal
    abstract val targetFile: RegularFileProperty

    @TaskAction
    fun touch() {
        targetFile.get().asFile.setLastModified(System.currentTimeMillis())
    }
}

tasks.register<TouchFileTask>("syncWebDev") {
    group = "web"
    description = "wasm build + web/wasm sync + vite reload trigger (IDE Gradle panel から 1 クリック反映)"
    dependsOn(syncWebWasmExec)
    targetFile.set(layout.projectDirectory.file("../web/src/main.ts"))
}

// ヒープの上限を子 JVM で確かめる DxfExportMemoryTest は数十秒かかるので、日々の desktopTest から外す。
// リリース前の全種類のテストでだけ -PreleaseChecks を付けて回す (docs/dxf-auto-layout-handoff.md)。
tasks.named<Test>("desktopTest") {
    minHeapSize = "128m"
    maxParallelForks = (Runtime.getRuntime().availableProcessors() / 4).coerceIn(1, 4)
    if (!project.hasProperty("releaseChecks")) {
        filter { excludeTestsMatching("*DxfExportMemoryTest") }
    }
}
