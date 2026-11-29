# CanBağı — Faz 9.3 Nihai Raporu (`FINAL_REPORT_10`)

**Tarih:** 2026-11-29 · **Kapsam:** Kullanıcı Tarafı Tasarım + 6 Ekran Düzeltmesi (yeni özellik yok) · **Fiziksel Cihaz:** Bağlı **DEĞİLDİR** (`CİHAZ TESTİ BEKLİYOR`)

---

## 1. Özet Tablo
| İş Paketi | Durum | Not |
|---|---|---|
| Tasarım Sistemi (`docs/DESIGN_SYSTEM.md` + `CanBagiDesignSystem.kt` + T2) | **DERLENDİ+TEST GEÇTİ** | 26 açık+koyu renk çifti WCAG AA (`≥4.5:1`); ekran dosyalarında sabit renk/boyut = `0` |
| Ekran 1: Hazır (`ReadySosScreen`, G1, G4) | **DERLENDİ+TEST GEÇTİ** · Haptik/gerçek BT **CİHAZ BEKLİYOR** | `240dp`/`200dp` SOS dairesi, `1/2/3/4+` seçici, tek öncelikli uyarı bandı, konum/yayın metni YOK |
| Ekran 2: Aktif (`ActiveSosScreen`, G2, G5, G6b/e) | **DERLENDİ+TEST GEÇTİ** · OLED pil/nabız **CİHAZ BEKLİYOR** | `#000000` koyu tema, tıklanamaz `160dp` durum dairesi (`reduceMotion` uyumlu), gerçek `Son yayın` sayacı + `aralık×3` durma uyarısı |
| Durdurma Onay Alt Sayfası (`StopSosBottomSheetOverlay`, G3) | **DERLENDİ+TEST GEÇTİ** | Tek *"Çağrıyı Durdur"* → *"Çağrıyı neden durduruyorsunuz?"*, üstte baskın `72dp` *"Vazgeç, çağrı sürsün"*, iki ayrı tombstone akışı |
| Ekran 3: Gönüllü (`VolunteerNearbySection`, G6c/d) | **DERLENDİ+TEST GEÇTİ** | Sakin bilgi kartı, internet + `Bekleyen: N`, `"N kez duyuldu"` (`gözlem/güncelleme` yok), 2 sekmeli `64dp` alt çubuk + debug dişli |
| Ekran 4: 4 Perdelik Kurulum Sihirbazı (`OnboardingWizardScreen`, G6a) | **DERLENDİ+TEST GEÇTİ** | 7→4 perde, `TASLAK: hukuki görüş bekliyor`, `RSSI/ADR` yok (`sinyal gücü`), `56dp` onay kutusu |
| Ekran Görüntüleri (T3 — 20 PNG, `docs/screens/android/`) | **DERLENDİ+TEST GEÇTİ** | Eski 14 PNG silindi; `01_hazir.png`..`19_kucuk_ekran_360x640_aktif.png` üretildi |
| Kapanış Doğrulaması + 9 Mutasyon (T4, T5) | **DERLENDİ+TEST GEÇTİ** | 79 Gradle görevi + `/panel` + `0` yasak/token ihlali + 5 `.ps1` Parser + **9/9 mutasyon** |

---

