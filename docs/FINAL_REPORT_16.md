# FINAL_REPORT_16 — Faz 10.1 (Kısa)

**Tarih:** 2026-12-03 · **Durum:** KAPANDI · **Kapsam:** Yalnızca G1–G5 (dondurulmuş)

> Not: Gerçek Android cihaz / BLE radyo testi yapılmamıştır (**CİHAZ TESTİ BEKLİYOR**); tüm doğrulamalar JVM + Robolectric + Android Lint + release 16 KB denetimi ile yapılmıştır.

## 1. Görev Sonuçları

| Görev | Durum | Özet & Kanıt |
|---|---|---|
| **G1** Güvenlik kartı görünür | TAMAM | `NearbyAroundMeScreen` içinde `"Yapı tehlikeli olabilir. Önce 112'yi arayın ve yerinizi bildirin."` (`nearby_safety_info_card`) özet kartının hemen altına sabitlendi (turuncu kompakt kart, `maxLines = 2`); liste aşağıda bağımsız kayar. `PinnedActionBarLayoutTest.g1_nearby360x640Font200_safetyCardVisibleImmediatelyBelowSummaryWithoutScrolling` (360x640dp, %200 yazı) GEÇTİ. |
| **G2** Ara ekranı kimlik satırı | TAMAM | `FollowSignalScreen` başlığının altına `NearbyCallItem.followSummaryLabel()` ile `"4 dk önce duyuldu · 2 kişi"` (`follow_target_summary`) eklendi; `kisa_id` ve mesafe YOK. `NearbyAndFollowUiTest.g2_followScreenShowsTargetSummaryMatchingListRowWithoutKisaIdOrDistance` GEÇTİ. |
| **G3** Özet sayısı rengi | TAMAM | Çevremde özet kartındaki sayı (`nearby_summary_count_number`) `colors.primaryAction` yerine `colors.textPrimary` yapıldı (kırmızı yalnızca SOS/hata için). `DesignSystemContrastTest.g3_nearbySummaryCountUsesPrimaryTextNotRed` GEÇTİ. |
| **G4** Eski metin & kullanılmayan kaynak temizliği | TAMAM | `strings.xml` içinden kullanılmayan 69 anahtar (`safety_notice`, `volunteer_warning`, `wizard_step1_body`, `btn_call_112`, `volunteer_empty` vb.) silindi; `android/app/build.gradle.kts` içinde `lint { error += "UnusedResources" }` etkinleştirildi (`:app:lintStandardDebug` **0 hata**). `NearbyAndFollowUiTest.g4_noResValuesFilesContainLegacyRescuerText` GEÇTİ; yasak ifade taraması **0 eşleşme**. |
| **G5** Küçük ekran (360x640dp) içerik yüksekliği | TAMAM | Alt sekme çubuğu `56.dp` yapıldı. `PinnedActionBarLayoutTest.g5_compact360x640_scrollableContentAtLeast200dpOnReadyNearbyAndFollow` ile Hazır, Çevremde ve Ara ekranlarında kaydırılan içerik alanının `>= 200dp` olduğu doğrulandı. `docs/screens/android/20_kucuk_ekran_hazir.png`, `21_kucuk_ekran_cevremde.png`, `22_kucuk_ekran_ara.png` (ve ilgili liste/ara görüntüleri) yenilenip görsel olarak incelendi. |

## 2. Doğrulama & Test Sayısı (Önceki: 268)

| Modül / Kontrol | Önceki | Şimdi | Durum |
|---|---:|---:|---|
| `:protocol:test` | 37 | 37 | GEÇTİ |
| `:core:test` | 29 | 29 | GEÇTİ |
| `:server:test` | 42 | 42 | GEÇTİ |
| `:sim:test` | 10 | 10 | GEÇTİ |
| `:app:testStandardDebugUnitTest` | 142 | 147 | GEÇTİ (+5 yeni test) |
| `/panel` (`npm run build && npm test`) | 8 | 8 | GEÇTİ |
| **Toplam Test** | **268** | **273** | **+5, 0 hata** |
| `:app:lintStandardDebug` (`UnusedResources` = error) | — | 0 hata | GEÇTİ |
| Release güvenliği (`verifyNoTestCryptoInRelease`, `verifyNoCleartextInRelease`) | — | OK | GEÇTİ |
| Release APK 16 KB (`tools/check_16kb.ps1`) | — | `zipalign -P 16` exit=0, tüm `.so` `16384` | 16 KB UYUMLU |
| Yasak ifade taraması (`res/values*` + `ui/`) | — | 0 eşleşme | GEÇTİ |

## 3. Mutasyon Tablosu

| ID | Mutasyon | Yakalayan Test & Sonuç |
|---|---|---|
| `F101_M1` | `nearby_safety_info_card` listenin sonuna taşındı (`NearbyAndFollowScreens.kt`) | `PinnedActionBarLayoutTest.g1_nearby360x640Font200_safetyCardVisibleImmediatelyBelowSummaryWithoutScrolling` — **YAKALANDI** (`java.lang.AssertionError at PinnedActionBarLayoutTest.kt:293`, geri alındı) |
| `F101_M2` | `follow_target_summary` satırı kaldırıldı (`NearbyAndFollowScreens.kt`) | `NearbyAndFollowUiTest.g2_followScreenShowsTargetSummaryMatchingListRowWithoutKisaIdOrDistance` — **YAKALANDI** (`java.lang.AssertionError at NearbyAndFollowUiTest.kt:304`, geri alındı) |

## 4. Kendi Bulduğum Hatalar (Düzeltildi)

1. **`Phase2Screens.kt` mükerrer `testTag`:** `ready_scrollable_content` eklenirken `ActiveSosScreen` içindeki eşleşen blok da aynı etiketi almıştı; `active_scrollable_content` olarak ayrıldı.
2. **Testteki ölü kaynak referansı (`power_saving_tip`):** Kullanılmayan 67 anahtar temizlenince `SosScreenPowerAuditTest` eski `R.string.power_saving_tip` anahtarını kullanıyordu; gerçek ekrandaki `R.string.active_power_tip` anahtarına yönlendirildi.
3. **Alt dize eşleşmesinden kalan 2 kullanılmayan kaynak:** İlk temizlikte `btn_call_112` ve `volunteer_empty` anahtarları `btn_call_112_short` / `volunteer_empty_hint` alt dizesi yüzünden kalmıştı; `UnusedResources` lint hatası yakaladı, silinip lint 0 hata ile doğrulandı.
