# Geliştirme Günlüğü (DEVLOG) — CanBağı

Saat damgasız sıra numarasıyla her küçük adımın sonucu, karşılaşılan sorunlar ve kararlar kaydedilir.

---

## Adım 1 — Ortam Doğrulaması ve Modül 1 İlk Derleme
- **Hedef:** JDK, Android SDK, `adb`, Gradle Wrapper doğrulaması ve Modül 1 (`standard` + `nflTest`) derleme/test/lint kontrolü.
- **Sonuç:** GEÇTİ (`assembleStandardDebug`, `assembleNflTestDebug`, `testStandardDebugUnitTest`, `lintStandardDebug` -> `BUILD SUCCESSFUL`).
- **Ortam:**
  - `JAVA_HOME`: `D:\AndroidStudio\jbr` (OpenJDK 21.0.10, `jlink.exe` mevcut)
  - `adb`: 1.0.41 (37.0.0-14910828, `C:\Users\clbie\AppData\Local\Android\Sdk\platform-tools\adb.exe`)
  - Gradle: 8.14, Kotlin 2.0.21, AGP 8.7.3
- **Karşılaşılan Sorunlar ve Kararlar:**
  1. Varsayılan `PATH` içinde `java` ve `adb` yoktu; IntelliJ JBR 21.0.8 `jlink.exe` içermediği için AGP `JdkImageTransform` başarısız oldu; `openjdk-25` Gradle 8.14 ile uyumsuzdu. Android Studio'nun gömülü `D:\AndroidStudio\jbr` (JDK 21.0.10, `jlink.exe` mevcut) kullanılarak sorun çözüldü.
  2. Depo ASCII yola (`C:\dev\canbagi`) taşındığı için `android/gradle.properties` içindeki deneysel `android.overridePathCheck=true` satırı kaldırıldı.
- **Kendini Denetim:**
  - Rapor uyumu: Modül 1 donanım yetenek tarayıcısı ve `standard`/`nflTest` varyant ayrımı ADR-006/ADR-007 ile uyumlu.
  - Yasak kontrolü: `ACTION_CALL`, `CALL_PHONE`, koordinat loglama veya kişisel veri yok (`neverForLocation` yalnızca `nflTest` varyantında).
  - Sınır/cihaz durumu: Modül 1 **DERLENDİ+TEST GEÇTİ, CİHAZDA TEST EDİLMEDİ**.
  - Uyarılar: Yalnızca Gradle 9.0 deprecation notu var; lint hata sayısı 0.
