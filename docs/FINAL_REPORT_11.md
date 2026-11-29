# CanBağı — Faz 9.4 Nihai Raporu (`FINAL_REPORT_11`)

**Tarih:** 2026-11-29 · **Kapsam:** Aktif/Hazır Ekran Düzen Düzeltmesi (G1–G7; tasarım sistemi ve metinler değiştirilmedi) · **Fiziksel Cihaz:** Bağlı **DEĞİLDİR** (`CİHAZ TESTİ BEKLİYOR`)

---

## 1. Özet Tablo
| Görev | Durum | Özet |
|---|---|---|
| **G1** Sabit alt eylem çubuğu | **DERLENDİ+TEST GEÇTİ** | `ActiveSosScreen` (`112'yi Ara` + `Çağrıyı Durdur`) ve `ReadySosScreen` (`112'yi Ara`) alt eylem çubukları kaydırılan içeriğin dışına, alta sabitlendi (`navigationBarsPadding`, `20dp` kenar boşluğu, gölgesiz, zemin rengi, üstte ince `HorizontalDivider`). `360×640dp` ve `%200` yazı boyutunda kaydırmadan tam görünür. |
| **G2** Sadeleştirme | **DERLENDİ+TEST GEÇTİ** | Bilgi kartı (`"Şebeke varsa önce 112'yi arayın…"`) varsayılan olarak `"Ayrıntılar"` içinde; ana ekranda ilk açılışta `10 sn` gösterilip kendiliğinden kapanır (kapatılabilir). Durum dairesi `<700dp` ekranda `120dp`, normalde `160dp`. |
| **G3** Alt gezinme çubuğu | **DERLENDİ+TEST GEÇTİ** | `CanBagiBottomNavBar` (`Yardım İste` / `Yakınımdakiler`) hazır ve gönüllü ekranlarında görünür; aktif çağrı sırasında gizlenir (`!isSosActive`), çağrı bitince geri gelir. |
| **G4** Durdurma akışı `09a` | **DERLENDİ+TEST GEÇTİ** | `09a_durdur_neden_sayfasi.png` (`"Çağrıyı neden durduruyorsunuz?"`: Vazgeç / Yardıma gerek kalmadı / Güvendeyim) eklendi; `09` ve `10` korundu. |
| **G5** Test güçlendirme | **DERLENDİ+TEST GEÇTİ** | `F93_M2` anlamlı assertion mesajıyla yeniden doğrulandı; `reduceMotion` gerçek `pulseAlpha` animasyonunu saat ilerleterek sınar (etiketten bağımsız); `PinnedActionBarLayoutTest` (4 test) `360×640dp/%200` sınırlarını doğrular. |
| **G6** 21 PNG ekran görüntüsü | **DERLENDİ+TEST GEÇTİ** | `docs/screens/android/` altındaki tüm set (`01`–`18`, `09a`, `19_kucuk_ekran_360x640_hazir/aktif`) yenilendi; her aktif görüntüde iki düğme, her hazır/gönüllü görüntüde alt gezinme çubuğu `assertIsDisplayed()` ile doğrulandı. |
| **G7** Kapanış | **DERLENDİ+TEST GEÇTİ** | Temiz Gradle (`clean` + 84 görev, 0 hata), lint, `/panel` (`8/8` Vitest, `axe=0`), token taraması (`0`), `tools/session/*.ps1` Parser (`0` hata), **4/4 mutasyon yakalandı**. |

---

## 2. Modül Modül Test Sayıları (`TEST_INVENTORY.md`, Önceki 231 ile Karşılaştırma)
| Modül | `FINAL_REPORT_10` | `FINAL_REPORT_11` | Fark | Başarısız |
|---|---:|---:|---:|---:|
| `:protocol` | 37 | **37** | 0 | 0 |
| `:core` | 29 | **29** | 0 | 0 |
| `:server` | 42 | **42** | 0 | 0 |
| `:sim` (`tools/sim`) | 10 | **10** | 0 | 0 |
| `:app` | 105 | **111** | **+6** | 0 |
| `/panel` (Vitest) | 8 | **8** | 0 | 0 |
| **Toplam** | **231** | **237** | **+6** | **0** |

---

## 3. Faz 9.4 Mutasyon Tablosu (4/4 YAKALANDI)
| ID | Mutasyon | Durum | Yakalayan Gerçek Test | Assertion (İlk 3 Satır) |
|---|---|---|---|---|
| `F94_M1` | `VictimSosController`: `"Son yayın"` sayacını `5 sn` sabitle (`F93_M2` tekrarı) | **YAKALANDI** | `VictimScreenPanicUiTest.t1_g2_realBroadcastLivenessNeverFakes5SecAndDetectsStall` | `java.lang.AssertionError: Son yayın saniyesi gerçek zaman farkı (4 sn) olmalı, sabit sahte 5 sn olmamalı expected:<4> but was:<5>` |
| `F94_M2` | `ActiveSosScreen`: `reduceMotion`'ı gerçek nabız animasyonunda yok say | **YAKALANDI** | `VictimScreenPanicUiTest.t1_g5b_reduceMotionControlsRealPulseAlphaAnimationOverTime` | `java.lang.AssertionError: reduceMotion=true iken gerçek nabız alpha değeri 1 sn boyunca sabit kalmalı (başlangıç=0.30992398, 1sn=0.34989068)` |
| `F94_M3` | `ActiveSosScreen`: sabit alt eylem çubuğunu kaydırılan içeriğe geri taşı | **YAKALANDI** | `PinnedActionBarLayoutTest.g1_activeScreen360x640Font200_call112AndStopButtonsVisibleInsideViewportWithoutScrolling` | `java.lang.AssertionError: 112'yi Ara düğmesi 360x640/%200 ekranda kaydırmadan sınırlar içinde olmalı (bottom=670.5.dp, viewport=640.0.dp)` |
| `F94_M4` | `ReadySosScreen`: sabit 112 alt çubuğunu kaydırılan içeriğe geri taşı | **YAKALANDI** | `PinnedActionBarLayoutTest.g1_readyScreen360x640Font200WithWarningBanner_call112VisibleInsideViewportWithoutScrolling` | `java.lang.AssertionError: Assert failed: The component is not displayed!` |

---

## 4. Cihaz Testi Bekleyenler (`CİHAZ TESTİ BEKLİYOR`)
- Gerçek fiziksel telefonda sistem gezinme çubuğu (`navigationBarsPadding` + jest çubuğu) ile sabit alt eylem çubuğunun görsel hizalaması.
- Gerçek Android cihazda `ANIMATOR_DURATION_SCALE == 0` ayarıyla nabız halkası davranışı, BLE yayın/tarama ve dokunsal titreşim.
