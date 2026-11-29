# CanBağı — Kullanıcı Arayüzü Tasarım Sistemi (`DESIGN_SYSTEM`)

**Tarih:** 2026-11-29 · **Faz:** 9.3 · **Dil:** Yalnızca Türkçe (`strings.xml`, i18n altyapısı korunur) · **Kaynak Token Dosyası:** `android/app/src/main/java/com/canbagi/app/ui/theme/CanBagiDesignSystem.kt`

> Tüm ekranlar **yalnızca** `CanBagiTokens` sabitlerinden beslenir; ekran dosyalarında sabit renk (`Color(0x...)`) veya keyfi boyut/köşe değeri yasaktır.

## 1. Tasarım İlkeleri
1. Panik anında ekranda **TEK ana şey** bulunur.
2. Ana işlem asla gizli veya küçük değildir.
3. Teknik bilgi varsayılan olarak **GİZLİDİR** (*"Ayrıntılar"* açılır bölüm).
4. Renk tek başına anlam taşımaz: her durumda **simge + kısa metin** vardır.
5. Güvenli eylem varsayılan ve görsel olarak baskındır (yanlışlıkla durdurma engellenir).
6. Ana ekran başlık/durum cümleleri **en çok 8 kelime**, tüm metinler **≤ 120 karakter**.
7. Süsleme yoktur; yalnızca işe yarayan hareket (**SOS aktifken 2 sn nabız halkası**).
8. Eller titrerken kullanılabilir: tüm tıklanabilirler **≥ 56dp**.
9. Pil dostu: **SOS aktifken koyu tema (`#000000`)**.

## 2. Renk Token'ları (WCAG AA ≥ 4.5:1; Büyük Metin ≥ 3.0:1)
| Token | Açık Tema (Hazır / Gönüllü / Sihirbaz) | Koyu Tema (SOS Aktif / Sistem Koyu) |
|---|---|---|
| `background` | `#FFFFFF` | `#000000` |
| `surface` | `#F5F5F5` | `#121212` |
| `textPrimary` | `#111111` | `#FFFFFF` |
| `textSecondary` | `#4A4A4A` | `#C7C7C7` |
| `primaryAction` / `onPrimaryAction` | `#C62828` / `#FFFFFF` | `#EF5350` / `#000000` |
| `success` / `successContainer` | `#1B5E20` / `#E8F5E9` | `#81C784` / `#121212` |
| `warning` / `warningContainer` | `#8A4B00` / `#FFF3E0` | `#FFB74D` / `#121212` |
| `error` / `errorContainer` | `#B71C1C` / `#FDECEA` | `#EF9A9A` / `#121212` |
| `info` / `infoContainer` | `#0D47A1` / `#E3F2FD` | `#90CAF9` / `#121212` |

## 3. Tipografi (Sistem Sans / Roboto, Satır Aralığı 1.35)
| Stil | Boyut | Ağırlık | Kullanım |
|---|---|---|---|
| `mainTitle` | `32sp` | Kalın (`Bold`) | Ana SOS başlığı (`YARDIM İSTE`) |
| `statusTitle` | `28sp` | Kalın (`Bold`) | Durum / sihirbaz başlıkları (`Çağrınız yayında`) |
| `buttonLabel` | `22sp` | Kalın (`Bold`) | Ana/ikincil düğme etiketleri |
| `body` | `20sp` (asla `< 18sp`) | Normal / Orta | Ana ekran metinleri |
| `secondary` | `16sp` | Normal | Yalnızca *Ayrıntılar* ve 112 alt bilgisi |

Sistem yazı boyutu **%200**'e kadar büyür; hiçbir metin kırpılmaz, sığmayan ekranlar dikey kayar.

## 4. Boşluk, Şekil, Dokunma Alanı, Simge ve Hareket
- **Izgara:** `8dp` · **Ekran kenar boşluğu:** `20dp` · **Bileşen arası:** `16dp` · **Ana işlemler arası:** `24dp`
- **Köşe yarıçapı:** Kartlar `24dp`, düğmeler tam yuvarlak (`CircleShape` / `50%`). **Gölge YOK (`0dp`, düz tasarım).**
- **Dokunma alanları:** Tüm tıklanabilirler `≥ 56dp`; ana SOS dairesi `240dp` (kısa ekranda `< 700dp` → `200dp`); aktif durum dairesi `160dp` (tıklanamaz); ikincil düğmeler tam genişlik `64dp`; onay sayfası düğmeleri `72dp`; kişi seçici daireleri `64dp`; alt gezinme çubuğu `64dp`.
- **Simgeler:** Yalnızca 10 Material vektör simgesi (`CheckCircle`, `Warning`, `Error`, `LocationOn`, `LocationOff`, `Battery`, `Bluetooth`, `Call`, `Wifi`/`WifiOff`, `Info`, `Close`, `Settings`). Resim/illüstrasyon dosyası YOKTUR.
- **Hareket & Haptik:** Yalnızca SOS aktifken 2 sn döngülü nabız halkası (`0.15–0.35` opaklık); sistem *"animasyonları kaldır"* (`reduceMotion`) açıksa hareket yoktur. Haptik: SOS başlangıcında ve durdurma onayında tek kısa titreşim.
- **Erişilebilirlik:** Her öğede `contentDescription`, durum değişimlerinde `liveRegion = LiveRegionMode.Polite`, görsel sırayla eşleşen odak sırası, sıfır dokunma alanı çakışması.
