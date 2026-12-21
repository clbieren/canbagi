# CanBağı

İnternet ve hücresel şebeke çöktüğünde, afetzede cihazının ek donanım olmadan **Bluetooth Low Energy (BLE)** ile kriptografik imzalı SOS sinyali yayınlamasını, çevredeki gönüllü cihazların bunu şifreli olarak saklayıp taşıyıcıdan taşıyıcıya aktarmasını (*store-and-forward*, `SYNC_V1`) ve internet bulunan ilk noktada yetkili sunucuya iletmesini sağlayan **tamamlayıcı "B planı"** acil haberleşme ağı.

> **Önemli İlke:** CanBağı; 112, AFAD Acil veya BiP'in yerine geçmez, şebeke kesildiğinde onları tamamlar. **Yaşam-kritik akışta yapay zekâ kullanılmaz:** güven sınıflandırması tamamen deterministik kriptografik imza doğrulamasına ve bağımsız gözlemci sayısına dayanır; sistem otomatik kurtarma önceliklendirmesi veya ekip yönlendirmesi yapmaz (insan operatör onaylı karar destek). **Şu an yalnızca Android (8.0–15 / API 26–35) telefonlarda çalışır.**

---

## Sistem Mimarisi

```mermaid
flowchart LR
    V["Afetzede Cihaz (Android)<br/>27 B Mini-Beacon + <=200 B P-256 Tam Paket<br/>Mors Düdük / Fener / 112 ACTION_DIAL"]
    R["Gönüllü / Taşıyıcı Cihazlar<br/>Room + SQLCipher Store-and-Forward<br/>SYNC_V1 (A -> B -> C) + RSSI Yönlendirme"]
    S["Ktor Sunucu (:server)<br/>PostgreSQL 16 + PostGIS + Redis<br/>12 Adımlı Doğrulama + RetentionJob"]
    P["Yetkili Komuta Paneli (/panel)<br/>React + TypeScript + MapLibre GL<br/>Argon2id + RFC 6238 TOTP 2FA"]

    V -- "BLE Adv + GATT" --> R
    R -- "SYNC_V1 GATT<br/>(Özet + Fark + ACK)" --> R
    R -- "HTTPS / WorkManager<br/>(İnternet Bulunca)" --> S
    S -- "REST API (RBAC + CSRF)" --> P
```

---

## Monorepo Yapısı (6 Modül + Araçlar)

| Yol | Bileşen | Teknoloji |
|-----|---------|-----------|
| `/android/protocol` | `:protocol` — İkili protokol kodekleri ve kripto (`v1.1`, `SYNC_V1`, `COMMAND_V1`) | Saf Kotlin JVM, JCA ECDSA P-256 / HMAC-SHA256 |
| `/android/core` | `:core` — 6 kademeli güç durum makinesi, SOS yaşam döngüsü, `SyncEngine` | Saf Kotlin JVM |
| `/android/app` | `:app` — Android istemci (BLE, GATT, FGS, Room/SQLCipher, Keystore, UI) | Kotlin, Jetpack Compose, API 26–35 |
| `/server` | `:server` — Doğrulama hattı, mekansal kümeleme, KVKK `RetentionJob` | Kotlin/Ktor, PostgreSQL 16/PostGIS, Flyway, Redis |
| `/panel` | `/panel` — Yetkili operatör komuta haritası ve olay yönetimi | React 18, TypeScript, MapLibre GL, Vite |
| `/tools/sim` | `:sim` — 30 tohumlu ayrık-olay tespit simülatörü (`SimV2`) | Kotlin JVM |
| `/tools/verify_py` | Bağımsız Python altın vektör ve OpenAPI HTTP sözleşme doğrulayıcıları | Python 3 |
| `/docs` | Protokol şartnameleri, ADR kararları, risk kaydı, simülasyon ve saha raporları | Markdown, OpenAPI 3.0, JSON/CSV |

---

## Teknik Öne Çıkanlar

1. **Çift Katmanlı İkili BLE Protokolü (`v1.1`):**
   - **Mini-Beacon (20 B yük / 3 B `Flags` + AD/CompanyID ile `27 B ≤ 31 B`):** `~11 m` konum (`1e-4°`), kişi sayısı, `%7` adımlı pil, log ölçek doğruluk, oturum başına dönen 4 B `kisa_id = HMAC-SHA256(k_cihaz, message_id)[0..3]`, `seq`, `age_min` ve 4 B HMAC etiketi.
   - **Tam Paket (`129–200 B`, GATT / Extended Adv):** `1e-7°` hassas konum, triyaj etiketi notu, `8 B` HMAC ve **`64 B` ham `R||S` ECDSA P-256 imzası**. Çevrimdışı ilk kurulumda **`TLV 0x05`** (33 B sıkıştırılmış açık anahtar) eklenir.
