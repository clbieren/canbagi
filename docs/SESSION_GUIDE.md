# CanBağı — 2 Telefon İlk Seans Rehberi

> **TEST seansıdır.** Uygulama gerçek 112/AFAD sistemine veri göndermez. Kurtarıcı değilsiniz; enkaza girmeyin.
> Bu rehberdeki hiçbir adım henüz gerçek cihazda denenmedi (**CİHAZ TESTİ BEKLİYOR**). Beklenen sonuçlar tasarım hedefidir, ölçüm değildir.

Roller: **A = afetzede (SOS yayınlar)**, **B = gönüllü (yakalar, saklar, sonra yükler)**.

## 1. Hazırlık (iki telefonda)
1. Ayarlar → Telefon Hakkında → *Derleme Numarası*na 7 kez dokun → Geliştirici Seçenekleri açılır.
2. Geliştirici Seçenekleri → *USB Hata Ayıklama* = Açık.
3. **Xiaomi / Redmi / Poco:** *USB üzerinden yükle* ve *USB hata ayıklama (Güvenlik ayarları)* = Açık; uygulama pil ayarı = **Kısıtlama yok**; *Otomatik başlatma* = **Açık**.
4. Bilgisayarda: `.\tools\session\kontrol.ps1`

## 2. Kurulum
1. Sunucu + veritabanı + panel: `.\tools\session\baslat.ps1` (admin kullanıcı/parola sorulur).
2. APK kur: `.\tools\session\kur.ps1` — **varsayılan olarak `adb reverse` KURMAZ**. (`adb` yoksa APK dosyasını telefona kopyalayıp elle kurun.)
3. İki telefonda **7 adımlı kurulum sihirbazını** tamamlayın: Adım 2'de KVKK TASLAK rızasını işaretleyin (rıza yoksa SOS ve yükleme kapalıdır, yalnızca 112 düğmesi çalışır); Adım 3–4'te izinleri ve pil muafiyetini verin.
4. **Cihaz kaydı:** Kayıt için sunucu gerekir. Kaydı S6 hazırlığında yapın (Bölüm 4). Kayıtsız telefon S1–S5'te normal çalışır (yerel mod).

## 3. S1–S5: İNTERNETSİZ ölçüm (yükleme yolu tamamen kapalı)
**Her S1–S5 öncesi B telefonunda kontrol listesi:**
- [ ] Wi-Fi **KAPALI**, mobil veri **KAPALI**.
- [ ] **Uçak modu AÇIK**, ardından **Bluetooth elle yeniden AÇIK**.
- [ ] Telefon **USB ile bağlı DEĞİL**. Daha önce bağlandıysa çıkarmadan önce: `adb -s <B_SERI> reverse --remove-all` (veya `.\tools\session\temizle.ps1`).
- [ ] Ekranda **"sunucu: ulaşılamıyor"** veya **"sunucu: ayarlı değil"** görünmesi **BEKLENEN** durumdur; hata değildir.

| # | Senaryo | Yapılacak | Beklenen (doğrulanmadı) |
|---|---|---|---|
| S1 | Yan yana (1 m) | A: Afetzede → SOS; B: Gönüllü → Taramayı Başlat | B'de `Kısa ID` kartı + **"Cihazda Saklandı (İnternet Bekleniyor)"** |
| S2 | Ekran kilitli 10 dk | İki telefonun ekranını kilitle, 10 dk bekle (pil kuralları Bölüm 5) | Kalıcı bildirim durur; Rapor'da yakalama sürer |
| S3 | Arka plan | B'de uygulamayı Ana Ekran'a al | Yakalama sürer |
| S4 | Pil tasarrufu | A ve B'de sistem pil tasarrufunu aç (pil kuralları Bölüm 5) | Değişiklik varsa Rapor'a işlenir |
| S5 | Duvar arkası | Araya 1–2 duvar, 5–10 m | RSSI düşer; GATT başarısı / hata 133 Rapor'da |

## 4. S6: Yükleme → Panel (yalnızca bu adımda internet/USB açılır)
B'de uçak modunu kapatın ve **aşağıdaki iki yoldan birini** seçin:

| Yol | Ne zaman seçilir | Adımlar | URL |
|---|---|---|---|
| **(i) Aynı Wi-Fi** | Kablo yoksa, telefon USB'den bağımsız kalmalıysa, gerçekçi "internet gelince yükle" denemesi isteniyorsa | Bilgisayar ve B aynı Wi-Fi'de; bilgisayar IPv4: `ipconfig`; güvenlik duvarı kuralı: **README → "Seçenek 2: Aynı Wi-Fi / LAN IP Üzerinden"** (yönetici PowerShell, yalnızca Private profil) | `http://<BILGISAYAR_IP>:8080` |
| **(ii) USB + reverse** | Güvenlik duvarı kuralı eklenemiyorsa / misafir veya kurumsal Wi-Fi istemciler arası trafiği engelliyorsa | B'yi USB ile bağla: `.\tools\session\kur.ps1 -SkipBuild -Reverse` (veya `adb -s <B_SERI> reverse tcp:8080 tcp:8080`) | `http://127.0.0.1:8080` |

Sonra: B'de URL'yi yaz → **Kaydet & Kayıt Ol** → **Şimdi Yükle** → bilgisayarda panel `http://localhost:5173`.
Beklenen (doğrulanmadı): rozet **"Sunucuya İletildi"**, olay panelde görünür. İş bitince yol (ii) seçildiyse `.\tools\session\temizle.ps1` ile reverse kaldırılır.

