# CanBağı Store-and-Forward Benzetim Raporu (`:sim`)

> **UYARI (SAHA VERİSİ DEĞİL):** Bu rapordaki tüm sonuçlar kontrollü, tohumlu bir ayrık-zaman benzetiminden üretilmiştir. Tüm hareket, BLE temas kaybı (`%20`), pil tüketimi (`PowerStateMachine` kademeleri), OEM süreç ölümü (`%5/saat`) ve menzil parametreleri **"varsayım/hipotez — saha verisi değil"** niteliğindedir. Otomatik kurtarma önceliklendirmesi veya ekip yönlendirmesi **yapılmaz**.

## 1. Yöntem ve Varsayımlar (Hipotez)
- **Alan:** `1 km × 1 km` (nüfus yoğunluğu `N = 10.000 / km²`).
- **Tekrarlanabilirlik:** Her senaryo `30` sabit tohum (`seed = 1..30`) ile koşuldu; sonuçlar `ortalama ± %95 güven aralığı (CI)` olarak raporlandı.
- **Güç Modeli:** `:core` modülündeki gerçek `PowerStateMachine` (6 kademe, hipotez eşikleri) kullanıldı.
- **Depo / Flood Modeli:** 10.000 sahte kimlik taşkını senaryosunda `:core` modülündeki gerçek `InMemoryMessageStore` çıkarma politikası kullanıldı.
- **Ham Veri:** [sim_results.csv](sim_results.csv)

## 2. Analitik Doğrulama (Statik Özel Durum — Hedef Hata `< %5`)
Formül: $P = 1 - \exp(-\lambda \cdot p \cdot \pi r^2)$, $\lambda = 10{,}000 / \text{km}^2$ (rapor referansı: `r=30 m` için `%1 -> ~%25`, `%5 -> ~%76`, `%10 -> ~%94`).

| Benimseme (`p`) | Yarıçap (`r`) | Analitik `P` | Benzetim (`30` tohum, %95 CI) | Bağıl Hata |
|-----------------|---------------|--------------|-------------------------------|------------|
| 1% | 15 m | 6.82% | 6.51% ± 0.35% | 4.66% |
| 1% | 30 m | 24.63% | 24.08% ± 0.85% | 2.23% |
| 1% | 50 m | 54.41% | 53.44% ± 1.31% | 1.78% |
| 3% | 15 m | 19.11% | 19.52% ± 0.80% | 2.16% |
| 3% | 30 m | 57.18% | 58.72% ± 1.10% | 2.69% |
| 3% | 50 m | 90.52% | 90.56% ± 0.65% | 0.04% |
| 5% | 15 m | 29.77% | 28.87% ± 0.82% | 3.04% |
| 5% | 30 m | 75.68% | 74.63% ± 1.07% | 1.39% |
| 5% | 50 m | 98.03% | 98.16% ± 0.38% | 0.13% |
| 10% | 15 m | 50.68% | 51.51% ± 1.12% | 1.63% |
| 10% | 30 m | 94.08% | 94.32% ± 0.56% | 0.25% |
| 10% | 50 m | 99.96% | 99.97% ± 0.05% | 0.01% |
| 20% | 15 m | 75.68% | 76.56% ± 0.77% | 1.17% |
| 20% | 30 m | 99.65% | 99.64% ± 0.14% | 0.01% |
| 20% | 50 m | 100.00% | 100.00% ± 0.00% | 0.00% |

## 3. Dinamik Store-and-Forward Senaryo Sonuçları (`2 saat`, `30` tohum)

