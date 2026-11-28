# CanBağı Simülatör v2 Raporu — Gerçekçi Ayrık-Olay Tespit Modeli

> **UYARI (SAHA VERİSİ DEĞİL):** Tüm parametreler **"varsayım/hipotez — saha verisi değil"** niteliğindedir. Kötü sonuçlar olduğu gibi sunulmuştur. Otomatik kurtarma önceliklendirmesi/yönlendirmesi **yapılmaz**.

## 1. Yöntem ve Temel Senaryo
- Tespit modeli: [DETECTION_MODEL.md](DETECTION_MODEL.md) (`P(duyma) ≈ 1 - (1 - d·pr)^(T/Ta)`, ayrık yayın/tarama olayları).
- Tekrarlanabilirlik: **30 tohum (`seed = 1..30`)**, `ortalama ± %95 güven aralığı (CI)`, **24 saatlik** ufuk, afetzede pili bitmeden önce teslim.
- Temel senaryo (`base`): `p=%5, a=%50, d=0.15, r_eff=15 m, s=%50, OEM=%5/saat, afetzede pili=%20, internet=%10, hop=1 (pilot MVP)` -> **Duyulma:** `74,7% ± 5,2%`, **24s Teslim:** `68,3% ± 5,9%`.
- Ham CSV: [sim_v2_results.csv](sim_v2_results.csv)

## 2. ESKİ SONUÇLARI NE KADAR DÜZELTTİ? (`FINAL_REPORT_5` vs Simülatör v2)

| Model / Senaryo | Duyulma `P(duyar)` | 24s Teslim `P(teslim)` (Ort ± %95 CI) | Yorum |
|-----------------|--------------------|---------------------------------------|-------|
| **Eski v1 (`FINAL_REPORT_5`, `p=%5, r=30m, hop=3`)** | %99.9 | **%99.5 ± %0.4** | İyimser: `a=%100`, `s=%0`, ayrık yayın/tarama yok |
| **v2 Orta-Gerçekçi (`p=%5, r=30m, a=%50, d=0.15, s=%50, hop=3`)** | 100,0% ± 0,0% | **100,0% ± 0,0%** | Arka plan kaybı + görev döngüsü + durağanlık etkisi |
| **v2 Pilot Temel (`p=%5, r=15m, a=%50, d=0.15, s=%50, hop=1`)** | 74,7% ± 5,2% | **68,3% ± 5,9%** | Tek duvar/cep menzili + tek atlama |
| **v2 Ağır Enkaz + Düşük Arka Plan (`p=%5, r=8m, a=%20, d=0.05, OEM=%20/s, hop=1`)** | 2,0% ± 1,5% | **1,3% ± 1,2%** | Gerçekçi zor enkaz koşullarında sert düşüş |

## 3. Tek-Tek Duyarlılık Analizi (Tornado — Temel Senaryodan Sapma Sıralı)