| # | Senaryo | Yapılacak | Beklenen (doğrulanmadı) |
|---|---|---|---|
| S7 | Yeniden başlatma | A'yı kapat/aç, uygulamayı aç | `BOOT_COMPLETED` yok; Koruma açıktıysa **"Koruma Modu durdu"** + tek dokunuş yeniden başlatma; B'de bekleyen outbox korunur |
| S8 | A ↔ B değişimi | A'da **Güvendeyim**; rolleri değiştir | A'da imzalı tombstone; ters yönde yakalama çalışır |

## 5. Pil ölçümü kuralları (S2, S4 ve ayrı 1 saatlik ölçüm)
- Telefon **şarja takılı DEĞİL** ve **USB ile bağlı DEĞİL**. **USB çıkarılmadan alınan pil sonucu GEÇERSİZDİR.**
- Her ölçüm için şu satırı doldurun (uçak modu açık ve kapalı **AYRI satır**):

| Telefon | Senaryo | Uçak modu | Başlangıç % | Bitiş % | Ekran kapalı süre (dk) | USB/şarj yok? | Not |
|---|---|---|---|---|---|---|---|
| A | S2 | Açık | | | | ☐ | |
| A | S2 | Kapalı | | | | ☐ | |
| B | S4 | Açık | | | | ☐ | |
| A/B | 1 saat (Spike → Modül 7) | Açık | | | 60 | ☐ | |
| A/B | 1 saat (Spike → Modül 7) | Kapalı | | | 60 | ☐ | |

## 6. Sorun giderme
| Belirti | Ne bakılır | Ne denenir | Bana gönderilecek dosya |
|---|---|---|---|
| Bluetooth kapalı | Üstteki sarı kart "Bluetooth kapalı" diyor mu? Uçak modu sonrası BT elle açıldı mı? | Karttaki **Bluetooth'u Aç** düğmesi; uçak modunda BT'yi tekrar aç | Rapor .txt + ekran görüntüsü |
| İzin reddedilmiş | Sarı kart "Eksik izinler" diyor mu? | **İzinleri Ver**; "bir daha sorma" seçildiyse Sihirbaz Adım 3 → **Uygulama Ayarlarını Aç** → İzinler | Ekran görüntüsü (Ayarlar → İzinler) |
| Yayın başlamıyor | logcat `ADV_START_FAILURE code=<N>` (USB + `log.ps1 -DumpAndExit`). Kodlar: **1** veri çok büyük · **2** cihazda boş yayıncı yok (başka BLE uygulamalarını kapat) · **3** zaten başlatılmış · **4** Bluetooth yığını iç hatası (BT kapat/aç) · **5** donanım desteklemiyor | BT kapat/aç; diğer BLE uygulamalarını kapat; telefonu yeniden başlat | `log.ps1` çıktısı + Rapor .txt |
| Hiçbir şey yakalanmıyor | B'de tarama düğmesi "Durdur" mu gösteriyor? Rapor'da `SCAN_START` var mı? A'da yayın aktif mi? Konum servisi açık mı (Android ≤ 11 ve standard varyant)? | 1 m mesafe; iki telefonda BT kapat/aç; taramayı durdur/başlat | İki telefonun Rapor .txt dosyası |
| Tarama ekran kapanınca duruyor | Rapor'da "En uzun sessizlik" değeri; kalıcı bildirim var mı? | Pil = Kısıtlama yok; OEM ayarı (Sihirbaz Adım 4); Koruma Modu açık mı | Rapor .txt + üretici/model |
| Kayıt olunamıyor | Durum satırı: "sunucu: ulaşılamıyor" / "yoğun (429)" / "geçersiz yanıt" | URL ve yol (i)/(ii) kontrolü; bilgisayar tarayıcısında `http://localhost:8080/health`; 429'da 1 dk bekle | Ekran görüntüsü + `docker compose logs` çıktısı |
| Yükleme reddediliyor | Kırmızı not "Kalıcı ret: <kod>" mu, "ACK imzası doğrulanamadı" mı? | Kalıcı ret tekrar denenmez (tasarım gereği); kodu not edin | Ekran görüntüsü + Rapor .txt + `docker compose logs` |
| Uygulama kapanıyor | Ne yaparken kapandı? | Tekrar aç; Koruma uyarısını not et | USB ile: `adb logcat -b crash -d \| Out-File -Encoding utf8 docs\phase0\logs\crash.log` + Rapor .txt |

## 7. Geri gönderilecekler
1. **Seans Raporu her telefon için 3 kez:** S1–S3 sonrası, S4–S5 sonrası, S6–S8 sonrası. Rapor sekmesi → **Özeti Yenile** → **Raporu Paylaş (.txt)**.
   Uygulama dosyayı `canbagi_seans_raporu.txt` adıyla paylaşır; kaydederken **`rapor_<A|B>_<model>_<senaryo aralığı>.txt`** olarak yeniden adlandırın. Örnek: `rapor_B_RedmiNote12_S1-S3.txt`.
2. Bölüm 5 pil tablosu.
3. Panel ekran görüntüsü + varsa hata notları.
4. (İsteğe bağlı, USB bağlıyken) `.\tools\session\log.ps1 -SessionLabel "B_S6-S8" -DumpAndExit`
5. Temizlik: `.\tools\session\temizle.ps1`

## 8. Seans Raporu → `docs/phase0/device_matrix.csv` sütun eşlemesi
| Seans Raporu alanı | `device_matrix.csv` sütunu |
|---|---|
| Cihaz satırı + CSV satırı | `manufacturer`, `model`, `android_version`, `api_level` |
| BLE yetenekleri (Multi-Adv, ExtAdv, MaxAdvLen, CodedPHY, 2M, Offload) | `multi_adv`, `ext_adv`, `max_adv_len`, `coded_phy`, `phy_2m`, `offload_filter`, `offload_batch` |
| Yayın süresi + `ADV_START` / `ADV_FAILURE` | `legacy_adv_ok`, `ext_adv_rx_ok`, `coded_phy_rx_ok` |
| En uzun sessizlik + süreç başlatma | `fgs_screen_off_min` |
| GATT başarı/deneme, hata 133 | `gatt_success_pct`, `gatt_err133_count`, `gatt_avg_ms` |
| Bölüm 5 pil tablosu | `battery_pct_per_hr`, `battery_test_notes` |

