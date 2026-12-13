# CanBağı — Faz 14.2 Kapanış Raporu (`FINAL_REPORT_23`)

> Tarih: 2026-12-13 · Kapsam: **Faz 14.2 (G1–G3)** · Commitler: `e21dc4d`, kapanış commit'i

## 1. G1 — Git Geçmişi Mutasyon Kalıntısı Denetimi

- `git log --oneline -S"// MUTATION" -- android`: **boş (0 commit)**
- `git log --oneline -S"// MUTATION" -- server`: **boş (0 commit)**
- `git log --oneline -S"verifier = { true }" -- server android/protocol android`: **boş (0 commit)**
- Son 30 commit (`git grep -n "MUTATION" <commit> -- android server`): **30/30 commit temiz (0 eşleşme)**
- `git log --oneline -G"MUTATION|F1[0-9]*_M" -- "android/*/src/main" "server/src/main"`: **boş (0 commit)**
- **Sonuç:** Mutasyon kalıntısı git geçmişine **commit'lenmedi** (`0` commit etkilendi, bu aralıkta mutasyon kalıntılı hiçbir APK commit üzerinden üretilmedi; kalıntı yalnızca yerel çalışma ağacında kalıp Faz 14.1 G1 öncesi temizlendi).

## 2. G2 — Koruma Kapıları (`e21dc4d`)

- **Gradle görevi (`android/build.gradle.kts`):** `verifyNoMutationResidue` (`app/src/main`, `app/src/release`, `core/src/main`, `protocol/src/main`, `../server/src/main`) üzerinde `MUTATION`, `F1[0-9]*_M`, `verifier = { true }`, `return true // mutation` arar ve tüm `assemble*`, `test`, `testStandardDebugUnitTest`, `check` görevlerine bağlıdır. Canlı negatif test (`-PmutationScanExtraDir`) `exit=1` ile kırıldı, temiz kodda `exit=0`.
- **Mutasyon çalıştırıcı (`tools/run_mutation.ps1`):** Repo genelinde başka `*mutat*` betiği yoktu (`Phase8WiringAndMutationTest.kt` hariç); yeni betik başlangıçta `git status --porcelain` kontrolü yapar (kirliyse durur), `try/finally` içinde `git checkout -- <dosya>` çalıştırır ve çıkışta `git diff --exit-code` doğrular. Geçici git reposunda `throw 'simulated crash'` çökme testi dosyayı geri yükledi (`RESTORED_OK=True`, `DIFF_EXIT=0`).
- **Pre-commit hook (`tools/hooks/pre-commit`, `tools/install_hooks.ps1`, `.git/hooks/pre-commit`):** Staged `src/main` / `src/release` `.kt`/`.java` dosyalarında kalıntı varsa commit'i reddeder; geçici repoda canlı testte commit'i `exit=1` ile engelledi.

## 3. G3 — Test Sayıları, Doğrulamalar ve Mutasyon

- **Önceki baz (`FINAL_REPORT_22`):** `374 JVM + 8 Panel = 382 PASS`
- **Faz 14.2 (`python tools\test_inventory.py`):** **`377 JVM + 8 Panel = 385 PASS` (`+3` yeni test, `0` başarısız)**
  - `:protocol:test`: **37/37** · `:core:test`: **29/29** · `:sim:test`: **10/10** · `:app:testStandardDebugUnitTest`: **261/261** (paralel R8/lint G/Ç altında `CaptureGattIsolationTest.kt:128` 100 ms tavanını `171ms` ile aştığı ilk koşum sonrası `--max-workers=2` tam koşumda 261/261 geçti)
  - `:server:test`: **Docker durumu = `KAPALI`** (`PostgresPostGisIntegrationTest` **ORTAM**; non-Docker 8 sınıf **40/40** PASS)
  - `/panel` (`npm run build` + `npm test`): **8/8** Vitest PASS
- **Kontroller:** `lintStandardDebug` (`0` hata), `assembleStandardDebug`/`NflTestDebug`/`StandardRelease`, `verifyNoTestCryptoInRelease`, `verifyNoCleartextInRelease`, `tools\check_16kb.ps1` (release **16 KB UYUMLU**, `zipalign -P 16 -c 4 exit=0`), PowerShell AST (`0` hata), UI kelime taraması (`UI_KT=0`), `git diff --stat 2854e0a~1..HEAD -- android/protocol` **boş**.

| Kod | Mutasyon | Yakalayan Test | Gerçek Başarısızlık Çıktısı | Kontrol |
|---|---|---|---|---|
| `F142_M1` | `android/build.gradle.kts`: `dependsOn(rootProject.tasks.named("verifyNoMutationResidue"))` kaldırıldı (`tools/run_mutation.ps1` ile) | `MutationResidueGuardTest#g2_gradleBuildDefinesAndWiresVerifyNoMutationResidue` (`MutationResidueGuardTest.kt:56`) | `java.lang.AssertionError: assemble, test ve check gorevleri verifyNoMutationResidue gorevine baglanmalidir` | Diğer 2 `MutationResidueGuardTest` + `TxPowerOverrideTest` (`4/4`) geçti |
