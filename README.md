# Pro Se Desk — native Android app

Pro Se Desk is a private case-file assistant for a self-represented litigant. This repository contains the **native Android app**. It is not a web app, not a WebView, and not a wrapper around the old PWA. The UI is built from Android SDK views in Java. The data lives in the app's private SQLite database. The APK is about 0.1 MB.

## Download and install

- **[Download pro-se-desk.apk](https://github.com/justfukkinoff-oss/pro-se-desk/releases/latest/download/pro-se-desk.apk)**
- Download page: https://justfukkinoff-oss.github.io/pro-se-desk/
- Android 8.0 (API 26) or newer.
- Open the APK on the phone. If Android asks, allow "Install unknown apps" for the browser or file manager you used.
- The release APK is signed with a debug key so it installs directly. Build with your own key before store distribution.

## What works

- **Chat with any OpenAI-compatible endpoint.** OpenRouter, NVIDIA NIM, Groq, OpenAI, Together, Fireworks, Ollama, LM Studio or a custom URL. Streaming replies when tools are off.
- **Searchable model picker.** Fetch the model list from the provider or type a custom model name.
- **Clear errors and fallback retries.** Native HTTP has no browser CORS limits. If a provider rejects `temperature`, `tools`, or `stream`, the app retries without that parameter instead of failing the chat.
- **MCP tools.** Streamable HTTP and legacy HTTP+SSE. Presets for DeepWiki, GitMCP and Context7. Tool-call loop with a fallback to plain chat if tools fail or the model does not support them.
- **Case desk.** Cases, parties, tasks, documents (paste text or import `.txt` / `.md`), passage search with citations, memories, deadlines, and a draft editor with text share.
- **Local data.** Keys, cases and chat history stay in the app's private database. Text leaves the phone only to the model or MCP endpoint you configure. No account, no app server, no analytics, no browser cache.
- **No WebView.** No browser engine and no 2 GB cache.

## Not included in 1.0

- PDF and image OCR. Documents are pasted text or `.txt` / `.md` files.
- The old web-only extras (timeline, issues, exhibits, vector embeddings, Word `.docx` export) are not in this native build.

## Build from source

You need JDK 17 or newer and Android SDK platform 34 with build-tools 34.0.0. No Gradle, npm or AndroidX.

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_SDK_ROOT=/path/to/android-sdk
bash android/build.sh
```

The output is `pro-se-desk.apk` in the repository root.

Run the protocol tests (mock HTTP server, no device needed):

```bash
bash android/test-core.sh
```

The live OpenRouter and DeepWiki checks in that test print warnings if the network is down. They do not fail the build.

The build uses `android/debug.keystore` (or decodes `android/debug.keystore.b64` when the keystore is missing) and signs with `apksigner`.

## CI and releases

`.github/workflows/android.yml` runs the core tests, builds the APK on every push to `main` that touches `android/`, and updates GitHub release `android-latest` with asset `pro-se-desk.apk`.

`.github/workflows/deploy.yml` publishes the static download page in `site/` to GitHub Pages.

## Source layout

```
android/app/src/main/AndroidManifest.xml
android/app/src/main/java/com/prosedesk/app/          native screens and tabs
android/app/src/main/java/com/prosedesk/app/core/     JSON, HTTP, chat client, MCP client
android/app/src/main/res/                              theme, colors, icon
android/tools/CoreTest.java                            mock and live protocol tests
android/build.sh                                       aapt2 + javac + d8 + apksigner build
android/test-core.sh                                   JVM test runner
site/index.html                                        static APK download page
pro-se-desk.apk                                        local build output (not committed)
```

## Disclaimer

Pro Se Desk is not a lawyer and does not give legal advice. Verify every citation, date and rule before you file.