| Değiştirilen Parametre | Duyulma `P(duyar)` | 24s Teslim `P(teslim)` | Temelden Fark | Medyan / P90 (saat) | Aktarım |
|------------------------|--------------------|------------------------|---------------|---------------------|---------|
| r_eff = 4 m (ağır enkaz) | 4,7% ± 2,8% | 4,7% ± 2,8% | **-63.7 puan** | 9.6 / 7.8 sa | 0 |
| r_eff = 8 m (enkaz sızıntısı) | 27,7% ± 4,3% | 24,7% ± 4,0% | **-43.7 puan** | 10.6 / 8.2 sa | 0 |
| OEM kill = %20/saat | 53,0% ± 6,6% | 35,0% ± 6,0% | **-33.3 puan** | 4.3 / 4.0 sa | 0 |
| a = %20 (yoğun OEM/izin kaybı) | 43,0% ± 5,7% | 35,3% ± 5,6% | **-33.0 puan** | 9.2 / 8.2 sa | 0 |
| r_eff = 50 m (açık alan) | 100,0% ± 0,0% | 100,0% ± 0,0% | **+31.7 puan** | 1.6 / 2.7 sa | 0 |
| r_eff = 30 m (cep/çanta) | 99,3% ± 0,9% | 98,7% ± 1,2% | **+30.3 puan** | 3.2 / 6.5 sa | 0 |
| s = %80 (yüksek durağanlık) | 48,3% ± 5,2% | 39,0% ± 4,9% | **-29.3 puan** | 8.0 / 8.7 sa | 0 |
| Afetzede pili = %10 | 49,0% ± 5,0% | 40,0% ± 5,9% | **-28.3 puan** | 6.1 / 6.4 sa | 0 |
| d = 0.05 (ekran kapalı düşük görev) | 50,3% ± 6,2% | 41,0% ± 6,0% | **-27.3 puan** | 8.6 / 7.8 sa | 0 |
| d = 0.50 (ekran açık yüksek görev) | 91,7% ± 3,3% | 89,7% ± 3,5% | **+21.3 puan** | 5.0 / 10.7 sa | 0 |
| Kurtarıcı kümelenmesi AÇIK | 93,7% ± 3,7% | 88,3% ± 4,5% | **+20.0 puan** | 6.0 / 11.5 sa | 0 |
| Afetzede pili = %40 | 91,0% ± 3,4% | 88,3% ± 3,4% | **+20.0 puan** | 4.9 / 10.3 sa | 0 |
| a = %80 (yüksek arka plan sağlığı) | 87,7% ± 3,1% | 83,3% ± 3,8% | **+15.0 puan** | 5.4 / 10.4 sa | 0 |
| İnternet = %0 (ağ geçidi insana ulaşım) | 77,3% ± 4,6% | 77,3% ± 4,6% | **+9.0 puan** | 3.3 / 7.3 sa | 0 |
| Eşzamanlı 100 afetzede (bütçe=8) | 75,6% ± 1,9% | 72,1% ± 2,2% | **+3.8 puan** | 5.0 / 13.6 sa | 76 |
| İnternet = %30 (dağınık) | 74,0% ± 5,4% | 71,7% ± 4,8% | **+3.3 puan** | 4.1 / 8.3 sa | 0 |
| Çok atlama (hop = 3, ACK kapalı) | 75,0% ± 4,8% | 71,3% ± 5,0% | **+3.0 puan** | 5.9 / 9.4 sa | 22 |
| Çok atlama (hop = 3, ACK açık) | 75,7% ± 4,6% | 71,0% ± 5,0% | **+2.7 puan** | 5.9 / 10.5 sa | 7 |
| 10.000 sahte flood (gerçekçi) | 74,7% ± 5,2% | 68,3% ± 5,9% | **+0.0 puan** | 6.8 / 11.2 sa | 0 |

## 4. İki Boyutlu Isı Tabloları (`24 saat Teslim, Ort ± %95 CI`)

### 4.1 Kurulum Oranı (`p`) × Etkin Menzil (`r_eff`)
| `p` \ `r_eff` | 4 m (Ağır Enkaz) | 8 m (Sızıntı) | 15 m (1 Duvar) | 30 m (Cep) | 50 m (Açık Alan) |
|---------------|------------------|---------------|----------------|------------|------------------|
| **1%** | 1,0% ± 1,1% | 4,7% ± 2,3% | 21,3% ± 3,8% | 65,3% ± 6,5% | 95,7% ± 2,2% |
| **3%** | 1,0% ± 1,1% | 12,7% ± 3,6% | 50,3% ± 6,1% | 96,0% ± 2,6% | 100,0% ± 0,0% |
| **5%** | 4,7% ± 2,8% | 24,7% ± 4,0% | 68,3% ± 5,9% | 98,7% ± 1,2% | 100,0% ± 0,0% |
| **10%** | 7,0% ± 3,3% | 36,7% ± 5,5% | 90,7% ± 3,6% | 100,0% ± 0,0% | 100,0% ± 0,0% |
| **20%** | 16,3% ± 4,9% | 57,7% ± 6,5% | 98,7% ± 1,2% | 100,0% ± 0,0% | 100,0% ± 0,0% |

### 4.2 Kurulum Oranı (`p`) × Tarama Görev Döngüsü (`d`)
| `p` \ `d` | `d=0.05` | `d=0.15` | `d=0.30` | `d=0.50` |
|-----------|----------|----------|----------|----------|
| **1%** | 11,3% ± 4,2% | 21,3% ± 3,8% | 27,0% ± 5,7% | 31,3% ± 4,9% |
| **3%** | 25,3% ± 5,9% | 50,3% ± 6,1% | 61,7% ± 4,9% | 68,3% ± 5,8% |
| **5%** | 41,0% ± 6,0% | 68,3% ± 5,9% | 78,3% ± 4,8% | 89,7% ± 3,5% |
| **10%** | 69,0% ± 5,2% | 90,7% ± 3,6% | 96,0% ± 1,8% | 98,3% ± 1,4% |
| **20%** | 87,7% ± 3,8% | 98,7% ± 1,2% | 99,7% ± 0,7% | 100,0% ± 0,0% |

