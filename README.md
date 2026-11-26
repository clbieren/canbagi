# CanBağı

İnternet ve hücresel şebeke çöktüğünde, afetzede cihazının kısa bir SOS sinyalini BLE (Bluetooth Low Energy) ile yayınlamasını, gönüllü cihazların bunu yakalayıp cihazda saklamasını (store-and-forward) ve internet bulduğunda yetkili sunucuya iletmesini hedefleyen **tamamlayıcı "B planı"** katmanı.

> **Önemli İlke:** CanBağı; 112, AFAD Acil veya BiP'in yerine geçmez, onları tamamlar. Gerçek cihazda ölçülmemiş hiçbir menzil, enkaz içi erişim veya kurum entegrasyonu iddiası yapılmaz.

## Depo Yapısı (Monorepo)

- `/android` — Yerel Android uygulaması (Kotlin, Jetpack Compose; Faz 0: CanBağı Spike)
- `/server` — Sunucu API + PostgreSQL/PostGIS + Redis (Faz 3)
- `/panel` — Yetkili web paneli (React + TypeScript + MapLibre GL, Faz 4)
- `/docs` — Mimari kararlar ([DECISIONS.md](docs/DECISIONS.md)), risk kaydı ([RISKS.md](docs/RISKS.md)), Faz 0 ölçüm raporları ([phase0/](docs/phase0/))
- `/tools` — Yardımcı betikler ve test araçları

## Mevcut Durum

- **Aktif Faz:** Faz 0 — Cihaz ve Fizibilite Spike'ı (`CanBağı Spike`)
- **Durum:** Modül 1 kodlandı; ortam kurulumu (Android Studio / JDK / SDK) sonrası derleme ve gerçek cihaz testleri yapılacak.