---

## Faz 9.5 — Dayanıklılık Senaryoları ve Üretici Hazırlık Listesi

### Yeni Saha Senaryoları (`CİHAZ TESTİ BEKLİYOR`)
- **S3b — Son Uygulamalardan Kaydır (A ve B):** Aktif SOS (A) ve gönüllü tarama (B) çalışırken uygulamayı son uygulamalardan yukarı kaydırın. Koruma Modu kalıcı bildiriminin ve BLE yayınının devam edip etmediğini, sistem öldürdüyse tekrar açıldığında uyarı çıkıp çıkmadığını not edin.
- **S9 — Bluetooth'u Elle Kapat/Aç:** Aktif çağrı sırasında Bluetooth'u hızlı ayar panelinden kapatın (kırmızı uyarı satırı/bandı görünmeli), 5 sn sonra tekrar açın. Koruma Modu yayınının ve taramasının kullanıcı dokunmadan kendiliğinden devam edip etmediğini doğrulayın.
- **S10 — Uçak Modunu Aç/Kapat:** Aktif çağrıda uçak modunu açın; Bluetooth kapandıysa uyarıyı gözlemleyin. Bluetooth'u elle yeniden açtığınızda yayının otomatik geri döndüğünü doğrulayın.
- **S11 — Pil Tasarrufunu Aç:** Cihazın sistem pil tasarrufunu açın. Yayının kesilip kesilmediğini ve Seans Raporu'ndaki `Pil tasarruf modu: true` kaydını kontrol edin.
- **S12 — 3 Saat Bekleme (Derin Uyku / Doze):** Ekran kapalı 3 saat bekledikten sonra A telefonunun yayınının hâlâ B tarafından duyulup duyulmadığını, `Son yayın` ve `age_min` sayaçlarının derin uyku süresini doğru yansıtıp yansıtmadığını ölçün.

### Üretici Hazırlık Listesi (Seans Öncesi)
- **Xiaomi / Redmi / Poco (MIUI / HyperOS):**
  - Ayarlar → Uygulamalar → CanBağı → **Otomatik başlatma (Autostart): AÇIK**.
  - Pil tasarrufu: **Kısıtlama yok**.
  - Son uygulamalar ekranında CanBağı kartına uzun basıp **Kilitle (Lock)** simgesini etkinleştirin.
  - Geliştirici seçenekleri: **USB üzerinden yükleme (Install via USB): AÇIK** (`kur.ps1` için).
- **Samsung (One UI):**
  - Pil → Arka plan kullanım sınırları → CanBağı'nı **Uyku / Derin uyku listesi dışında** tutun ("Asla uyutulmayan uygulamalar").
  - Uygulama pil ayarı: **Kısıtlanmamış**.
- **Huawei / Honor (EMUI / MagicOS):**
  - Pil → Uygulama başlatma → CanBağı için **"Otomatik yönet"i KAPATIN**, **"Elle yönet"** altında Otomatik başlatma, İkincil başlatma ve Arka planda çalışmayı açın.

---

## Faz 10 — "Çevremde" ve "Ara" Saha Senaryoları (`CİHAZ TESTİ BEKLİYOR`)
- **S13 — Çevremde Listesi:** A telefonunda SOS başlatın. B telefonunda (internetsiz, Bluetooth açık) **"Çevremde"** sekmesini açın. Çağrının listede kaç saniyede göründüğünü, 3 çubuk sinyal etiketini, yeni çağrı rozetinin sekme açılınca sıfırlandığını ve altta *"Yapı tehlikeli olabilir. Önce 112'yi arayın ve yerinizi bildirin."* kartını doğrulayın.
- **S14 — Isınıyor / Soğuyor (Ara Ekranı):** B telefonunda listedeki satıra dokunup **"Çağrıyı takip et"** ekranını açın. Önce açık alanda, sonra bir duvar arkasından A'ya doğru yürüyüp uzaklaşın. Göstergenin *Isınıyor / Soğuyor / Aynı* eğilimini, titreşim sıklığını (Soğuyor'da titreşim olmadığını) ve A'yı kapatınca **8 sn** sonra *"Sinyal yok"* durumuna geçtiğini doğrulayın.
- **S15 — İki Çağrı Sıralaması:** İki A telefonu (biri yakın, biri daha uzak) aynı anda SOS yayınlarken B'deki **"Çevremde"** listesinde daha güçlü sinyale sahip çağrının üstte sıralandığını doğrulayın. *(Seans Raporu'nda `FOLLOW_SESSION` satırı hedef `kisa_id` (6 hex), Isınıyor/Soğuyor geçiş sayısı, zaman aşımı sayısı ve ortalama örnek aralığını içerir.)*

---

## İKİNCİ SEANS (Faz 11 Doğrulama)

> **Durum:** Tüm gerçek BLE donanım senaryoları `CİHAZ TESTİ BEKLİYOR` statüsündedir; aşağıdaki adımlar 1. telefon seansında (`Realme RMX3710 API 35` + `Xiaomi 2303CRA44A API 33`) bulunan 9 sorunun düzeltmelerini sahada doğrulamak içindir.

### 1. Manuel Ön Koşullar (Testten Önce)
- **Xiaomi / Redmi (`2303CRA44A`, MIUI/HyperOS):**
  - Uygulama içinden **Pil Ayarını Aç** düğmesiyle veya *Ayarlar → Uygulamalar → CanBağı → Pil tasarrufu* içinden **Kısıtlama yok** seçin.
  - **Otomatik başlatma (Autostart): AÇIK**, Son uygulamalar kartında **Kilitle** etkin.
