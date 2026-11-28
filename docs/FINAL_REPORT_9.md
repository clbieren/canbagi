# CanBağı — Faz 9.2 Nihai Raporu (`FINAL_REPORT_9`)

**Tarih:** 2026-11-28 · **Kapsam:** Dondurulmuş (yeni özellik yok) · **Fiziksel Cihaz:** Bağlı **DEĞİLDİR** (`CİHAZ TESTİ BEKLİYOR`)

---

## 1. Özet Tablo
| İş Paketi | Durum | Not |
|---|---|---|
| **G1** Gerçek `LocationManager` konum sağlayıcı (`AndroidLocationSource`, GMS yok) | **DERLENDİ+TEST GEÇTİ** · Donanım GPS/Network **CİHAZ BEKLİYOR** | `AndroidLocationSourceTest` (7/7), `MainActivity`'ye bağlı |
| **G2** Eski konumda yarıçap büyütme (`0.8 m/sn`, üst sınır `5000 m`) | **DERLENDİ+TEST GEÇTİ** | `StaleLocationRadiusTest` (5/5), `PROTOCOL_V1_1.md` istemci notu (baytlar değişmedi) |
| **G3** Afetzede/Gönüllü Türkçe ekran + tek onay penceresi | **DERLENDİ+TEST GEÇTİ** | `VictimScreenPanicUiTest` (2/2), ham enum/jargon 0 eşleşme |
| **G4** Ekran/güç gerçek davranış testi + `MainActivity` mutasyonu | **DERLENDİ+TEST GEÇTİ** · Pil/kilit ekranı **CİHAZ BEKLİYOR** | `SosScreenPowerAuditTest` (4/4), `FLAG_KEEP_SCREEN_ON` mutasyonu yakalandı |
| **G5** `:protocol` 27 vs 37 incelemesi + `tools/test_inventory.py` | **DERLENDİ+TEST GEÇTİ** | Kapsam ihlali yok (`a4a763a` sonrası dokunulmadı); `TEST_INVENTORY.md` otomatik üretildi |
| **G6** 14 Compose ekran görüntüsü (`docs/screens/android/`, `1080×2400`) | **DERLENDİ+TEST GEÇTİ** | `AndroidScreenshotsTest` (14/14, açık tema, yeni Türkçe metinler) |
| **G7** Kapanış doğrulaması + 6 yeni mutasyon | **DERLENDİ+TEST GEÇTİ** | 79 Gradle görevi + `/panel` + 0 yasak ihlal + 5 `.ps1` Parser + 6/6 mutasyon |

---

## 2. Görev Görev Sonuç
- **G1 (`3f55b5f`):** `PassiveNoOpLocationSource` yerine `AndroidLocationSource` (`AndroidLocationManagerGateway` + `LocationProviderGateway`, GMS yok) bağlandı. GPS/NETWORK/PASSIVE en iyi seçim, `fix_age`, 2 dk eşiği + 10 sn arka plan taze konum (API 30+ `getCurrentLocation` / altı `requestSingleUpdate`), SOS aktifken `seq+1` güncelleme (ilk 10 dk 1/dk, sonra 5 dk, düşük pilde 10–15 dk), izin yok/servis kapalı konumsuz yayın, `isMock` yerel uyarı, `(0,0)`/NaN/aralık dışı reddi, sıfır koordinat logu.
- **G2 (`d7fc364`):** `LocationAccuracyExpander` (`LocationAccuracyConfig`, varsayılan `0.8 m/sn` *"başlangıç hipotezi"*, alt sınır ham doğruluk, üst sınır `5000 m`, bilinmeyen `fix_age` son bilinen = 5 dk). `docs/PROTOCOL_V1_1.md`'ye istemci davranışı notu eklendi; protokol baytları değişmedi.
- **G3 (`849cc0d`):** Ham enum (`ACTIVE`, `IDLE`, `seq=`) ve jargon (`BLE`, `GATT`) UI'dan kaldırıldı; başlık *"Yardım çağrınız yayınlanıyor"* + *"Yakındaki CanBağı kullanıcıları duyabilir."* + ayrı küçük `TEST` rozeti; her zaman görünür simgeli konum satırı; çağrı süresi, son yayın, pil; 112 + uçak modu uyarılı güç önerisi; İptal/Güvendeyim için `%200` yazı boyutuna dayanıklı tek onay penceresi; `ERROR_MESSAGES.md` güncellendi.
- **G4 (`3601579`):** `SosScreenPowerAuditTest` artık kaynak taraması (`src/main`), Robolectric `MainActivity` pencere `FLAG_KEEP_SCREEN_ON == 0` ve Robolectric `ProtectionModeService` gerçek `Notification` + `NotificationChannel` (`VISIBILITY_PUBLIC`, `FLAG_ONGOING_EVENT`, `FLAG_AUTO_CANCEL=0`, `CATEGORY_SERVICE`, `IMPORTANCE_LOW`) doğrulaması yapar.
- **G5 (`6eaf572`):** `git log --stat -- android/protocol` son değişikliğin `a4a763a` (Faz 4.2 C, `CommandPacketCodecTest` bölünmesi) olduğunu kanıtladı; `FINAL_REPORT_7` 27 sayısını elle eksik yazmıştı (kapsam ihlali yok). `tools/test_inventory.py` eklendi.
- **G6 (`68ff972`):** `docs/screens/android/` altında 14 adet `1080×2400` açık tema PNG (`a..n`) yeni metinlerle üretildi.
- **G7:** Tam Gradle (79 görev), `/panel` (`build` + `8/8` Vitest, `axe=0`), yasak ifade + ham UI enum taraması (`0` ihlal), 5 `.ps1` Parser (`parseErrors=0`) ve 6/6 mutasyon geçti.

