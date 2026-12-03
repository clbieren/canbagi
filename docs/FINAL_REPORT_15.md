# CanBağı — Faz 10 Nihai Raporu (`FINAL_REPORT_15`)

**Tarih:** 2026-12-03 · **Kapsam:** `"Çevremde"` Sekmesi + `"Ara"` (Çağrıyı Takip Et) + Apple Tarzı Tasarım Dili (G1–G8; yalnızca Android, kullanıcı giriş/hesap ekranı yok) · **Fiziksel Cihaz:** Bağlı **DEĞİLDİR** (`CİHAZ TESTİ BEKLİYOR`)

---

## 1. Özet Tablo
| Görev | Durum | Özet |
|---|---|---|
| **G1** Tasarım Sistemi (`CanBagiDesignSystem.kt` + `docs/DESIGN_SYSTEM.md`) | **DERLENDİ+TEST GEÇTİ** | Açık (`#F2F2F7`/`#FFFFFF`/`#D70015`/`#0040DD`) & koyu (`#000000`/`#1C1C1E`/`#FF453A`/`#0A84FF`) token'ları; 26 çift WCAG AA (`≥4.5:1`, açık yeşil `#248A3D` → `#1B7230` düzeltmesi belgelendi); 20dp kartlar, kapsül düğmeler, 56dp segmentli seçici, 36×5dp grabber, Material Rounded simgeler, %94 opak alt çubuk (BLUR YOK) + kırmızı rozet (`1–9`/`9+`). |
| **G2** Ekranların Yeni Görünümü (`Phase2Screens.kt`, `OnboardingWizardScreen.kt`) | **DERLENDİ+TEST GEÇTİ** | Hazır ekranda `#F2F2F7` zemin, tam genişlik 56dp segmentli kişi seçici (`1/2/3/4+`), sabit alt `112` çubuğu; Aktif ekranda `#000000` gruplanmış satırlar; Durdurma/Güvendeyim bottom sheet'lerde grabber; Sihirbazda 34sp büyük başlık. |
| **G3** `"Çevremde"` Sekmesi (`NearbyAroundMeScreen`) | **DERLENDİ+TEST GEÇTİ** · Gerçek BLE tarama **CİHAZ BEKLİYOR** | `"Yakınımdakiler"` kaldırıldı; büyük başlık, özet kartı (`"N çağrı duyuluyor"` / boş durum), dinleme/BT/izin satırı, en güçlü güncel sinyal üstte gruplanmış liste (3 çubuk + metin, 30 dk+ `"Eski"`), mesafe/metre YOK, altta kalıcı `"Yapı tehlikeli olabilir. Önce 112'yi arayın ve yerinizi bildirin."` (**METİN: güvenlik/hukuki görüş bekliyor**), rıza kapısı. |
| **G4** `"Ara"` Ekranı (`FollowSignalScreen` + `FollowSignalController`) | **DERLENDİ+TEST GEÇTİ** · Gerçek BLE/haptik **CİHAZ BEKLİYOR** | Mevcut `:core SearchEngine` (medyan+EMA+histerezis) bağlı; 240dp/200dp `Isınıyor`/`Soğuyor`/`Aynı`/`Sinyal yok` dairesi, gerçek `Son duyulma` sayacı + 8 sn zaman aşımı, saniyede maks 3 darbe titreşim (`Soğuyor`'da 0), 17sp uyarı kartı, sabit `112`/`Geri` çubuğu, `FLAG_KEEP_SCREEN_ON` YALNIZCA Ara ekranında ve çıkışta `clearFlags` ile temizlenir. |
| **G5** Testler & 7 Mutasyon (`NearbyAndFollowUiTest`, `PinnedActionBarLayoutTest`, `SosScreenPowerAuditTest`) | **DERLENDİ+TEST GEÇTİ** | Tüm yeni ve mevcut `:app` testleri (`142/142`) yeşil; **7/7** hedefli mutasyon yalnızca kendi tekil testiyle yakalandı. |
| **G6** 22 Yeni Ekran Görüntüsü (`docs/screens/android/`) | **DERLENDİ+TEST GEÇTİ** | Eski set silindi; `01_hazir.png`–`19_sihirbaz_4.png` (`1080×2400`) + `20_kucuk_ekran_hazir.png`–`22_kucuk_ekran_ara.png` (`360×640`) üretildi ve doğrulandı. |
| **G7** Seans Kılavuzu & Rapor (`docs/SESSION_GUIDE.md`, `SessionRecorder.kt`) | **DERLENDİ+TEST GEÇTİ** | `S13`, `S14`, `S15` senaryoları ve `FOLLOW_SESSION` olayı (kısaltılmış `kisa_id`, Isınıyor/Soğuyor geçişi, zaman aşımı, ortalama aralık) eklendi. |
| **G8** Kapanış | **DERLENDİ+TEST GEÇTİ** | Temiz Gradle (`clean` + 131 görev: debug+release APK, lint, release kontrolleri), `/panel` (`8/8`, `axe=0`), Release APK 16 KB (`zipalign -P 16` + 8/8 `.so` `16384`), UI token (`0`), UI eski metin (`0`), PowerShell Parser (`0`). |

---

## 2. Modül Modül Test Sayıları (`TEST_INVENTORY.md`, Önceki 259 ile Karşılaştırma)
| Modül | `FINAL_REPORT_13` | `FINAL_REPORT_15` | Fark | Başarısız |
|---|---:|---:|---:|---:|
| `:protocol` | 37 | **37** | 0 | 0 |
| `:core` | 29 | **29** | 0 | 0 |
| `:server` | 42 | **42** | 0 | 0 |
| `:sim` (`tools/sim`) | 10 | **10** | 0 | 0 |
| `:app` | 133 | **142** | **+9** | 0 |
| `/panel` (Vitest) | 8 | **8** | 0 | 0 |
| **Toplam** | **259** | **268** | **+9** | **0** |

---

## 3. Faz 10 Mutasyon Tablosu (7/7 YAKALANDI)
| ID | Mutasyon | Durum | Yakalayan Gerçek Test | Assertion (İlk 3 Satır) |
|---|---|---|---|---|
| `F10_M1` | Listeyi zayıf sinyal üstte sırala | **YAKALANDI** | `NearbyAndFollowUiTest.g5a_nearbyListSortsStrongestFirstAndMarksStale30MinAndNeverShowsDistanceOrForbiddenText` | `java.lang.AssertionError: En güçlü güncel sinyal zayıf sinyalin ÜSTÜNDE sıralanmalı (strong=272.0.dp, weak=180.33333.dp)` |
| `F10_M2` | Isınıyor/Soğuyor eğilimini ters çevir | **YAKALANDI** | `NearbyAndFollowUiTest.g5b_followSignalWarmingCoolingTrendsAnd8SecondTimeout` | `java.lang.AssertionError: RSSI belirgin yükseldiğinde gösterge WARMING (Isınıyor) olmalı expected:<WARMING> but was:<COOLING>` |
| `F10_M3` | 8 sn sinyal zaman aşımını kaldır | **YAKALANDI** | `NearbyAndFollowUiTest.g5b_followSignalWarmingCoolingTrendsAnd8SecondTimeout` | `java.lang.AssertionError: 8 sn sinyal gelmeyince gösterge NO_SIGNAL (Sinyal yok) olmalı expected:<NO_SIGNAL> but was:<COOLING>` |
| `F10_M4` | Titreşim üst sınırını (3/sn) kaldır | **YAKALANDI** | `NearbyAndFollowUiTest.g5b_followHapticRateLimitNeverExceeds3PerSecondAndZeroOnCooling` | `java.lang.AssertionError: 1 saniyede titreşim darbesi üst sınırı 3 olmalı (mevcut=20)` |
| `F10_M5` | Kartta mesafe metni göster | **YAKALANDI** | `NearbyAndFollowUiTest.g5a_nearbyListSortsStrongestFirstAndMarksStale30MinAndNeverShowsDistanceOrForbiddenText` | `java.lang.AssertionError: Çevremde ekranında yasak ifade ('metre') bulunmamalı:` |
| `F10_M6` | `FLAG_KEEP_SCREEN_ON`'u tüm ekranlara yay | **YAKALANDI** | `SosScreenPowerAuditTest.g4a_mainSourcesContainNoKeepScreenOnOrBrightWakeLocks` | `java.lang.AssertionError: src/main içinde ekranı sürekli açık tutan API olmamalı: [src\main\java\com\canbagi\app\ui\Phase2Screens.kt: 'FLAG_KEEP_SCREEN_ON']` |
| `F10_M7` | Çevremde sekmesi açılınca rozeti sıfırlama | **YAKALANDI** | `NearbyAndFollowUiTest.g5a_nearbyBadgeCounts1To9PlusAndResetsWhenTabOpened` | `java.lang.AssertionError: Çevremde sekmesi açılınca okunmamış rozet 0 olmalı expected:<0> but was:<14>` |

---

## 4. Kendi Bulduğumuz Hatalar
1. **WCAG AA kontrast:** Açık tema yeşil `#248A3D`, `#E8F5E9` üzerinde `3.91:1` verdiği için aynı tonda en yakın AA karşılığı **`#1B7230`** (`5.21:1`) ile değiştirildi ve `docs/DESIGN_SYSTEM.md`'ye işlendi.
2. **Görsel inceleme (`09_cevremde_liste.png`):** `"34 dk önce duyuldu"` yanındaki `"Eski"` etiketi dar alanda dikey kırılıyordu (`E/s/k/i`); başlık metnine `weight(1f)` ve `"Eski"` etiketine `maxLines = 1, softWrap = false` eklenerek düzeltildi ve görüntü yenilendi.
3. **`SosScreenPowerAuditTest`:** Faz 10 G4 gereği `FLAG_KEEP_SCREEN_ON` yalnızca `MainActivity`'de `FollowSignalScreen` `onKeepScreenOnChanged` + `clearFlags` çifti için izinli kılındı; diğer tüm ekranlar/dosyalar için yasak korundu.

---

## 5. Güvenmediğimiz 5 Nokta (`CİHAZ TESTİ BEKLİYOR`)
1. Gerçek duvar/enkaz ortamında RSSI dalgalanmalarında `SearchEngine` histerezis eşiğinin (`2.0 dB`, `emaAlpha = 0.35`) kullanıcı yürürken yeterince kararlı `Isınıyor/Soğuyor` üretip üretmediği fiziksel telefonda ölçülmedi.
2. `AndroidBleScanner.startTargetedScan` yüksek görev döngülü (`dutyCyclePercent = 80`) taramanın farklı OEM'lerde (Xiaomi/Samsung/Huawei) 30 sn/5 başlatma sınırına veya termal kısıta takılmadan çalışma süresi gerçek cihazda sınanmadı.
3. `HapticFeedbackType.TextHandleMove` darbe hissiyatının farklı Android titreşim motorlarında yürürken elde hissedilirliği donanım testi gerektirir.
4. `FLAG_KEEP_SCREEN_ON` bayrağının gerçek cihazda Ara ekranından çıkışta (geri tuşu ve ana ekran tuşu dahil) ekran zaman aşımını anında eski haline döndürdüğü doğrulanmalıdır.
5. `strings.xml` içinde geriye dönük kullanılmayan 3 eski Faz 2/Faz 9 anahtarında (`safety_notice`, `volunteer_warning`, `wizard_step1_body`) eski metin kalıntısı durmaktadır (aktif UI'da `0` kullanım, sonraki temizlikte silinebilir).
