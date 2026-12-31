# Legacy Backup Export Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a plain-JSON `.cmbackup` export to the legacy `:app` so users can migrate accounts, reading history, favorites, bookmarks, settings and download metadata to the new `Copy漫畫` app.

**Architecture:** Add a pure `LegacyBackupFormat` object (JSON envelope + validation + file naming) and a context-aware `LegacyBackupExporter` that gathers existing stores; wire a warning + SAF export flow into `SettingsActivity`. No new dependencies.

**Tech Stack:** Kotlin, Android `org.json`, `Properties`, `CookieManager`, SAF (`ACTION_CREATE_DOCUMENT`), JUnit.

**Spec:** `docs/superpowers/specs/2026-12-31-native-manga-ui-design.md`

## Global Constraints

- No backup password: `.cmbackup` is plain UTF-8 JSON; show explicit plaintext warning before export; never log account/password/token.
- Legacy `:app` behavior unchanged except Settings export addition.
- Exclude device-specific `downloadTreeUri` from portable settings.
- Use existing Android dependencies only; no new libraries.

## Review Focus

- Missing/empty stores (no account, no token, no bookmarks, no downloads) still produce a valid export.
- Malformed or wrong-version `.cmbackup` rejected with a clear message.
- Export failure (SAF canceled/unwritable) must not crash or alter app data.

---

### Task 1: Legacy backup format

**Files:**
- Create: `app/src/main/java/top/fumiama/copymangaweb/backup/LegacyBackupFormat.kt`
- Test: `app/src/test/java/top/fumiama/copymangaweb/LegacyBackupFormatTest.kt`

**Interfaces:**
- Produces:
  - `LegacyBackupFormat.FORMAT = "copymanga-backup"`
  - `LegacyBackupFormat.VERSION = 1`
  - `fun build(data: JSONObject, exportedAt: Long, appVersion: String): String`
  - `fun parseData(json: String): JSONObject`
  - `fun suggestedFileName(now: Long = System.currentTimeMillis()): String`
  - `fun portableSettings(properties: Properties): JSONObject`

- [ ] **Step 1: Write failing tests** for envelope fields, roundtrip, wrong format/version rejection, settings filtering (`downloadTreeUri` excluded), suggested filename.
- [ ] **Step 2: Run `.\gradlew.bat :app:testDebugUnitTest --tests "*LegacyBackupFormatTest" --console=plain`** and confirm failure.
- [ ] **Step 3: Implement `LegacyBackupFormat`** with UTF-8 JSON, ISO-8601 `exportedAt`, and `Properties` filtering.
- [ ] **Step 4: Re-run tests** and confirm pass.
- [ ] **Step 5: Commit** `feat: add legacy backup format`.

### Task 2: Legacy data collector/exporter

**Files:**
- Create: `app/src/main/java/top/fumiama/copymangaweb/backup/LegacyBackupExporter.kt`

**Interfaces:**
- Produces:
  - `fun summary(context: Context): String`
  - `fun buildJson(context: Context, archivedAt: Long = System.currentTimeMillis()): String`

- [ ] **Step 1: Implement collection** of portable settings, account/password (`LocalCredentialStore`), site token cookie (`CookieManager`), novel shelf, novel reading history, novel bookmarks, `dl_record.json`, `novel_downloads.json`, manga chapter-navigation XML (best effort).
- [ ] **Step 2: Add unit-testable helper(s)** for raw JSON bookmarks/download parsing; run tests.
- [ ] **Step 3: Commit** `feat: collect legacy app data for backup`.

### Task 3: Settings export button + SAF flow

**Files:**
- Modify: `app/src/main/res/layout/activity_settings.xml`
- Modify: `app/src/main/java/top/fumiama/copymangaweb/activity/SettingsActivity.kt`

**Interfaces:**
- Request code `EXPORT_ALL_DATA_REQUEST = 44`; writes `LegacyBackupExporter.buildJson` to selected Uri in UTF-8.

- [ ] **Step 1: Add button** 「匯出所有資料（含帳號密碼明文）」 and click handler showing summary + warning dialog.
- [ ] **Step 2: Add `ACTION_CREATE_DOCUMENT`** result handling and error/success toasts.
- [ ] **Step 3: Compile debug** `.\gradlew.bat :app:compileDebugKotlin`.
- [ ] **Step 4: Commit** `feat: add all-data export to legacy settings`.

### Task 4: Version bump, verification, release

**Files:**
- Modify: `app/build.gradle`, `README.md`, `PROJECT_STATUS.md`, design doc if needed.

- [ ] **Step 1: Bump to `2.3.13-web` / `2026123101`** and document export.
- [ ] **Step 2: Run unit tests + assembleRelease + signature verification.**
- [ ] **Step 3: Commit, tag `web2.3.13`, push, create GitHub release and install APK on test device.**