---

## 3. Test Sayıları (`TEST_INVENTORY.md`) ve Mutasyon Tablosu

### Modül Modül Test Sayıları
| Modül | `FINAL_REPORT_8` | `FINAL_REPORT_9` | Fark | Başarısız |
|---|---:|---:|---:|---:|
| `:protocol` | 37 | **37** | 0 | 0 |
| `:core` | 29 | **29** | 0 | 0 |
| `:server` | 42 | **42** | 0 | 0 |
| `:sim` (`tools/sim`) | 10 | **10** | 0 | 0 |
| `:app` | 73 | **92** | **+19** | 0 |
| `/panel` (Vitest) | 8 | **8** | 0 | 0 |
| **Toplam** | **199** | **218** | **+19** | **0** |

### Faz 9.2 Mutasyon Tablosu (G4 + G7 — 7/7 YAKALANDI)
| ID | Mutasyon | Durum | Yakalayan Test | Assertion (İlk Satırlar) |
|---|---|---|---|---|
| `F92_G4` | `MainActivity`'ye `FLAG_KEEP_SCREEN_ON` ekle | **YAKALANDI** | `SosScreenPowerAuditTest.g4b_robolectricMainActivityWindowDoesNotSetKeepScreenOnFlag` (+ `g4a`) | `java.lang.AssertionError: MainActivity penceresinde FLAG_KEEP_SCREEN_ON bayrağı ASLA ayarlanmamalı expected:<0> but was:<128>` |
| `F92_M1` | Konum izni yokken SOS'u engelle | **YAKALANDI** | `AndroidLocationSourceTest.g1e_missingPermissionOrServiceOffBroadcastsWithoutLocationAndShowsMessage` | `java.lang.AssertionError: İzin yokken SOS yine de yayınlanmalı` |
| `F92_M2` | Eski konumda yarıçapı büyütme | **YAKALANDI** | `StaleLocationRadiusTest.g2_tenMinuteOldLocationExpandsRadiusByDefaultSpeed` (+3 G2 testi) | `java.lang.AssertionError: expected:<505> but was:<25>` |
| `F92_M3` | 2 dk eşiğini kaldır | **YAKALANDI** | `AndroidLocationSourceTest.g1c_twoMinuteThreshold_freshDoesNotRequest_staleTriggersBackgroundRequestWithoutBlocking` | `java.lang.AssertionError: 2 dk üstündeki konumda arka plan taze istek atılmalı expected:<1> but was:<0>` |
| `F92_M4` | Daha iyi fix'te `seq` artırma | **YAKALANDI** | `AndroidLocationSourceTest.g1d_betterFixUpdatesSeqPlus1AndEnforcesOneMinuteThrottle` | `java.lang.AssertionError: 60 sn sonrası daha iyi konum seq+1 üretmeli` |
| `F92_M5` | Onay penceresini atla | **YAKALANDI** | `VictimScreenPanicUiTest.g3f_stopConfirmationDialogPreventsAccidentalStopAndFitsAt200PercentFontScale` | `java.lang.AssertionError: Onay penceresi onaylanmadan iptal çalışmamalı expected:<0> but was:<1>` |
| `F92_M6` | Ham enum'u UI'a geri koy | **YAKALANDI** | `VictimScreenPanicUiTest.g3_noRawEnumOrTechnicalJargonInVictimAndVolunteerScreens` | `java.lang.AssertionError: UI metinlerinde ham enum veya teknik jargon ('ACTIVE') bulunmamalı:` |

