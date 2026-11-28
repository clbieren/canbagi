# CanBağı — 2 Telefon İlk Saha/Masaüstü Seans Rehberi (Tek Sayfa)

> **Not:** Bu bir **TEST** seansıdır. Uygulama gerçek 112/AFAD sistemine veri göndermez. Kurtarıcı değilsiniz; enkaza girmeyin.

## 1. Hazırlık (İki Telefonda)
1. **Geliştirici Seçenekleri:** Ayarlar → Telefon Hakkında → *Derleme Numarası*na 7 kez dokun.
2. **USB Hata Ayıklama:** Geliştirici Seçenekleri → *USB Hata Ayıklama*yı aç.
3. **Xiaomi / Redmi / Poco Ek Adım:** Geliştirici Seçenekleri içinde *USB üzerinden yükle* ve *USB hata ayıklama (Güvenlik ayarları)* aç; Pil tasarrufu = **Kısıtlama yok**, *Otomatik başlatma* = **Açık**.
4. Bilgisayarda ön kontrol: `.\tools\session\kontrol.ps1`

## 2. Kurulum ve Sunucu Başlatma
1. Sunucu + PostgreSQL + Paneli başlat: `.\tools\session\baslat.ps1` (sorulan admin kullanıcı/parolasını gir).
2. APK derle ve bağlı iki telefona kur: `.\tools\session\kur.ps1` (`adb` yoksa `app-standard-debug.apk` dosyasını telefona atıp kur).
3. İki telefonda da ilk açılan **7 Adımlı Kurulum Sihirbazı**nı tamamla:
   - Adım 2: KVKK TASLAK aydınlatma kutusunu işaretle (onay olmadan SOS ve yükleme kapalıdır; yalnızca 112 çalışır).
   - Adım 3–4: Bluetooth, Konum, Bildirim izinlerini ve Pil Optimizasyonu muafiyetini ver.
4. B telefonunda üstteki *Demo Sunucu URL* alanına `http://127.0.0.1:8080` (USB `adb reverse` ile) veya bilgisayarın yerel IP'sini (`http://192.168.x.x:8080`) yazıp **Kaydet & Kayıt Ol**'a bas.

## 3. Test Senaryoları (S1–S8)
| # | Senaryo | Yapılacak İşlem | Beklenen Sonuç |
|---|---|---|---|
| **S1** | Yan yana (1 m) | A: Afetzede → **SOS Başlat**; B: Gönüllü → **BLE Taramayı Başlat** | B'de `Kısa ID` kartı + `Cihazda Saklandı` rozeti |
| **S2** | Ekran kilitli (10 dk) | İki telefonun ekranını kilitle, 10 dk bekle | Kalıcı bildirim düşmez; `Rapor` sekmesinde sessizlik/yakalama kayıtlı |
| **S3** | Arka plan | B'de uygulamayı alta al (Ana Ekran) | FGS çalışır; yakalama sürer |
| **S4** | Pil tasarrufu | A veya B'de sistem Pil Tasarrufunu aç | Yayın/tarama davranışı ve düşme varsa `Rapor`a işlenir |
| **S5** | Duvar arkası | A ile B arasına 1–2 duvar koy (5–10 m) | RSSI düşer ama yakalama sürer; GATT başarısı/133 sayısı `Rapor`da |
| **S6** | İnternet → Panel | B'yi internete bağla → **Şimdi Yükle** → tarayıcıda `http://localhost:5173` aç | Rozet `Sunucuya İletildi` olur; olay panelde ve haritada görünür |
| **S7** | Yeniden başlatma | Telefonu kapatıp aç, uygulamayı aç | `BOOT_COMPLETED` yoktur; Koruma Modu açıktıysa **"Koruma Modu durdu"** uyarısı ve tek dokunuşla yeniden başlatma çıkar; outbox korunur |
| **S8** | A ↔ B değişimi | A'da **Güvendeyim**'e bas; rolleri değiştir (B SOS, A gönüllü) | A'da imzalı tombstone; B→A yakalama ve yükleme çalışır |

## 4. Seans Sonu Geri Gönderilecekler (`adb` Gerekmez)
1. Her iki telefonda **Rapor** sekmesi → **Özeti Yenile** → **Raporu Paylaş (.txt)** (tek dosya: üstte özet + donanım, altta koordinatsız olaylar).
2. Bilgisayar bağlıysa isteğe bağlı logcat: `.\tools\session\log.ps1 -SessionLabel "S1_S8" -DumpAndExit`
3. Panel ekran görüntüsü (`http://localhost:5173`) + varsa hata notu.
4. Temizlik: `.\tools\session\temizle.ps1`

## 5. Seans Raporu → `docs/phase0/device_matrix.csv` Sütun Eşlemesi (D3)
| Seans Raporu Alanı | `device_matrix.csv` Sütunu |
|---|---|
| `Cihaz: <Üretici> <Model> (API <N>)` + CSV satırı | `manufacturer`, `model`, `android_version`, `api_level` |
| `BLE Yetenekleri` (`Multi-Adv`, `ExtAdv`, `MaxAdvLen`, `CodedPHY`, `2M`, `Offload`) | `multi_adv`, `ext_adv`, `max_adv_len`, `coded_phy`, `phy_2m`, `offload_filter`, `offload_batch` |
| `Yayin suresi (ms)` + `ADV_START`/`ADV_FAILURE` | `legacy_adv_ok`, `ext_adv_rx_ok`, `coded_phy_rx_ok` |
| `En uzun sessizlik (ms)` + `FGS_LIFECYCLE` / `Surec baslatma` | `fgs_screen_off_min` |
| `GATT: <başarı>/<deneme> (%<oran>), hata133=<N>` | `gatt_success_pct`, `gatt_err133_count`, `gatt_avg_ms` |
| `Guc kademesi dagilimi` + Modül 7 pil notu | `battery_pct_per_hr`, `battery_test_notes` |