2. **Sahte İhbar Korumalı Taşıyıcı Aktarımı (`SYNC_V1`):**
   - Gönüllü cihazlar özet vektör ve fark transferiyle kayıtları internet olmadan birbirine (`A → B → C` ve `demoMultiHop` derleme bayrağı arkasında çoklu atlama `A → B → C → D`) aktarır, imzalı sunucu ACK ile gereksiz tekrarları durdurur.
   - Sunucuda tam paketi olmayan Mini-Beacon gözlemleri tek başına olay açmaz; `unresolved_sightings` tablosunda en az **2 bağımsız gözlemci** eşiğiyle değerlendirilir.
3. **Hayatta Kalma ve Son Metre Kurtarma Araçları:**
   - 6 kademeli `PowerStateMachine` (ilk 60 sn hızlı keşif sonrası `BALANCED`/`LOW_POWER` inişi), aktif çağrıda `#000000` OLED ekran, zaman-farkındalıklı RSSI histerezis yönlendirmesi (`Yaklaşıyorsunuz / Uzaklaşıyorsunuz`).
   - Düşük pil korumalı (`≤%20` flaş, `≤%10` düdük otomatik kesme) `3150 Hz` Mors SOS düdüğü + kamera feneri, enkaz triyaj etiketleri (yaralı, çocuk/yaşlı, ilaç), çevrimdışı koordinatlı SMS taslağı (`ACTION_SENDTO`), `112` paralel arama (`ACTION_DIAL`) ve tek dokunuşlu acil rıza (`kvkk-acil-v1`).
4. **Veri Güvenliği ve KVKK Tasarımı:**
   - Ad, TC kimlik, telefon numarası veya sabit MAC toplanmaz; uygulama ve sunucu loglarına koordinat yazılması kod düzeyinde engellenir.
   - Cihaz anahtarları Android Keystore'da, yerel kuyruk `Room + SQLCipher` ile şifreli tutulur. Üretim derlemesinde düz HTTP ve test kriptosu Gradle kapılarıyla (`verifyNoCleartextInRelease`, `verifyNoTestCryptoInRelease`) bloke edilir.
   - Panelde `Argon2id` parola özeti, `RFC 6238 TOTP` 2FA, `HttpOnly; Secure; SameSite=Strict` çerez, CSRF koruması ve rol tabanlı erişim (`viewer/operator/admin`) uygulanır.
   - `RetentionJob` kapanmış olay konumlarını varsayılan **30 günde** anonimleştirir, **180 günde** siler (hukuk onayına göre yapılandırılabilir); koordinatsız `audit_log` salt-eklenir tutulur.

---

## Mevcut Durum, Doğrulama ve Bilinen Sınırlar