- **Realme (`RMX3710`, Realme UI / Android 15):**
  - *Ayarlar → Uygulamalar → CanBağı → Pil kullanımı* içinden **Arka plan etkinliğine izin ver** ve **Pil optimizasyonundan muaf tut (`ignoringBatteryOpt=true`)** seçeneklerini açın.
- **Sunucu / Wi-Fi LAN (Debug test için):**
  - Eren'in PC'sinde `:server:run` başlatılır (`APP_ENV=test`, `ALLOW_INSECURE_HTTP_TEST=true`, `CANBAGI_JWT_SECRET`, `CANBAGI_SEED_ADMIN_*`).
  - Debug APK artık `src/debug/res/xml/network_security_config.xml` üzerinden LAN `http://<PC-IP>:8080` bağlantısına izin verir (Release APK `false` kalmaya devam eder).
  - Windows Güvenlik Duvarı engelliyorsa tek seferlik kural: `New-NetFirewallRule -DisplayName "CanBagi Server 8080" -Direction Inbound -Protocol TCP -LocalPort 8080 -Action Allow`.

### 2. Faz 11 Doğrulama Senaryoları (`CİHAZ TESTİ BEKLİYOR`)
1. **S16 — Sürekli Ön Plan Taraması ve Sekme Geçişi (G1):** B telefonunda *"Hazır" ↔ "Çevremde" ↔ "Ara"* arasında 5 kez geçiş yapın. Seans Raporu'nda tek `SCAN_START (LOW_LATENCY/FOREGROUND_REALTIME, report_delay_ms=0)` kaldığını, sekme değişiminde `SCAN_STOP`/`SCAN_START` veya `ScanRestartGuard` reddi tetiklenmediğini (`ScanRestartGuard red sayaci=0`) doğrulayın. Ekran kapatılınca `SCAN_PROFILE_CHANGE -> BACKGROUND_LOW_POWER`, açılınca `FOREGROUND_REALTIME` kaydını kontrol edin.
2. **S17 — İlk 60 sn Hızlı Yayın + Kademe İnişi (G2):** A telefonunda (pil ≥%50) SOS başlatın. Seans Raporu'nda ilk dakika `ADV_START (FAST_DISCOVERY_60S, interval_ms=100)`, 60 sn sonra `BALANCED_HIGH` (250 ms) ve 5 dk sonra kademeye göre `BALANCED`/`LOW_POWER` geçişlerini doğrulayın.
3. **S18 — Seyrek Örnekte Ara Ekranı ve Yenilenmiş Çağrı Bandı (G3):** B'de Ara ekranını açın: ilk örneklerde **"Ölçülüyor…"**, yürürken **Isınıyor / Soğuyor / Aynı**, A kapatılıp **max(15 sn, 3×ortanca)** (üst sınır 45 sn) geçince **Sinyal yok** olduğunu doğrulayın. A'da çağrıyı durdurup yeniden başlatın (~30 sn sessizlik + yeni `kisa_id`); Ara ekranında **"Bu çağrı yenilenmiş olabilir. Listeye dönün."** bandının çıktığını ve otomatik hedef değişimi yapılmadığını doğrulayın.
4. **S19 — Anında Kişi Sayısı ve GATT İpuçları (G4):** İnternetsiz B telefonunda çağrı listede göründüğü anda kişi sayısı (*"X kişi"*), pil ve doğruluk rozetinin GATT beklemeden Mini-Beacon'dan yazıldığını; GATT'ın `SERVICE_UUID` / `COMPANY_ID_MATCH` / `REPEATED_SAMPLES_3` ipuçlarıyla kisa_id başına ≥30 sn arayla denendiğini rapor çıktısından kontrol edin.
5. **S20 — Anlık Ağ Durumu ve Temiz Liste (G5, G6):** B telefonunda Wi-Fi ve mobil veriyi hızlı ayar panelinden kapatıp açın; üst bandın ~1 sn içinde **İnternet yok ↔ İnternet var** güncellendiğini, listede ham `sight:` veya silinmiş çağrı görünmediğini doğrulayın.
6. **S21 — Gerçek Pil Yüzdesi ve Durum Çubuğu Kontrastı (G7, G8):** Realme/Xiaomi'de üst pil rozetinin sistem pil yüzdesiyle (%1-2 tolerans, artık sabit `%80` değil) eşleştiğini; Ara ekranında üst başlığın saat/pil simgeleriyle çakışmadığını ve *"Sinyal yok"*, *"Ölçülüyor…"*, *"Isınıyor"* metinlerinin okunaklı olduğunu gözlemleyin.
7. **S22 — Sunucu Bağlantısı ve Yükleme (G9):** Geliştirici ayarlarından `http://<PC-IP>:8080` yazıp **"Bağlantıyı dene"** düğmesine basın; durumun `sunucu: erişilebilir` döndüğünü ve bekleyen çağrının yüklenip panelde göründüğünü doğrulayın.

### 3. İkinci Seans Hedef Karşılaştırma Tablosu
| Metrik | 1. Seans (Realme/Xiaomi) | 2. Seans Hedefi | Seans Raporu Alanı |
|---|---|---|---|
| Ortalama yakalama aralığı | ~5528 ms (yalnızca 6 örnek) | Sürekli akış, ortanca ≤2000 ms | `kisa_id aralik istatistikleri` |
| `ScanRestartGuard` reddi | Yüksek (sekme değişiminde) | 0 (sekme değişimi kesintisiz) | `ScanRestartGuard red sayaci` |
| Ara `Isınıyor`/`Soğuyor` | `warming=0` | Yaklaşma/uzaklaşma geçişleri ≥2 | `Ara durum gecisleri` / `FOLLOW_SESSION` |
| GATT başarı | `0/0` | ≥1 deneme ve çözüm (veya `çözümsüz` fallback) | `GATT` + `GATT ipucu kurallari` |
| Pil okunması | Sabit `%80` | Sistem pili ile ±%1 eşleşir | `Pil serisi (%)` |
| Pil muafiyeti | `ignoringBatteryOpt=false` | `true` | `Pil muafiyeti (ignoringBatteryOpt)` |
| Sunucu yükleme (debug LAN) | `0/0` | `basarili >= 1` (`REACHABLE`) | `Yukleme: basarili=...` |

