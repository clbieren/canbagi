# Dürüst Denetim Notu — Faz 4 & Faz 4.1 Yetkili Web Paneli (`/panel`)

- **Durum:** DERLENDİ (`tsc -b && vite build`), LINT TEMİZ, 7/7 VITEST + AXE-CORE (0 İHLAL), 7/7 PLAYWRIGHT E2E (İZOLASYONLU SUNUCU + WEBGL PİKSEL DOĞRULAMASI) GEÇTİ.
- **Kapsam Sınırı:** Otomatik önceliklendirme veya ekip yönlendirme kararı **YOKTUR**. Panel yalnızca karar destek görünümüdür (`"Konum yaklaşık; doğrulama saha ekibine aittir."`). Harita karoları geliştirme ortamında OpenStreetMap'ten alınır; üretimde yerel karo sunucusu önerilir.

## 1. Kapsam ve Tasarım Uyum Tablosu (E1–E7 + A2–A3)

| Madde | Durum | Kanıt |
|-------|-------|-------|
| **E1 Harita Yerleşimi** | uyumlu | `styles.css` (`height: 60vh; min-height: 480px`), harita üstündeki radyo bindirmesi kaldırıldı, kapalı `<details data-testid="map-alt-list">` harita altına alındı; yükleniyor iskeleti ve karo bloklama uyarısı Playwright ile kanıtlandı |
| **E2 Doğruluk Dairesi** | uyumlu (WebGL piksel + gözle doğrulandı) | `IncidentMap.tsx` (`preserveDrawingBuffer: true`, `ScaleControl`, gösterge `"◯ Daire = bildirilen doğruluk yarıçapı"`); `screenshots.spec.ts` `WEBGL_CIRCLE_CHECK: {"hasCanvas":true,"bluePixels":1238}` ve `docs/screens/02-map-closeup-light.png` |
| **E3 Boş Olay Hatası** | uyumlu | Öksüz tombstone olay oluşturmaz; kök neden (1) `IncidentClustering.kt` hatası + (2) önceki Windows `server.bat` süreç sızıntısı giderildi |
| **E4 Pil Tutarsızlığı** | uyumlu | Özet pil = üyelerin bilinen pil değerlerinin en düşüğü (`%18` = `min(%45, %61, %18)`), hiç bilinmiyorsa `"Bilinmiyor"` |
| **E5 Temiz Demo Seed** | uyumlu | `tools/seed/seed_synthetic.py` 20/20 imzalı kabul; 6 açık + 2 kapalı + 1 doğrulanmamış sinyal; test XSS/sınır artığı yok |
| **E6 Açık / Kapatılanlar Ayrımı** | uyumlu | Varsayılan `Açık Olaylar (6)`, kapalılar `Kapatılanlar (2)` sekmesinde; kartlarda tekrarlayan `"Konum yaklaşık"` kaldırıldı |
| **E7 Ekran Görüntüleri** | uyumlu | 8 temiz `1440x900` PNG (`01-main-high-{light,dark}`, `02-map-closeup-light`, `03-detail-reasons-{light,dark}`, `04-unverified-light`, `05-audit-light`, `06-sse-disconnected-light`) |
| **A2 İzole Playwright + CSP/XSS/SSE** | uyumlu | `screenshots.spec.ts` (1/1) ve `panel.spec.ts` (6/6) ayrı sıfır sunucu örneklerinde geçti |
| **A3 Vitest Kapsamı + P5..P10 Mutasyonları** | uyumlu | `IncidentDetailPanel` %91.85, `StatusUpdateModal` %100, `TrustBadge` %100, `panelLogic` %100 satır / %85.71 dal; `P5..P10` 6/6 yakalandı (`EXIT=1`) |

## 2. Güvenlik ve Erişilebilirlik Kontrolleri
- **Auth/Token:** `localStorage` ve `sessionStorage`'da JWT/oturum belirteci **bulunmaz** (Playwright ile kanıtlandı); tüm kimlik doğrulama `HttpOnly` çerez + `X-CSRF-Token` ile yapılır.
- **XSS:** Durum güncelleme notuna enjekte edilen `<script>` / `<img onerror>` React DOM kaçışıyla düz metin olarak işlenir (`window.__xssTriggered` tetiklenmez).
- **Erişilebilirlik:** `vitest-axe` 0 ihlal; harita için klavyeyle erişilebilir alternatif liste (`<details>`) korunmuştur.
