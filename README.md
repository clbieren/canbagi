# CanBağı

İnternet ve hücresel şebeke çöktüğünde, afetzede cihazının kısa bir SOS sinyalini BLE (Bluetooth Low Energy) ile yayınlamasını, gönüllü cihazların bunu yakalayıp cihazda saklamasını (store-and-forward) ve internet bulduğunda yetkili sunucuya iletmesini hedefleyen **tamamlayıcı "B planı"** katmanı.

> **Önemli İlke:** CanBağı; 112, AFAD Acil veya BiP'in yerine geçmez, onları tamamlar. Gerçek cihazda ölçülmemiş hiçbir menzil, enkaz içi erişim veya kurum entegrasyonu iddiası yapılmaz. **Şu an yalnızca Android telefonlarda çalışır.**

## Depo Yapısı (Monorepo)

- `/android` — Yerel Android uygulaması (Kotlin, Jetpack Compose; Faz 0: CanBağı Spike)
- `/server` — Sunucu API + PostgreSQL/PostGIS + Redis (Faz 3)
- `/panel` — Yetkili web paneli (React + TypeScript + MapLibre GL, Faz 4)
- `/docs` — Mimari kararlar ([DECISIONS.md](docs/DECISIONS.md)), risk kaydı ([RISKS.md](docs/RISKS.md)), Faz 0 ölçüm raporları ([phase0/](docs/phase0/))
- `/tools` — Yardımcı betikler ve test araçları

## Mevcut Durum

- **Aktif Faz:** Faz 0 (Cihaz ve Fizibilite Spike'ı — Modül 1–7, cihaz testi bekliyor) + Faz 1 (`:protocol` v1.1) + Faz 2 (`:core` + `:app`) + **Faz 3 (`:server` Kotlin/Ktor + PostgreSQL/PostGIS + Flyway + OpenAPI 3)**.
- **Araç Sürümleri:** Gradle `8.14` (bkz. ADR-008), AGP `8.7.3`, Kotlin `2.0.21`, Jetpack Compose BOM `2024.12.01`, Ktor `2.3.12`, PostgreSQL/PostGIS `16-3.4-alpine`, `minSdk=26`, `compileSdk/targetSdk=35`, Java hedefi `17`.

## Derleme Ortamı Kurulumu (Makineye Özgü Yollar Repoya Yazılmaz)

- Depo içinde (`android/gradle.properties`) makineye özgü JDK/SDK yolu **bulunmaz** (`android/local.properties` `.gitignore` altındadır).
- Derleme için **`jlink` içeren bir JDK 17 veya JDK 21** (ör. Android Studio gömülü JBR veya Adoptium Temurin 17/21) gereklidir. IntelliJ JBR (jlink içermeyen) veya JDK 25 (Gradle 8.14 ile uyumsuz) kullanılmamalıdır.
- JDK yolunu yalnızca kendi makinenizde `JAVA_HOME` ortam değişkeni veya kullanıcı düzeyi `~/.gradle/gradle.properties` (`org.gradle.java.home=...`) üzerinden tanımlayın:
  ```powershell
  $env:JAVA_HOME = "<JDK_17_VEYA_21_YOLU>"
  cd C:\dev\canbagi\android
  .\gradlew.bat :protocol:test :core:test :server:test :app:testStandardDebugUnitTest :app:assembleStandardDebug :app:assembleNflTestDebug :app:assembleStandardRelease :app:lintStandardDebug
  ```

## Faz 3 Sunucu ve Docker Compose Çalıştırma (Windows PowerShell)

1. Örnek ortam dosyasını kopyalayın (gerçek sırları repoya yazmayın):
   ```powershell
   cd C:\dev\canbagi
   Copy-Item .env.example .env
   ```
2. PostgreSQL/PostGIS (port **5433**) ve Redis (port **6380**) servislerini başlatın:
   ```powershell
   docker compose up -d
   docker compose ps
   ```
3. Ktor sunucusunu yerel test modunda başlatın:
   ```powershell
   $env:JAVA_HOME = "<JDK_17_VEYA_21_YOLU>"
   $env:ALLOW_INSECURE_HTTP_TEST = "true"
   cd C:\dev\canbagi\android
   .\gradlew.bat :server:run
   ```
4. Bağımsız Python HTTP sözleşme testini çalıştırın:
   ```powershell
   cd C:\dev\canbagi
   python tools\verify_py\verify_server_contract.py http://127.0.0.1:8080
   ```


## Faz 8 — İki Telefonla İlk Demo Bağlantısı (Windows PowerShell)

### Seçenek 1 (Önerilen — Güvenlik Duvarı Gerektirmez): `adb reverse`
Telefonu USB ile bağladıktan sonra:
```powershell
adb reverse tcp:8080 tcp:8080
```
Uygulamanın debug ekranındaki **Demo Sunucu URL** alanını varsayılan `http://127.0.0.1:8080` bırakıp **Kaydet & Kayıt Ol** düğmesine basın.

### Seçenek 2: Aynı Wi-Fi / LAN IP Üzerinden
1. Dizüstü IPv4 adresini öğrenin:
   ```powershell
   ipconfig | Select-String "IPv4"
   ```
2. Windows Güvenlik Duvarında yerel ağ (Private) için 8080 portuna geçici izin verin (Yönetici PowerShell):
   ```powershell
   New-NetFirewallRule -DisplayName "CanBagi Dev 8080" -Direction Inbound -Protocol TCP -LocalPort 8080 -Action Allow -Profile Private
   ```
3. Telefonu aynı Wi-Fi ağına bağlayın; debug derlemesinde `http://<LAPTOP_IP>:8080` girin (release derlemesinde düz HTTP `verifyNoCleartextInRelease` ile kesinlikle kapalıdır, yalnızca HTTPS kabul edilir).