---

## ÜÇÜNCÜ SEANS (Faz 12 Doğrulama)

> **Durum:** Gerçek BLE/GPS/pil ölçümleri `CİHAZ TESTİ BEKLİYOR` statüsündedir. Önce aşağıdaki sırayla ilerleyin; **mesafe ve ham radyo katmanı doğrulaması** bu seansta nRF Connect ve `Tarama Deneyi` ile kesinleştirilecektir.

### Ön Hazırlık
1. Her iki telefon (`Realme RMX3710 API 35` ve `Xiaomi 2303CRA44A API 33`) **şarjsız** olmalı (USB/priz takılı değil; yalnızca USB reverse adımında bağlanır).
2. En az bir telefonda **nRF Connect** yüklü olmalı.
3. Uygulama içi **Pil Ayarını Aç** + üretici ayarlarından her iki cihazda `ignoringBatteryOpt=true` elle doğrulansın; USB kablosunu çıkarın.

### Test Sırası ve Bana Göndereceğin Çıktılar
1. **nRF Connect ham paket hızı ölçümü (10 dk):** A'da SOS açıkken nRF Connect ile 10 dk ham advertiser hızını (şirket kimliği `0xFFFF`) gözlemleyin. **Gönder:** Ortalama paket/sn ve gözlenen en uzun boşluk sayısı (`nRF_paket_sn`, `nRF_max_bosluk_ms`).
2. **Tarama deneyi A/B/C (iki yönde):** Ayarlar (dişli) → **Tarama Deneyi Başlat (A/B/C 3×60 sn)** düğmesine basın (önce Xiaomi→Realme, sonra Realme→Xiaomi). **Gönder:** İki telefonun Seans Raporu'ndaki `=== A/B/C TARAMA DENEYI SONUCLARI ===` tablosu.
3. **Çevremde yakalama ve eleme hunisi:** İzinler tamken Çevremde sekmesinin ≤2 sn'de yeşil `Dinleniyor` olduğunu, yakalama aralığını ve aynı telefonda tek satır kaldığını gözlemleyin. **Gönder:** Her iki cihazın `canbagi_seans_raporu.txt` dosyası (içinde `=== HAM RADYO OLCUMU VE ELEME HUNISI ===` + `Izin durumu (ayri)`).
4. **Ara trend ve sinyal bandı:** B'de Ara'ya girip bilinen son RSSI ile `Aynı` + bant (`Çok güçlü`/`Güçlü`/`Orta`/`Zayıf`) başladığını, yürüyünce `Isınıyor`/`Soğuyor` ve `Ayrıntılar` içinde `Sinyal sıklığı: X sn'de bir` göründüğünü doğrulayın. **Gönder:** Ara ekranı ekran görüntüsü + `FOLLOW_SESSION` satırı.
5. **Mesafe kalibrasyon tablosu (0,5 / 1 / 2 / 5 / 10 m + duvar, iki yönde RSSI):** [rssi_distance_template.csv](docs/phase0/rssi_distance_template.csv) şablonunu doldurun. **Gönder:** Doldurulmuş `rssi_distance_template.csv`.
6. **Ekran kapalı 10 dk:** Ekran kapalı 10 dk bekleyip (`10 sn` histerezis sonrası `BACKGROUND_LOW_POWER` + ilk `60 sn` hızlı keşif bitişi) yayın/tarama devamını ölçün. **Gönder:** Seans Raporu (`Guc kademesi dagilimi` + `ADV_MODE_CHANGE` satırları).
7. **Son uygulamalardan kaydırma ve 30 dk içi yeniden başlatma:** A'da SOS'u iptal edip 1 dk içinde yeniden başlatın (aynı `msg_id`, `seq` artışı); ardından son uygulamalardan kaydırıp Koruma Modu davranışını kontrol edin. **Gönder:** Seans Raporu (`SOS_LIFECYCLE` satırları + ekran görüntüsü).
8. **USB `adb reverse` sunucu yüklemesi:** PC'de `:server:run` açıkken `adb reverse tcp:8080 tcp:8080` + URL `http://127.0.0.1:8080` ile **Bağlantıyı dene** ve **Şimdi Yükle** çalıştırın. **Gönder:** Raporun `Yukleme` + `SERVER_HEALTH_CHECK` satırları ve panel ekran görüntüsü.
9. **Dışarıda GPS konumu:** Açık gökyüzünde SOS başlatıp konum yarıçapı ve süresini gözlemleyin. **Gönder:** Aktif ekran görüntüsü (koordinat gizli kalır).
10. **Pil testi 1 saat (şarjsız):** 1 saat aktif SOS + dinleme sonrası batarya düşüşünü ölçün (`BATTERY_PCT` yalnızca değişimde ≥30 sn). **Gönder:** Başlangıç/bitiş pil % + `canbagi_seans_raporu.txt`.
11. **Çoklu çağrı (3. telefon varsa):** 2 ayrı A telefonu aynı anda SOS açtığında Çevremde'de 2 ayrı satır ve yalnızca o sayıya karşılık gelen rozet/başlık göründüğünü doğrulayın. **Gönder:** Çevremde ekran görüntüsü + 2 `kisa_id` raporu.

---

## DÖRDÜNCÜ SEANS (Faz 12.1 Doğrulama)