## 2. Ekran Ekran Sonuç
- **Ekran 1 (Hazır):** Açık tema (`#FFFFFF`), üstte Pil + yalnızca test derlemesinde `TEST` etiketi ve dişli; en fazla 1 öncelikli uyarı bandı (`rıza > Bluetooth > izin > konum`); dev `240dp` (`<700dp` ekranda `200dp`) `"YARDIM İSTE / Enkazdayım"` dairesi; `1, 2, 3, 4+` (`64dp`) seçici; altta `64dp` `"112'yi Ara"` + `16sp` alt bilgi. Konum/yayın metni gösterilmez (G1).
- **Ekran 2 (Aktif):** Koyu tema (`#000000`), `liveRegion=polite` *"Çağrınız yayında"*, tıklanamaz `160dp` nabız halkalı durum dairesi (G5, `reduceMotion` saygılı), 3 satırlık durum kartı (eski konum yalnızca Konum satırında sarı; yayın durduysa kırmızı tıklanabilir yeniden başlatma; pil `≤%15` `PowerStateMachine` uyarısı), varsayılan kapalı *"Ayrıntılar"* (gerçek 1 sn sayaçlı `"Son yayın"` — G2), kapatılabilir bilgi kartı, `"112'yi Ara"` + nötr `"Çağrıyı Durdur"`.
- **Durdurma Alt Sayfası:** Üstte baskın dolu bilgi renginde `72dp` *"Vazgeç, çağrı sürsün"*, altta *"Yardıma gerek kalmadı"* (iptal tombstone) ve *"Güvendeyim"* (güvendeyim tombstone) + ikinci onay adımı (G3).
- **Ekran 3 (Gönüllü):** 2 sekmeli alt çubuk (`Yardım İste`, `Yakınımdakiler`); 3. sekme yok; bilgi kartı, internet satırı + `Bekleyen: N`, `"X dk önce duyuldu"` + `"N kez duyuldu"`, `"Gönderildi"` / `"Telefonda saklandı — internet bekleniyor"`, kapalı `"Ayrıntılar"` içinde 16sp kısa kimlik, boş durum kartı.
- **Ekran 4 (Sihirbaz):** 4 ilerleme noktası, 4 perde (`CanBağı nedir?`, `İznimiz`, `İzinler`, `Pil ayarı ve hazırsınız`), tek cümlelik `Build.MANUFACTURER` pil rehberi.

---

## 3. Test Sayıları (`TEST_INVENTORY.md`) ve 9 Mutasyon Tablosu

### Modül Modül Test Sayıları (Önceki 218 ile Karşılaştırma)
| Modül | `FINAL_REPORT_9` | `FINAL_REPORT_10` | Fark | Başarısız |
|---|---:|---:|---:|---:|
| `:protocol` | 37 | **37** | 0 | 0 |
| `:core` | 29 | **29** | 0 | 0 |
| `:server` | 42 | **42** | 0 | 0 |
| `:sim` (`tools/sim`) | 10 | **10** | 0 | 0 |
| `:app` | 92 | **105** | **+13** | 0 |
| `/panel` (Vitest) | 8 | **8** | 0 | 0 |
| **Toplam** | **218** | **231** | **+13** | **0** |