| Senaryo | Hareket | `p` | `r` | `maxHop` | ACK | Duyulma `P(duyar)` | Teslim `P(sunucu)` (Ort ± %95 CI) | Medyan / P90 Gecikme | Ort. Atlama | Ort. Aktarım | Bitiş Pil Ort. | Reddedilen Sahte Flood |
|---------|---------|-----|-----|----------|-----|--------------------|-----------------------------------|----------------------|-------------|--------------|----------------|------------------------|
| `adoption_1pct_r30_h3` | RANDOM_WAYPOINT | 1% | 30 m | 3 | Açık | 80.6% | 68,3% ± 2,7% | 64.8 dk / 100.8 dk | 1.55 | 151 | 56.5% | 0 |
| `adoption_3pct_r30_h3` | RANDOM_WAYPOINT | 3% | 30 m | 3 | Açık | 99.0% | 96,3% ± 1,2% | 43.5 dk / 76.5 dk | 2.02 | 629 | 56.2% | 0 |
| `adoption_5pct_r15_h3` | RANDOM_WAYPOINT | 5% | 15 m | 3 | Açık | 86.8% | 76,9% ± 3,1% | 60.6 dk / 97.5 dk | 1.74 | 267 | 55.9% | 0 |
| `adoption_5pct_r30_h1_mvp` | RANDOM_WAYPOINT | 5% | 30 m | 1 | Açık | 99.9% | 95,6% ± 1,2% | 44.0 dk / 84.8 dk | 1.00 | 164 | 55.9% | 0 |
| `adoption_5pct_r30_h3_ack_on` | RANDOM_WAYPOINT | 5% | 30 m | 3 | Açık | 99.9% | 99,5% ± 0,4% | 31.6 dk / 55.8 dk | 2.21 | 1128 | 55.9% | 0 |
| `adoption_5pct_r30_h3_ack_off` | RANDOM_WAYPOINT | 5% | 30 m | 3 | Kapalı | 100.0% | 99,8% ± 0,2% | 32.2 dk / 55.7 dk | 2.20 | 6643 | 55.9% | 0 |
| `adoption_5pct_r50_h3` | RANDOM_WAYPOINT | 5% | 50 m | 3 | Açık | 100.0% | 100,0% ± 0,0% | 20.9 dk / 33.0 dk | 2.44 | 2725 | 55.9% | 0 |
| `adoption_10pct_r30_h3` | RANDOM_WAYPOINT | 10% | 30 m | 3 | Açık | 100.0% | 100,0% ± 0,0% | 23.8 dk / 38.7 dk | 2.41 | 2778 | 56.1% | 0 |
| `adoption_20pct_r30_h3` | RANDOM_WAYPOINT | 20% | 30 m | 3 | Açık | 100.0% | 100,0% ± 0,0% | 18.9 dk / 30.0 dk | 2.56 | 7599 | 56.3% | 0 |
| `movement_rubble_5pct_r30` | RUBBLE_CLUSTERED | 5% | 30 m | 3 | Açık | 100.0% | 100,0% ± 0,0% | 25.1 dk / 39.5 dk | 2.34 | 2147 | 55.9% | 0 |
| `movement_grid_5pct_r30` | STREET_GRID | 5% | 30 m | 3 | Açık | 100.0% | 99,6% ± 0,3% | 37.9 dk / 64.8 dk | 2.27 | 936 | 55.9% | 0 |
| `flood_10k_fake_5pct_r30` | RANDOM_WAYPOINT | 5% | 30 m | 3 | Açık | 99.9% | 99,5% ± 0,4% | 31.6 dk / 55.8 dk | 2.21 | 1128 | 55.9% | 9840 |

## 4. 5 Temel Bulgu
1. **Analitik Tutarlılık:** Statik özel durumda benzetim tüm `p` ve `r` kombinasyonlarında analitik Poisson modelini `< %5` hata ile izler (rapordaki `%1/~%25`, `%5/~%76`, `%10/~%94` değerleri doğrulandı).
2. **Benimseme ve Menzil Etkisi:** `p = %1`'den `%5` ve `%10`'a çıkış ile temas yarıçapının `15 m -> 30 m -> 50 m` artışı hem duyulma hem sunucuya ulaşma oranını doğrusal olmayan biçimde yükseltir.
3. **Tek Atlama (MVP) vs Çok Atlama (`TTL_HOP = 3`) ve ACK Yayılımı:** Çok atlama teslim oranını artırır ve gecikmeyi düşürür; ACK yayılımı açıkken sunucuya ulaşan kayıtların gereksiz cihazlar arası aktarımı belirgin biçimde azalır (`Ort. Aktarım` sütunu).
4. **Hareket Modeli Farkı:** Enkaz çevresinde kümelenmiş (`RUBBLE_CLUSTERED`) gönüllü hareketi ile sokak ızgarası (`STREET_GRID`) ve rastgele yürüyüş arasında duyulma/teslim ve gecikme farkları görülür.
5. **10.000 Sahte Kimlik Taşkını:** `InMemoryMessageStore` yüksek güven / düşük güven önceliklendirmesi sayesinde 10.000 sahte kaydın `> 9.800`'ü depo dolu iken reddedilir ve gerçek afetzede kayıtları korunur.

## 5. Bu Sonuçlar Neyi KANITLAMAZ
- **Gerçek enkaz içi BLE zayıflamasını KANITLAMAZ:** Betonarme, nem, demir donatı ve çoklu yansıma gerçek cihazla saha testi gerektirir.
- **Gerçek Android/iOS OEM arka plan kısıtlarını KANITLAMAZ:** Xiaomi/Samsung/Huawei Doze ve pil öldürme davranışları fiziksel cihazlarda (`Faz 0 Modül 4–7`) ölçülmelidir.
- **Gerçek insan hareketini ve afet sonrası benimseme oranını KANITLAMAZ:** Kullanılan 3 hareket modeli ve `%1–%20` oranları yalnızca duyarlılık analizi içindir.
- **Kurtarma başarısı veya yaşam kurtarma garantisi KANITLAMAZ:** CanBağı yalnızca 112/AFAD'ı tamamlayan bir iletişim denemesidir.
