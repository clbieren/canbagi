# CanBağı — Tasarım Sistemi (Kurtarma Enstrümanı / Taktiksel Sadelik)

**Tek Kaynak:** `android/app/src/main/java/com/canbagi/app/ui/theme/CanBagiDesignSystem.kt` (`CanBagiTokens`). Ekran dosyalarında sabit renk (`Color(0x...)`) veya sabit boyut (`.dp` / `.sp`) kullanımı yasaktır.

## 1. Renk Token'ları ve WCAG AA Doğrulaması
| Token | Açık Tema | Koyu Tema | Not |
|---|---|---|---|
| `background` | `#F5F6F8` | `#000000` | Warm Alabaster / Aktif SOS pil dostu saf OLED `#000000` |
| `surface` (kart) | `#FFFFFF` | `#111318` | `1dp` `outline` kenarlıklı, `20dp` köşe |
| `segmentedTrack` | `#E8ECF1` | `#1B1F27` | Tuş takımı ve sayaç rozeti zemini |
| `textPrimary` | `#0F172A` | `#F8FAFC` | Kontrast ≥ 17.8:1 (açık temada yüzen dock zemini) |
| `textSecondary` | `#475569` | `#94A3B8` | Kontrast ≥ 6.4:1 |
| `outline` (ayırıcı) | `#DCE1E8` | `#252A34` | `1dp` kenarlık / `0.5dp` kart içi ayırıcı |
| `primaryAction` / `onPrimaryAction` | `#C81E2B` / `#FFFFFF` | `#FF4D58` / `#000000` | Kontrast ≥ 5.8:1 |
| `info` / `infoContainer` | `#1D4ED8` / `#EBF2FE` | `#60A5FA` / `#0E1E36` | Seçili sekme hapı, odak, bilgi (≥ 5.4:1) |
| `success` / `successContainer` | `#116B3E` / `#E6F4EC` | `#34D399` / `#0B261C` | Yaklaşıyorsunuz, güçlü sinyal, yayın sürüyor (≥ 5.8:1) |
| `warning` / `warningContainer` | `#9A4300` / `#FEF3E6` | `#FBBF24` / `#291D07` | Uzaklaşıyorsunuz, güvenlik kartı, eski sinyal (≥ 5.8:1) |
| `error` / `errorContainer` | `#C81E2B` / `#FDECEC` | `#FF5A65` / `#2B1014` | Hata, `112'yi Ara` tonal düğme zemini (≥ 5.3:1) |

## 2. Tipografi (Sistem Sans / Roboto + Telemetri Monospace — SF Pro KULLANILMAZ)
- `largeTitle`: `32sp` Bold (`-0.6sp` letter spacing — `Çevremde`, sihirbaz başlıkları)
- `mainTitle`: `28sp` Bold (`-0.5sp` letter spacing — `YARDIM İSTE`)
- `statusTitle`: `26sp` Bold (`-0.4sp` letter spacing — `Çağrınız yayında`, `Çağrıyı takip et`, `Yaklaşıyorsunuz` / `Uzaklaşıyorsunuz`)
- `subtitle`: `18sp` SemiBold
- `body`: `17sp` Normal
- `secondary`: `15sp` Normal (yardımcı satırlar, uyarı kartları)
- `note`: `13sp` Normal (**yalnızca** `Ayrıntılar` ve alt sekme rozeti içinde)
- `telemetryLabel`: `13sp` Monospace Bold (`1sp` letter spacing — `01 / 04` adım sayacı)
- `%200` yazı boyutuna kadar kırpmasız ölçeklenir.

## 3. Özgün Enstrüman Bileşenleri, İllüstrasyonlar, Şekil ve Hareket
- **`CanBagiBrandMark`:** Sinyal yayları + yaşam noktası taşıyan özgün vektör/Canvas amblemi.
- **`TacticalBeaconTrigger` (Hazır SOS):** Geniş radyal ortam ışığı, 36 hassas kadran çentikli bezel, 3 duraklı kırmızı gradyanlı kubbe + üst kavisli cam parlaklığı (`specular arc`) + basışta `%96` (`100 ms`) ölçeklenme.
- **Fiziksel Tuş Takımı (`1 / 2 / 3 / 4+`):** `56dp` yüksekliğinde 4 ayrı `keyCap` (`14dp`) tuş; seçili tuş yüksek kontrastlı `textPrimary` zeminli.
- **`ActiveBroadcastRadar` (Aktif SOS):** 24 çentikli tıklanamaz canlı yayın radarı (`160dp` / `<700dp` ekranda `120dp`) + `2 sn` nabız halkası (`reduceMotion=true` iken kapalı).
- **`SonarSignalVisualizer` ("Ara / Çağrıyı takip et"):** **Ok içermez (yön oku yanıltmasını önlemek için kaldırılmıştır).** Radyal durum ışığı, 3 eş merkezli sonar halkası, 36 kadran çentiği, dairesel sinyal yayı (`NO_SIGNAL` = boş iz, `WEAK` = 120°, `MEDIUM` = 240°, `STRONG` = 330°) ve merkezde sinyal çubukları + sinyal bandı; kadran altında yüksek kontrastlı **`"Yaklaşıyorsunuz"` / `"Uzaklaşıyorsunuz"` / `"Aynı"` / `"Ölçülüyor"` / `"Sinyal yok"`** telemetri bandı.
- **`MiniScanningRadar` ("Çevremde"):** Özet kartının sağında `56dp` boyutunda 3 halkalı canlı tarama radarı.
- **Ayrık Heykelsi Sinyal Kartları & Sol Şerit:** "Çevremde" çağrı listesi birbirinden ayrık kenarlıklı kartlardan oluşur; durum satırları, sihirbaz maddeleri ve çağrı kartlarında `4dp` dikey durum vurgu şeridi bulunur.
- **Kurulum Sihirbazı Kahraman Görselleri:** 4 adım için özel minimalist 3D endüstriyel ürün illüstrasyonları (`illus_wizard_beacon`, `illus_wizard_privacy`, `illus_wizard_permissions`, `illus_wizard_battery`; yazısız).
- **Yüzen Obsidiyen Dock (`CanBagiBottomNavBar`):** `16dp` yatay boşluklu, `28dp` yuvarlatılmış yüzen enstrüman dock'u (`Yardım İste` / `Çevremde`), yeni çağrıda kırmızı rozet (`1–9` / `9+`); aktif çağrıda gizlenir.
- **Düğmeler & Bottom Sheet:** Ana eylem düğmeleri `actionRounded` (`16dp`), dokunma alanı `≥ 56dp`, `"112'yi Ara"` tüm ekranlarda tonal kırmızı; bottom sheet üstte `24dp` köşe ve `36×5dp` tutamaç (`grabber`).

## 4. Hukuki / Güvenlik Metni Notu
- `"Çevremde"` sekmesindeki kalıcı bilgi kartı (`"Yapı tehlikeli olabilir. Önce 112'yi arayın ve yerinizi bildirin."`) **METİN: güvenlik/hukuki görüş bekliyor** olarak işaretlenmiştir.