### Önkoşullar
- Her iki telefon (Xiaomi `2303CRA44A` + Realme `RMX3710`) **şarjsız** ve **USB kablosu çıkarık** olmalı (yükleme adımı hariç).
- Pil muafiyeti elle açılır: Kurulum/Ayarlar içindeki **"Pil Ayarını Aç"** düğmesine basın ve OEM ayarından *"Kısıtlama yok"* seçin (`canbagi_seans_raporu.txt` içinde `Pil ayari intent: acildi/acilamadi/basilmadi` kaydedilir).
- Test sonunda paylaşmadan önce Ayarlar -> Seans Raporu bölümündeki **"Ölçüm notu (1-2 cümle)"** alanına ortamı yazın; yeni ölçüm serisine başlamadan önce **"Seansı sıfırla"** düğmesine basın.

### Sıralı Test Adımları ve Teslim Edilecekler
1. **nRF Connect ham paket aralığı ölçümü (2 × 5 dk):**
   - Önce Xiaomi SOS açıkken Realme'de **nRF Connect** ile 5 dk (`0xFFFF`) **"Advertising interval"** ve toplam paket sayısını ölçün; ardından rolleri tersine çevirip Realme SOS açıkken Xiaomi'de 5 dk ölçün.
   - **Gönder:** İki yönün nRF Connect `Advertising interval` değeri + 5 dk paket sayısı.
2. **Tarama deneyi A/B/C (iki yönde):**
   - Ayarlar (dişli) → **"Tarama Deneyi Başlat (A/B/C 3×60 sn)"** (Xiaomi yayın → Realme deney; sonra Realme yayın → Xiaomi deney). Deney bitince normal tarama otomatik devam eder.
   - **Gönder:** Her iki telefonun `=== A/B/C TARAMA DENEYI SONUCLARI ===` tablosu.
3. **Çevremde yakalama ve GATT oranı (en az 20 dk, yeniden başlatma yok):**
   - Xiaomi yayın başlatır, 20 dk boyunca elle yeniden başlatma yapılmaz (sahte uyarının kalktığını ve `seq` gereksiz artmadığını doğrulayın). Realme `Çevremde`'de bekler.
   - **Gönder:** Her iki telefonun `canbagi_seans_raporu.txt` dosyası (içinde `SUREC BLOKLARI`, `Mini-beacon eleme nedenleri`, `Kaynak kisa hash (4-hex)`, `Ham aralik histogrami`).
4. **Ara ekranı canlı takip (5 m uzaklaş / yaklaş × 3, ekrandan ÇIKMADAN):**
   - Realme'de `Ara`'ya girip ekranı kapatmadan/çıkmadan 3 kez 5 m uzaklaşıp geri yaklaşın. Her defasında `Ölçülüyor -> Soğuyor / Isınıyor` ve bant değişim süresini kronometreyle not alın.
   - **Gönder:** 3 denemenin kronometre yanıt süreleri (sn) + `FOLLOW_SESSION` satırı.
5. **Mesafe kalibrasyon tablosu:**
   - [rssi_distance_template.csv](docs/phase0/rssi_distance_template.csv) şablonunu `0,5 / 1 / 2 / 5 / 10 m + duvar` için iki yönde doldurun.
   - **Gönder:** Doldurulmuş `rssi_distance_template.csv`.
6. **Ekran kapalı 10 dk:**
   - İki telefonun ekranı kilitli halde 10 dk bekleyin (`Guc kademesi dagilimi`, `Yayin yeniden baslatma` ve `ADV_MODE_CHANGE` kontrolü).
   - **Gönder:** `canbagi_seans_raporu.txt`.
7. **Yerel PC sunucusu + AFAD Paneli yükleme testi:**
   - PC'de [baslat_sunucu_panel.bat](baslat_sunucu_panel.bat) (veya `powershell -ExecutionPolicy Bypass -File tools\session\baslat_yerel.ps1`) başlatın; çıkan Wi-Fi adresini (veya `adb reverse tcp:8080 tcp:8080` ile `http://127.0.0.1:8080`) iki telefona girin → **"Bağlantıyı dene"** → ardından SOS yayını açıp Realme üzerinden sunucuya yüklenmesini doğrulayın.
   - **Gönder:** PC panel ekran görüntüsü + `canbagi_seans_raporu.txt` (`SERVER_HEALTH_CHECK` + `UPLOAD_RESULT`).

---

## BEŞİNCİ SEANS (Faz 13 Doğrulama)

> **Durum:** Gerçek BLE/Pil/Hotspot ölçümleri `CİHAZ TESTİ BEKLİYOR` statüsündedir. Pil muafiyeti verilmeden yapılan uzun süreli sonuçlar **geçersiz** sayılır (`Pil ayari intent: acildi` ve `ignoringBatteryOpt=true` zorunlu önkoşuldur).

### Zorunlu Önkoşul
1. İki telefonda da kurulum sihirbazı 4. perdeden veya Ayarlar'dan **"Pil Ayarını Aç"** düğmesine basın ve sistem/OEM ayarından *"Kısıtlama yok"* + Otomatik başlatma verin.
2. Paylaşmadan önce `canbagi_seans_raporu.txt` içinde **`Pil ayari intent: acildi`** ve **`ignoringBatteryOpt: true`** göründüğünü doğrulayın *(aksi halde seans geçersizdir uyarı bandı verilir)*.
3. Her ölçüm serisi başında **"Seansı sıfırla"** düğmesine basın ve Ayarlar → **"Rol"** (`Yayıncı` / `Alıcı`), **"Aralık (m)"** (`0,5..32`) ve **"Ölçüm notu"** alanlarını doldurun.

