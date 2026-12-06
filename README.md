# TT Bot Blocker (Android, AccessibilityService)

Buka folder ni dalam Android Studio (Open > pilih folder TTBotBlocker), tunggu Gradle sync, Run ke fon.
- minSdk 26, targetSdk 36. Naikkan compileSdk/targetSdk bila API 37 (Android 17) ada kat SDK Manager.
- Kalau selector TikTok tak match (UI dia selalu berubah), tekan butang "Log" kat popup, buka Logcat tag TTBB,
  tengok desc/text butang "..." dan "Block", lepas tu update MORE_DESCS / BLOCK_WORDS dalam BotBlockerService.kt.
- Heuristik bot ada dalam BotDetector.kt.

## v0.2.0
- Upload list username (.txt) kat app. Satu @username satu baris, baris `#` diabaikan. Progress disimpan, boleh sambung.
- Mod List: scroll senarai Followers macam orang (swipe rawak), cari nama dalam list, buka profil, block.
- Mod Turbo, rehat automatik tiap N akaun, skrin kekal hidup, tunggu butang keluar (poll) bukan tunggu buta.
