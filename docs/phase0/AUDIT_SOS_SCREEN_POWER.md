# CanBağı — SOS Aktifken Ekran ve Güç Davranışı Denetimi (`AUDIT_SOS_SCREEN_POWER`)

**Tarih:** 2026-11-28 · **Faz:** 9.1 (Görev 5) · **Cihaz Durumu:** Fiziksel cihaz yok (`CİHAZ TESTİ BEKLİYOR`)

## 1. Kod Yolu İncelemesi
| Konu | Dosya ve Bulgu | Durum |
|---|---|---|
| Ekran otomatik kapanması | `MainActivity.kt` içinde `FLAG_KEEP_SCREEN_ON` veya `WakeLock` kullanılmaz; `SosScreenPowerPolicy.forActiveSos().keepScreenOn == false`. Sistem zaman aşımı ekranı normal şekilde kapatır. | Doğrulandı (JVM) · Cihaz testi bekliyor |
| Ekran parlaklığı | Uygulama `WindowManager.LayoutParams.screenBrightness` değerini otomatik değiştirmez; kullanıcıya parlaklığı kısma ve ekranı kapatma önerisi gösterilir. | Tasarım kararı (aşağıda) |
| Kilit ekranı bildirimi | `ProtectionModeService.kt` (`startForegroundSafe()`): `NotificationCompat.VISIBILITY_PUBLIC` eklendi (bildirimde kişisel veri/konum yoktur). | Düzeltildi + test edildi |
| Ekranı kapatma önerisi | `strings.xml` (`power_saving_tip`): *"Ekranı kapatın (yayın arka planda sürer), uçak modu + Bluetooth açık tutun, parlaklığı kısın."* | Düzeltildi |
| Bildirim önceliği ve kapatılabilirliği | `NotificationManager.IMPORTANCE_LOW`, `setOngoing(true)`, `setAutoCancel(false)`, `setSilent(true)`, `CATEGORY_SERVICE`, `FOREGROUND_SERVICE_IMMEDIATE`. Not: Android 14+ sistem düzeyinde kullanıcı FGS bildirimlerini kaydırabilir; hizmet çalışmaya devam eder ancak kullanıcıya görünürlük için `ongoing=true` korunur. | Düzeltildi + test edildi |

## 2. Bulunan Açık Hatalar ve Düzeltmeler
| # | Bulunan Hata | Düzeltme | Doğrulayan Test |
|---|---|---|---|
| **P1** | `ProtectionModeService` bildiriminde `VISIBILITY_PUBLIC`, `CATEGORY_SERVICE`, `setAutoCancel(false)` ve `FOREGROUND_SERVICE_IMMEDIATE` eksikti (kilit ekranında gizlenme ve Android 12+ 10 sn gecikme riski). | `SosScreenPowerPolicy` + `ProtectionModeService.startForegroundSafe()` güncellendi. | `SosScreenPowerAuditTest` |
| **P2** | `power_saving_tip` metni ekranı kapatma / kilitleme önerisini açıkça içermiyordu. | `strings.xml` `power_saving_tip` güncellendi. | `SosScreenPowerAuditTest` |

## 3. Tasarım Kararı Bekleyen Noktalar (Kod Yazılmadı — KARAR BEKLİYOR)
1. **SOS aktifken otomatik parlaklık düşürme:** Uygulama ekran parlaklığını otomatik %10'a çekmeli mi, yoksa kullanıcıya mı bırakmalı? *(Artı: OLED/LCD pil tasarrufu; Eksi: güneş ışığında 112/İptal düğmeleri okunmayabilir. Öneri: Otomatik düşürme YAPMA, mevcut metin önerisiyle bırak).*
2. **Kilit ekranı "SOS Aktif" tam ekran aktivitesi (`setShowWhenLocked`):** Kilit ekranı bildirimi yeterli mi, yoksa kilit ekranı üstünde özel durum kartı mı olmalı? *(Öneri: İlk fazda yalnızca `VISIBILITY_PUBLIC` kalıcı bildirim; ek aktivite karmaşıklığı ve pil maliyeti gereksiz).*