- **Otomatik Doğrulama:** **439 otomatik test (`431 JVM + 8 Panel`)**, bağımsız Python altın vektör/aktarım/OpenAPI sözleşme testleri (`25/25` aktarım vektörü), `lintStandardDebug` (`0` hata) ve mutasyon kalıntısı koruma kapısı (`verifyNoMutationResidue`). Ayrıntılar: [TEST_INVENTORY.md](docs/phase0/TEST_INVENTORY.md).
- **Fiziksel Cihaz Doğrulamaları:** 3 farklı Android OEM telefonda (**Realme RMX3710 Android 15**, **Samsung**, **Xiaomi**) canlı BLE yayın, tarama, GATT tam paket okuma ve `A → B → C` aktarım testleri koşuldu; Android 15 izinsiz `ProtectionModeService` çökmesi (`03a8071`), Samsung düşük güç GATT zaman aşımı (`15 sn` tavan + `BALANCED` taşıyıcı) ve ertelenen izin sonrası `ADV_START` yayın süresi telemetrisi düzeltildi. Donanım matrisi: [device_matrix.csv](docs/phase0/device_matrix.csv).
- **Simülatör (`SimV2`, 30 tohum — saha verisi DEĞİL, tasarım hipotezi):** `%5` kurulum ve `15 m` etkin menzilde 24 saatte **`%68,3 ± %5,9`** teslim; `10.000` sahte paket taşkınında **`%0`** geçerli çağrı kaybı. Ağır enkaz (`4 m → %4,7`) ve yüksek OEM öldürme (`%20/sa → %35,0`) temel kırılma eksenleridir ([SIM_REPORT_V2.md](docs/sim/SIM_REPORT_V2.md)).
- **Bilinen Sınırlar:**
  - Şu an yalnızca **Android** desteklenir (`iOS` `CoreBluetooth` arka plan kısıtları `R-11`'de belgelenmiştir).
  - Resmi Bluetooth SIG Company ID tescili yapılana kadar geçici **`0xFFFF`** test kimliği kullanılır (`ADR-007`).
  - KVKK aydınlatma ve acil rıza (`kvkk-acil-v1`) metinleri hukuki görüş bekleyen **`TASLAK`** statüsündedir (`ADR-016`, `ADR-018`).
  - 30+ cihazlı saha tatbikatı ve 8 saatlik ekran kapalı pil eğrisi ölçümü henüz yapılmamıştır.

---

## Kurulum ve Çalıştırma (Windows PowerShell)

### 1. Android / JVM Testleri ve Derleme
Derleme için **`jlink` içeren JDK 17 veya JDK 21** gereklidir (JDK 25 Gradle 8.14 ile uyumsuzdur):
```powershell
$env:JAVA_HOME = "<JDK_17_VEYA_21_YOLU>"
Set-Location C:\dev\canbagi\android
.\gradlew.bat :protocol:test :core:test :sim:test :app:testStandardDebugUnitTest :app:lintStandardDebug :verifyNoMutationResidue :app:assembleStandardDebug :app:assembleStandardRelease
```
*(Sunucu Docker entegrasyon testi `PostgresPostGisIntegrationTest` için Docker Desktop açık olmalıdır; diğer sunucu testleri `.\gradlew.bat :server:test` ile çalışır.)*

### 2. Tek Tıkla Yerel Sunucu + Operatör Paneli
Depo kökünde [baslat_sunucu_panel.bat](baslat_sunucu_panel.bat) dosyasını çalıştırabilir veya adımları manuel başlatabilirsiniz:
```powershell
Set-Location C:\dev\canbagi
Copy-Item .env.example .env
docker compose up -d   # PostgreSQL/PostGIS:5433 + Redis:6380

# Ktor Sunucu (yerel test modu, HTTP yalnızca ALLOW_INSECURE_HTTP_TEST=true ile)
$env:JAVA_HOME = "<JDK_17_VEYA_21_YOLU>"
$env:ALLOW_INSECURE_HTTP_TEST = "true"
Set-Location C:\dev\canbagi\android
.\gradlew.bat :server:run
```
Ayrı bir terminalde operatör paneli (`/panel`):
```powershell
Set-Location C:\dev\canbagi\panel
npm install
npm test
npm run dev
```

### 3. Bağımsız Python Doğrulayıcıları
```powershell
Set-Location C:\dev\canbagi
python tools\verify_py\verify_vectors.py
python tools\verify_py\verify_relay_transport.py
python tools\verify_py\verify_server_contract.py http://127.0.0.1:8080
```

### 4. Fiziksel Android Telefonlarla Bağlantı Testi
- **USB (`adb reverse`, önerilen):** `adb reverse tcp:8080 tcp:8080` çalıştırıp uygulama içi debug ayarlarında sunucu adresini `http://127.0.0.1:8080` bırakın.
- **Aynı Wi-Fi / LAN IP:** `ipconfig | Select-String "IPv4"` ile bilgisayar IP'sini öğrenin ve debug ayarlarına `http://<PC_LAN_IP>:8080` girin (`release` derlemesinde düz HTTP kesinlikle kapalıdır, yalnızca HTTPS kabul edilir).

---

## Teknik Belgeler Dizini

- [PROTOCOL_V1_1.md](docs/PROTOCOL_V1_1.md) — İkili protokol v1.1 bayt düzeni ve kriptografik sözleşme
- [SYNC_V1.md](docs/SYNC_V1.md) — Taşıyıcıdan taşıyıcıya özet vektör / fark transferi protokolü
- [RELAY_ANDROID.md](docs/RELAY_ANDROID.md) — Android GATT relay ve taşıyıcı varlık yayını mimarisi
- [openapi.yaml](docs/api/openapi.yaml) — Sunucu REST API OpenAPI 3.0.3 sözleşmesi
- [DECISIONS.md](docs/DECISIONS.md) — Mimari karar kayıtları (`ADR-001` – `ADR-018`)
- [RISKS.md](docs/RISKS.md) — Teknik/OEM risk kaydı ve güncel doğrulama durumları (`R-01` – `R-11`)
- [SIM_REPORT_V2.md](docs/sim/SIM_REPORT_V2.md) — 30 tohumlu ayrık-olay simülasyon raporu
- [TEST_INVENTORY.md](docs/phase0/TEST_INVENTORY.md) — Otomatik test envanteri
- [FINAL_REPORT_26.md](docs/FINAL_REPORT_26.md) — Son 3-telefon canlı inceleme ve düzeltme raporu
