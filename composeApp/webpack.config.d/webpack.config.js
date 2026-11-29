// Custom webpack configuration for WASM target
// This file is automatically picked up by Kotlin/JS Gradle plugin

config.resolve = config.resolve || {};
config.resolve.alias = config.resolve.alias || {};

// Exclude problematic modules that don't support WASM
config.resolve.alias["kotest-framework-engine"] = false;
config.resolve.alias["kotest-assertions-core"] = false;
config.resolve.alias["kotest-property"] = false;

// Fallback for Node.js modules
config.resolve.fallback = config.resolve.fallback || {};
config.resolve.fallback.fs = false;
config.resolve.fallback.path = false;
config.resolve.fallback.os = false;

// Disable some webpack optimizations that may cause issues
config.optimization = config.optimization || {};
config.optimization.sideEffects = false;

// Production: start from an empty output directory. Webpack names wasm assets by content
// hash and never removes the previous ones, so the directory accumulated every build since
// August. buildWasmDist ships the whole directory, so it must contain only the current build
// (bd FunnyEnglish-3g9). Development is untouched: its output directory is also used by the dev server.
if (config.mode === "production") {
    config.output.clean = true;
}

console.log("[WASM Webpack] Custom config loaded");
