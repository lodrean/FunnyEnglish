// Custom task to build WASM distribution without webpack issues

import java.security.MessageDigest

// Прод-бандл WASM → build/wasm-dist: каталог раздаётся статикой как есть, вход — index.html (bd FunnyEnglish-3g9).
//
// Что входит в бандл:
//  1. вывод webpack — composeApp.js и хэшированные wasm-ассеты: приложение и skiko.
//     Файл skiko.wasm по имени бандл не запрашивает — внутри бандла это <hash>.wasm относительно страницы;
//  2. composeResources — шрифты/drawable/strings, fetch("composeResources/…") от страницы;
//  3. index.html — кастомная оболочка (полифилл crypto.randomUUID, тема, спиннер).
//
// Sync, а не Copy: в build/wasm-dist остаётся ровно текущая сборка — старые wasm-хэши
// и протухшие composeResources не доживают до деплоя.

val webpackOutputDir = "build/kotlin-webpack/wasmJs/productionExecutable"
val processedResourcesDir = "build/processedResources/wasmJs/main"

tasks.register<Sync>("buildWasmDist") {
    group = "wasm"
    description = "Builds WASM distribution files (complete static bundle in build/wasm-dist)"

    // Оба каталога ниже — выходы этих задач, зависимость обязана быть явной. Раньше composeResources
    // читались из build/dist/wasmJs/productionExecutable БЕЗ зависимости от wasmJsBrowserDistribution:
    // каталог не пересобирался с августа, шрифты не попадали в бандл → MissingResourceException, пустой экран.
    dependsOn("wasmJsBrowserProductionWebpack", "wasmJsProcessResources")

    // Copy compiled WASM files: composeApp.js, <hash>.wasm (приложение + skiko), LICENSE.
    // Вывод production-webpack чистится перед сборкой (output.clean в webpack.config.d) — здесь только текущий бандл.
    from(webpackOutputDir) {
        include("*.js", "*.wasm", "*.LICENSE.txt")
    }
    // Compose resources (fonts/drawable/strings) — БЕЗ них пустой экран после сплэша:
    // MissingResourceException nunito_regular.ttf (2026-11-23)
    from(processedResourcesDir) {
        include("composeResources/**")
        // в processedResources живут пустые каталоги старых имён пакетов (com.funnyenglish…, coil, koin)
        includeEmptyDirs = false
    }
    // Кастомный index.html — последний source, побеждает сгенерированный
    from("src/wasmJsMain/resources") {
        include("**/*.html", "**/*.css", "**/*.js")
    }

    into("build/wasm-dist")

    // Источники читаются по фиксированным путям KGP: если layout сменится, падать здесь, а не пустым бандлом в проде
    doFirst {
        listOf(
            "$webpackOutputDir/composeApp.js",
            "$processedResourcesDir/composeResources"
        ).forEach { path ->
            if (!layout.projectDirectory.file(path).asFile.exists()) {
                throw GradleException(
                    "buildWasmDist: не найден '$path' — сменился вывод Kotlin Gradle plugin? " +
                        "Обновить пути в composeApp/build-wasm-distribution.gradle.kts"
                )
            }
        }
    }

    // Cache-busting: в раздаваемом index.html ?v= подставляется автоматически — хэш composeApp.js.
    // В dist больше нет старых wasm-хэшей, поэтому закэшированный старый composeApp.js (ссылающийся на них)
    // должен развалидироваться новым URL (ручной бамп v= из грабли №70 больше не нужен).
    val composeAppJs = layout.projectDirectory.file("$webpackOutputDir/composeApp.js")
    var scriptStamp: String? = null
    filesMatching("*.html") {
        filter { line ->
            val stamp = scriptStamp ?: MessageDigest.getInstance("SHA-256")
                .digest(composeAppJs.asFile.readBytes())
                .joinToString("") { "%02x".format(it) }
                .take(12)
                .also { scriptStamp = it }
            line.replace(Regex("""composeApp\.js(\?v=[^"']*)?(?=\x22)"""), "composeApp.js?v=$stamp")
        }
    }

    doLast {
        println("✅ WASM distribution built in build/wasm-dist/")
        println("📁 Run: python -m http.server 8085 --directory build/wasm-dist")
    }
}

tasks.register<Exec>("serveWasm") {
    group = "wasm"
    description = "Serve WASM distribution with Python HTTP server"
    dependsOn("buildWasmDist")

    workingDir("build/wasm-dist")
    commandLine("python", "-m", "http.server", "8085")
}

// Staging-приёмка: бандл раздаётся nginx'ом admin-контейнера через bind-mount
// docker/staging-wasm-dist (bd FunnyEnglish-7jj). Контейнеру достаточно
// пересоздать один раз; обновление содержимого — просто повторный запуск этой
// таски, nginx отдаёт смонтированный каталог без рестарта. Раньше бандл жил
// docker cp'ем внутри файловой системы контейнера и терялся при любом
// --force-recreate.
tasks.register<Sync>("deployStagingWasm") {
    group = "wasm"
    description = "Sync build/wasm-dist into docker/staging-wasm-dist (staging nginx bind-mount)"
    dependsOn("buildWasmDist")

    from(layout.buildDirectory.dir("wasm-dist"))
    into(rootProject.layout.projectDirectory.dir("docker/staging-wasm-dist"))
}