### 4.3 Durağan İnsan Oranı (`s`) × Kurulum Oranı (`p`)
| `s` \ `p` | `p=%1` | `p=%3` | `p=%5` | `p=%10` | `p=%20` |
|-----------|--------|--------|--------|---------|---------|
| **0%** | 35,7% ± 4,9% | 73,7% ± 4,9% | 86,7% ± 3,7% | 98,7% ± 1,2% | 100,0% ± 0,0% |
| **50%** | 21,3% ± 3,8% | 50,3% ± 6,1% | 68,3% ± 5,9% | 90,7% ± 3,6% | 98,7% ± 1,2% |
| **80%** | 6,7% ± 3,3% | 24,7% ± 5,0% | 39,0% ± 4,9% | 59,7% ± 5,8% | 84,0% ± 4,4% |

## 5. Kırılma Analizi (`P(24 saatte teslim) < %50` Olan Kombinasyonlar)
- `p=1%, r_eff=4 m` -> **1,0% ± 1,1%** (duyulma: 1,0% ± 1,1%)
- `p=1%, r_eff=8 m` -> **4,7% ± 2,3%** (duyulma: 6,0% ± 2,4%)
- `p=1%, r_eff=15 m` -> **21,3% ± 3,8%** (duyulma: 25,7% ± 4,0%)
- `p=3%, r_eff=4 m` -> **1,0% ± 1,1%** (duyulma: 2,0% ± 1,5%)
- `p=3%, r_eff=8 m` -> **12,7% ± 3,6%** (duyulma: 15,0% ± 4,0%)
- `p=5%, r_eff=4 m` -> **4,7% ± 2,8%** (duyulma: 4,7% ± 2,8%)
- `p=5%, r_eff=8 m` -> **24,7% ± 4,0%** (duyulma: 27,7% ± 4,3%)
- `p=10%, r_eff=4 m` -> **7,0% ± 3,3%** (duyulma: 10,3% ± 4,3%)
- `p=10%, r_eff=8 m` -> **36,7% ± 5,5%** (duyulma: 43,7% ± 5,7%)
- `p=20%, r_eff=4 m` -> **16,3% ± 4,9%** (duyulma: 18,7% ± 5,8%)

## 6. Tasarım Kararını Doğrudan Etkileyen 4 Bulgu
1. **Etkin Menzil (`r_eff`) ve Arka Plan Sağlığı (`a`, OEM kill) En Baskın Darboğazdır:** Ağır enkaz (`4–8 m`) veya `%20/saat` OEM öldürme altında `%5` kurulumda bile teslim hızla kırılır; bu yüzden `Faz 0` fiziksel cihaz OEM/menzil ölçümü yazılım optimizasyonundan önce gelir.
2. **Ekran Kapalı Görev Döngüsü (`d=0.05`) Kritik Eşik Oluşturur:** Yürüyen bir gönüllünün `8–15 m` içinden geçiş süresi yalnızca `15–25 sn` iken `d=0.05` ve düşük pildeki `Ta=10–30 s` yayın aralığı çakışmayı kaçırır; `PowerStateMachine` düşük pil yayın aralıkları cihazda yeniden kalibre edilmelidir.
3. **Kurtarıcı Kümelenmesi (`rescuerClustering=true`) Tek Başına Büyük Fark Yaratır:** Düşük kurulumda (`%1–%3`) gönüllülerin enkaz çevresinde toplanması, rastgele yürüyüşe göre duyulma ve teslim oranını belirgin artırır; kurtarıcı/AFAD gönüllüsü modunun önceliklendirilmesi kritiktir.
4. **Çok Atlama (`hop=3`) ve ACK Yayılımı:** İnternet kapsaması düşük (`%10`) ve durağanlık yüksek (`%50–%80`) iken çok atlama teslimi artırır; ACK yayılımı açıkken gereksiz taşıyıcı aktarımları belirgin düşer.