### Faz 9.3 Mutasyon Tablosu (T4 — 9/9 YAKALANDI)
| ID | Mutasyon | Durum | Yakalayan Tekil Test | Assertion (İlk Satırlar) |
|---|---|---|---|---|
| `F93_M1` | Kapalıyken konum uyarısını göster | **YAKALANDI** | `VictimScreenPanicUiTest.t1_g1_readyScreenShowsZeroLocationOrBroadcastText` | `java.lang.AssertionError: Çağrı kapalıyken konumsuz/konum uyarısı görünmemeli:` |
| `F93_M2` | `"Son yayın"` sayacını 5 sn'ye sabitle | **YAKALANDI** | `VictimScreenPanicUiTest.t1_g2_realBroadcastLivenessNeverFakes5SecAndDetectsStall` | `java.lang.AssertionError` |
| `F93_M3` | Aktif durum dairesini tıklanabilir yap | **YAKALANDI** | `VictimScreenPanicUiTest.t1_g5_activeStatusCircleIsNonClickableAndBlocksSecondSos` | `java.lang.AssertionError: Aktif durum dairesi tıklanamaz olmalı (ikinci SOS başlatılamaz) expected null, but was:<AccessibilityAction...>` |
| `F93_M4` | `"Vazgeç"`i iptal seçeneğinin altına al | **YAKALANDI** | `VictimScreenPanicUiTest.t1_g3_stopBottomSheetHasDominantVazgecOnTopAndPreventsAccidentalStop` | `java.lang.AssertionError: Vazgeç düğmesi iptal seçeneğinin ÜSTÜNDE ve baskın olmalı` |
| `F93_M5` | Ham enum'u UI'a geri koy | **YAKALANDI** | `VictimScreenPanicUiTest.t1_g6_noRawEnumsOrJargonInActiveVolunteerAndWizardScreens` | `java.lang.AssertionError: UI ve sihirbazda yasak terim/ham enum ('ACTIVE') bulunmamalı:` |
| `F93_M6` | Sihirbaza `"RSSI"` geri koy | **YAKALANDI** | `VictimScreenPanicUiTest.t1_g6_noRawEnumsOrJargonInActiveVolunteerAndWizardScreens` | `java.lang.AssertionError: UI ve sihirbazda yasak terim/ham enum ('RSSI') bulunmamalı:` |
| `F93_M7` | Animasyon reduce-motion'ı yok say | **YAKALANDI** | `VictimScreenPanicUiTest.t1_reduceMotionMarksStaticRingAndAllTouchTargetsAtLeast56dp` | `java.lang.AssertionError: Failed: assertExists. \| Reason: Expected exactly '1' node ... 'Yayın aktif durum halkası sabit'` |
| `F93_M8` | Dokunma alanını `40dp`'ye düşür | **YAKALANDI** | `VictimScreenPanicUiTest.t1_reduceMotionMarksStaticRingAndAllTouchTargetsAtLeast56dp` | `java.lang.AssertionError: Kişi seçici >= 56dp olmalı` |
| `F93_M9` | Rıza yokken uyarı bandını kaldır | **YAKALANDI** | `VictimScreenPanicUiTest.t1_g4_warningBannerPriorityAndNoConsentBannerShownOnAttempt` | `java.lang.AssertionError: expected:<NO_CONSENT> but was:<BLUETOOTH_OFF>` |

---

## 4. Kendi Bulduğumuz Hatalar ve Tasarım Dışı Kararlar
- **Bulunan hata 1:** `StopSosBottomSheetOverlay` ilk sürümde `Box` içinde `ActiveSosScreen` düğmelerinin üstüne biniyordu; onay sayfası açıkken gövde yerine doğrudan görünür olacak şekilde taşındı (dokunma alanı çakışması = 0, kaydırmasız erişim).
- **Bulunan hata 2:** `OnboardingAndConsentComposeTest` yeni `240dp` SOS dairesiyle Robolectric 470dp sınırının altına kayan 112 düğmesine ulaşamıyordu; `verticalScroll` + `performScrollTo()` ile düzeltildi.
- **Tasarım dışı kalan karar:** Yok; tüm ekranlar ve token'lar belirtilen tasarım sistemine birebir uyarlanmıştır.

---

## 5. Güvenmediğimiz 5 Nokta (`CİHAZ TESTİ BEKLİYOR`)
1. Gerçek Android cihazda `Settings.Global.ANIMATOR_DURATION_SCALE` değişiminin canlı olarak algılanması (şu an aktivite açılışında `remember` ile okunuyor).
2. `AndroidBleAdvertiser.lastSuccessMonotonicMs()` yalnızca `onStartSuccess` anında güncellenir; uzun süreli periyodik BLE reklam yenileme canlılığının gerçek donanımda `aralık×3` eşiğiyle sınanması gerekir.
3. `LocalHapticFeedback.performHapticFeedback(LongPress)` hissiyatı farklı OEM titreşim motorlarında değişiklik gösterebilir.
4. `ActiveSosScreen` %200 yazı boyutunda gerçek küçük ekranlarda (`360×640dp`) dikey kaydırma ergonomisi gerçek elle denenmelidir.
5. `MainActivity` geliştirici dişli paneli (sunucu URL / Seans Raporu) gerçek 2-telefon seansında henüz kullanılmadı.
