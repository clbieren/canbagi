# CanBağı — Tasarım Sistemi (Faz 10: Apple Tarzı Tasarım Dili)

**Tek Kaynak:** `android/app/src/main/java/com/canbagi/app/ui/theme/CanBagiDesignSystem.kt` (`CanBagiTokens`). Ekran dosyalarında sabit renk (`Color(0x...)`) veya sabit boyut (`.dp` / `.sp`) kullanımı yasaktır.

## 1. Renk Token'ları ve WCAG AA Doğrulaması
| Token | Açık Tema | Koyu Tema | Not |
|---|---|---|---|
| `background` | `#F2F2F7` | `#000000` | Aktif SOS pil dostu `#000000` |
| `surface` (kart) | `#FFFFFF` | `#1C1C1E` | Gölgesiz, 20dp köşe |
| `textPrimary` | `#000000` | `#FFFFFF` | Kontrast ≥ 18.8:1 |
| `textSecondary` | `#6C6C70` | `#AEAEB2` | Kontrast ≥ 4.69:1 |
| `outline` (ayırıcı) | `#C6C6C8` | `#38383A` | İnce `1dp` ayırıcı/kenarlık |
| `primaryAction` / `onPrimaryAction` | `#D70015` / `#FFFFFF` | `#FF453A` / `#000000` | Kontrast ≥ 5.38:1 |
| `info` / `infoContainer` | `#0040DD` / `#E8F0FE` | `#0A84FF` / `#1C1C1E` | Seçili sekme, odak, bilgi (≥ 4.66:1) |
| `success` / `successContainer` | `#1B7230`\* / `#E8F5E9` | `#30D158` / `#1C1C1E` | \*AA düzeltmesi: bkz. aşağıda |
| `warning` / `warningContainer` | `#C93400` / `#FFF1E6` | `#FF9F0A` / `#1C1C1E` | Kontrast ≥ 4.73:1 |
| `error` / `errorContainer` | `#D70015` / `#FDECEA` | `#FF453A` / `#1C1C1E` | Kontrast ≥ 4.71:1 |

> **WCAG AA Otomatik Test Düzeltmesi (`DesignSystemContrastTest`):** Başlangıçta önerilen açık tema yeşil `#248A3D`, `#E8F5E9` üzerinde `3.91:1` ve `#F2F2F7` üzerinde `3.94:1` vererek WCAG AA (`≥ 4.5:1`) sınırının altında kaldı. Test belirleyici olduğu için aynı tondaki en yakın AA karşılığı **`#1B7230`** (`#E8F5E9` üzerinde `5.21:1`, `#F2F2F7` üzerinde `5.25:1`, `#FFFFFF` üzerinde `5.86:1`) seçildi.

## 2. Tipografi (Sistem Sans / Roboto — SF Pro KULLANILMAZ)
- `largeTitle`: `34sp` Bold (`Çevremde`, sihirbaz başlıkları)
- `statusTitle`: `28sp` Bold (`Çağrınız yayında`, `Çağrıyı takip et`)
- `subtitle`: `20sp` SemiBold
- `body`: `20sp` Normal (panik ekranlarında en az `20sp`)
- `secondary`: `17sp` Normal (yardımcı satırlar, uyarı kartları)
- `note`: `14sp` Normal (**yalnızca** `Ayrıntılar` açılır bölümü içinde)
- `%200` yazı boyutuna kadar kırpmasız ölçeklenir.

## 3. Şekil, Boyut, Simge ve Hareket
- **Kartlar:** `20dp` köşe, gölgesiz, gruplanmış liste (`inset grouped`: kart içinde `1dp` `outline` ayırıcı).
- **Düğmeler:** Kapsül (`CircleShape`), dokunma alanı `≥ 56dp`, ana düğmeler `64dp`.
- **Segmentli seçici:** `1 / 2 / 3 / 4+`, tam genişlik, `56dp` yükseklik.
- **Bottom sheet:** Üstte `36×5dp` tutamaç çubuğu (`grabber`).
- **Simgeler:** Material Symbols Rounded (`24dp` vektör; resim/illüstrasyon yok).
- **Hareket & Haptik:** Basış ölçeği `%96` (`100 ms`), `reduceMotion=true` iken tüm hareket ve nabız kapalı; yumuşak titreşim (`TextHandleMove`), Ara ekranında saniyede en fazla 3 darbe.
- **Alt gezinme:** 2 sekme (`Yardım İste`, `Çevremde`), seçili mavi (`info`), zemin `surface` `%94` opak (BLUR YOK), yeni çağrıda kırmızı rozet (`1–9` / `9+`, sekme açılınca sıfırlanır); aktif çağrıda gizlenir.

## 4. Hukuki / Güvenlik Metni Notu
- `"Çevremde"` sekmesindeki kalıcı bilgi kartı (`"Yapı tehlikeli olabilir. Önce 112'yi arayın ve yerinizi bildirin."`) **METİN: güvenlik/hukuki görüş bekliyor** olarak işaretlenmiştir.