### Sıralı Test Adımları ve Teslim Edilecekler
1. **Yayın Deneyi `M1..M5` (1 m, her biri 60 sn, iki alıcıyla):**
   - Xiaomi (`2303CRA44A`) telefonunda **Ayarlar → Yayın Deneyi (`M1..M5`)** çalıştırın (önce Xiaomi → Realme alıcı, ardından Xiaomi → Samsung alıcı; gerçek SOS kapalıyken).
   - **Gönder:** Xiaomi'den `ADV_EXPERIMENT` tablosu içeren `canbagi_seans_raporu.txt` ve aynı zaman aralığındaki Realme / Samsung alıcı `canbagi_seans_raporu.txt` dosyaları.
2. **nRF Connect bağımsız X1–X3 karşılaştırması:**
   - M1/M2/M3 sırasındaki `M1..M5` verisini nRF Connect X1–X3 ile kıyaslayın (Xiaomi 2,02 sn katları kırılıyor mu?).
   - **Gönder:** nRF Connect ortalama aralık (ms) ve kopma sayısı notu.
3. **Xiaomi tarama durdurulmuş yayın (`M4`/`M5`) ile GATT oranı:**
   - Xiaomi'de M4 ve M5 açılınca kendi taraması deney boyunca durur; Realme ve Samsung'da **GATT başarı oranı** ve **`duration_ms`** değerini ölçün.
   - **Gönder:** Alıcı `canbagi_seans_raporu.txt` (`GATT:` ve `GATT sure dagilimi`).
4. **Yerel Sunucu + Hotspot Yükleme & Öz-Teşhis (`localhost:5173`):**
   - Hotspot açıp PC + telefonları bağladıktan sonra PC'de `powershell -ExecutionPolicy Bypass -File tools\session\baslat_yerel.ps1` çalıştırın. Çıktıda güvenlik duvarı uyarısı görürseniz Yönetici PowerShell'de şu komutu çalıştırın:
     ```powershell
     New-NetFirewallRule -DisplayName "CanBagi 8080" -Direction Inbound -LocalPort 8080 -Protocol TCP -Action Allow -Profile Any
     ```
   - Telefonda URL'yi kaydedin → **"Sunucu testi"** kartında **`GET /health`** + **"Şimdi Yükle"** sonucunu kontrol edin.
   - Sonra bir telefonun Wi-Fi'sını kapatıp SOS/yakalama yapın, ardından Wi-Fi'yı açın ve olayın `http://localhost:5173` **"Açık Olaylar"** listesine düşme süresini ölçün.
   - **Gönder:** PC panel ekran görüntüsü + `canbagi_seans_raporu.txt` (`Outbox durumu`, `Ag donusu yukleme gecikmesi (ms)` ≤15.000 ms).
5. **`nflTest` varyantı izin karşılaştırması (Samsung ve Realme):**
   - `app-nflTest-debug.apk` kurup konum izni vermeden taramanın başlayıp başlamadığını gözlemleyin.
   - **Gönder:** Raporun `Varyant (neverForLocation): nflTest` satırı ve Samsung izin ekranı görüntüsü.
6. **Ekran kapalı 10 dk (pil muafiyeti açık):**
   - `ignoringBatteryOpt=true` iken iki telefon 10 dk ekran kilitli bekleyin.
   - **Gönder:** `canbagi_seans_raporu.txt` (`Surec baslatma` sayısı ve `Onceki surec ipucu`).
7. **Açık alan mesafe tablosu (`0,5 / 1 / 2 / 5 / 10 / 20 / 32 m`, HER İKİ YÖNDE):**
   - [rssi_distance_template.csv](docs/phase0/rssi_distance_template.csv) şablonunu hem **Realme → Xiaomi** hem **Xiaomi → Realme** için doldurun.
   - **Gönder:** Doldurulmuş `rssi_distance_template.csv`.


---

## ALTINCI SEANS (Üç Telefon A→B→C Aktarım Doğrulaması)

> **Durum:** Gerçek 3 cihazlı (`Realme + Xiaomi + Samsung`) A→B→C SYNC_V1 aktarımı `CİHAZ TESTİ BEKLİYOR` statüsündedir. Pil muafiyeti **düğmeye basılarak** açılmadan yapılan testler geçersizdir.

### Zorunlu Önkoşullar
1. Üç telefonda da Ayarlar/Sihirbaz **"Pil Ayarını Aç"** düğmesine basılıp *"Kısıtlama yok"* + Otomatik başlatma verilir; **`canbagi_seans_raporu.txt` içinde `Pil ayari intent: acildi` ve `ignoringBatteryOpt: true`** doğrulanır.
2. Tüm telefonlar **şarjsız**, **USB çıkarık**; Google **nRF Connect** yüklü; Debug APK'da Ayarlar → **"Aktarım"** anahtarı **AÇIK** (varsayılan açık). Ayrıca ana/Hazır sekmesindeyken (**Çevremde sekmesi açık tutulmadan**) arka planda aktarım ve yakalamanın çalıştığı da kontrol edilir.
3. **Kurulum ve Room Şema Geçişi (v1 → v2) Kontrolü:**
   - **Realme** cihazına yeni APK'yı eski sürümün **ÜSTÜNE** kurun (kaldırmadan).
   - **Xiaomi** ve **Samsung** cihazlarına eski uygulamayı **kaldırıp temiz** kurun.
   - Açılışta çökme veya `"Kayıtlar açılamadı"` uyarısı görülürse mutlaka **Ölçüm Notu** alanına ve rapora yazın.
4. **Adlandırma kuralı:** Her senaryo bloğu sonunda dışa aktarılan raporlar **`rapor_<rol>_<model>_<adım aralığı>.txt`** adıyla kaydedilir (ör. `rapor_C_samsung_adim1-2.txt`).