---

## 4. Kendi Bulduğumuz Hatalar
1. `SosScreenPowerAuditTest.g4b` içinde `MainActivity` `.create().start().resume()` ile başlatıldığında Compose `LaunchedEffect` ortak Robolectric ana Looper'ını meşgul bırakıp sonraki Compose testlerinde `AppNotIdleException` üretti; `.create()` + `finally { destroy(); shadowOf(Looper.getMainLooper()).idle() }` ile temizlendi.
2. Görev 3'te onay penceresi ve ekstra durum satırları eklendiğinde `VictimSosComposeUiTest`'te `verticalScroll` olmadığı için alt düğmeler Robolectric 470dp sınırının altına kaydı; `verticalScroll` + `performScrollTo()` ve onay tıklaması eklendi.
3. `FINAL_REPORT_7.md`'de `:protocol:test` elle 27 yazılmıştı; gerçek XML sayısı 37 (`a4a763a` sonrası değişmedi).

---

## 5. Doğrulanmayan Varsayımlar (`CİHAZ TESTİ BEKLİYOR`)
- Gerçek cihaz `LocationManager.getCurrentLocation` / `requestSingleUpdate` (iç mekân/enkaz altında GPS zaman aşımı ve NETWORK fallback).
- Gerçek 2 telefon BLE S1–S8 (yayın/tarama/GATT 133/duvar arkası/ekran kapalı 10 dk ve 1 saat pil).
- SQLCipher + AndroidKeyStore donanım anahtar deposu ve `FileProvider` Share Sheet `.txt` paylaşımı.
- `eski_konum_hızı = 0.8 m/sn` başlangıç hipotezinin saha kalibrasyonu.

---

## 6. Güvenmediğimiz 5 Nokta
1. `AndroidLocationManagerGateway` gerçek donanımda hiç çalışmadı (özellikle API 26–29 `requestSingleUpdate` ve Xiaomi/Huawei konum politikaları).
2. `AndroidBleScanner` → `AndroidGattClientTransport` zincirinin gerçek radyo gürültüsünde `status=133` toparlanma davranışı test edilmedi.
3. `VictimSosSection` içindeki `"Çağrı başlayalı / Son yayın"` satırı şu an statik `nowMonotonicMs` ile hesaplanır; uzun süre ekranda açık kalırsa periyodik saniye/dakika tazeleme döngüsü (1 dk tick) cihazda gözlenmelidir.
4. `OutboxSyncWorker` WorkManager tetiklenmesi OEM Doze kısıtları altında gecikebilir.
5. `SessionRecorder` 5 MB sınır kesimi büyük dosyada tüm içeriği belleğe okuyarak keser; düşük RAM'li telefonda gözlenmelidir.

---

## 7. Cihazda İlk Bakılacaklar (Kısa Kontrol Listesi)
1. `.\tools\session\kontrol.ps1` → `.\tools\session\baslat.ps1` → `.\tools\session\kur.ps1` (varsayılan `reverse` kapalı).
2. İki telefonda 7 adımlı kurulum sihirbazı (KVKK TASLAK rıza + izinler + pil muafiyeti).
3. A'da SOS başlat → *"Yardım çağrınız yayınlanıyor"* + konum satırı + kilit ekranında kalıcı bildirim görünürlüğünü kontrol et.
4. B'de uçak modu AÇIK + Bluetooth AÇIK + USB ÇIKIK iken S1–S5 yakalama → Rapor `.txt` paylaş (`rapor_B_<model>_S1-S3.txt`).
5. S6'da B'yi Wi-Fi'ye (veya `kur.ps1 -SkipBuild -Reverse`) bağla → **Şimdi Yükle** → `http://localhost:5173` panelinde olayın göründüğünü doğrula.