### Öncelik Sırası *(Zaman azsa ÜST 4 adımı yapın)*
1. **[ÖNCELİK 1] `A → B → C` Ana Senaryo (`≤15 sn` hedefi; açık alan 20 m kuralı KALDIRILDI):**
   > *Not: 4. seansta 32,5 m açık alanda −93..−97 dBm okunduğu için yalnızca `≥20 m` uzaklık C'yi A'nın menzili dışına çıkarmaz; bu yüzden yayın gücü düşürme + duvar izolasyonu zorunludur.*
   - **(a) Yayın gücü + duvar kurulumu:** `A (Realme)` cihazında Ayarlar → **"Yayın gücü (test)" → SOS yayın gücü = `Çok düşük`** seçin (diğer telefonlar varsayılan kalabilir); `A` ile `C` arasında **en az bir duvar** (kapalı oda / koridor ayrımı) olsun.
   - **(b) ÖN DOĞRULAMA (Zorunlu):** `C (Samsung)` cihazında `A` SOS yayınındayken Çevremde listesinde **`A`'nın 2 dk boyunca GÖRÜNMEDİĞİNİ** doğrulayın ve bu ön bekleme sonunda `C`'nin Seans Raporu'nda `kisa_id` ham paket satırında **`A`'nın `kisa_id`'sinin `0` olduğunu** kontrol edin. *(`C`, `A`'dan tek bir ham paket bile aldıysa test **GEÇERSİZ** sayılır: `A`'yı daha kapalı bir odaya/ikinci duvar arkasına alıp tekrar doğrulayın.)*
   - **(c) Taşıyıcı üzerinden aktarım:** `B (Xiaomi)` cihazını `A`'nın **1–2 m** yanına koyun (`B` Çevremde'de `A`'yı yakalayıp GATT ile tam paketi alınca `Taşıyıcı yayını: açık` görünür). Ardından `C`'yi **duvarın arkasından `B`'nin 1–2 m yanına** yaklaştırın (`A` hâlâ duvar arkasında).
   - **(d) Kronometre:** `C` `B`'nin 1–2 m yanına geldiği andan Çevremde'de **"Aktarılan · X dk önce"** satırının çıkışına kadar geçen süreyi kronometreyle ölçün (**Hedef: `≤15 sn`**). Ayrıca **Çevremde sekmesi açık değilken** (Hazır sekmesinde) bildirim/rozet ve aktarımın tetiklenip tetiklenmediğini not edin.
   - **Gönder:** Ön doğrulama sonrası sıfırlanmamış `C` ve `B` `rapor_<rol>_<model>_adim1.txt` dosyaları (`Yayin gucu (tx_power)`, `Ham paket sayisi`, `Relay oturumlari`, `Aktarim gecikmesi (ms)` ve kronometre süresi) + Room şema geçişi notu.
2. **[ÖNCELİK 2] Yükleme (AFAD Paneli `localhost:5173`, `≤15 sn` hedefi):**
   - Yönetici PowerShell ile güvenlik duvarı kuralını açın (`New-NetFirewallRule -DisplayName "CanBagi 8080" -Direction Inbound -LocalPort 8080 -Protocol TCP -Action Allow -Profile Any`), PC'de `powershell -ExecutionPolicy Bypass -File tools\session\baslat_yerel.ps1` çalıştırın.
   - Telefonlarda **"Sunucu testi"** ile `GET /health` doğrulayın; sonra `C`'de Wi-Fi'yı açıp aktarılan olayın panelde görünme süresini ölçün (**Hedef: `≤15 sn`**).
   - **Gönder:** Panel ekran görüntüsü + `rapor_C_<model>_adim2.txt`.
3. **[ÖNCELİK 3] `nRF Connect X2` (Xiaomi TX Donanım Hızı Testi):**
   - Xiaomi'de CanBağı uygulamasını **KAPATIN**. Xiaomi **nRF Connect → Advertiser** (`Company ID = 0xFFFF`, `100 ms`), Realme **nRF Connect Scanner** (2 dk, 1 m).
   - **Gönder:** 2 dk toplam paket sayısı (Xiaomi donanımı mı yavaş yoksa uygulama ayarı mı kanıtlanır).
4. **[ÖNCELİK 4] Yayın Deneyi `M1..M5` (Xiaomi yayıncı):**
   - Xiaomi → Realme ve Xiaomi → Samsung (1 m, her mod 60 sn) çalıştırın.
   - **Gönder:** Xiaomi ve alıcıların `rapor_<rol>_<model>_adim4.txt` (`ADV_EXPERIMENT` tablosu + `kisa_id` aralık istatistikleri).
5. **nRF Connect `X1` / `X3` kıyaslaması:** Uygulama SOS yayını vs nRF Connect ham paket aralıklarını kıyaslayın (**Gönder:** paket/sn tablosu).
6. **Rolleri Değiştir (`Xiaomi A`, `Realme B`, `Samsung C`):** Adım 1'i ters rollerle (`A` yayın gücü `Çok düşük` + ≥1 duvar + ön doğrulama) tekrarlayın (**Gönder:** `rapor_<rol>_<model>_adim6.txt`).
7. **Tombstone (`A Güvendeyim`) Relay Yayılımı:** A "Güvendeyim" basınca B → C üzerinden kaydın ve panel olayının kapandığını doğrulayın (**Gönder:** panel görüntüsü + `rapor_*.txt`).
8. **Ekran Kapalı `10 dk`:** B ve C ekran kilitli 10 dk bekletilip arka planda relay oturumu ve taşıyıcı yayını kontrol edilir (**Gönder:** `rapor_*.txt`).
9. **Açık Alan Mesafe Tablosu:** `0,5 / 1 / 2 / 5 / 10 / 20 / 32 m` ölçümlerini [rssi_distance_template.csv](docs/phase0/rssi_distance_template.csv) şablonuna yazın (**Gönder:** doldurulmuş CSV).
