# CanBağı Simülatör v2 — Gerçekçi Ayrık-Olay BLE Tespit Modeli (`DETECTION_MODEL`)

> **UYARI (SAHA VERİSİ DEĞİL):** Bu belgedeki tüm radyo, görev döngüsü, OEM süreç ölümü ve hareket parametreleri **"varsayım/hipotez — saha verisi değil"** niteliğindedir. Gerçek enkaz radyo fiziği ve OEM arka plan kısıtları fiziksel cihazlarda (`Faz 0 Modül 2–7`) ölçülmelidir.

---

## 1. Neden Simülatör v1 İyimserdi?

`FINAL_REPORT_5.md` içindeki v1 benzetimi iki cihaz menzil (`r`) içine girdiğinde tek adımda `scanDutyCyclePercent` olasılığıyla teması kabul ediyordu. Gerçek BLE yayın-tarama çakışması bu kadar basit değildir:
- Afetzede cihazı sürekli yayın yapmaz; `PowerStateMachine` pil kademesine göre aralıklarla ($T_a \in \{1, 2, 5, 10, 20, 30\}\text{ s}$) kısa paketler gönderir (küçük rastgele jitter $\pm 10\%$).
- Gönüllü cihazı sürekli taramaz; tarama aralığı $T_s$ içinde yalnızca $T_w$ uzunluğunda tarama penceresi açar ($d = T_w / T_s$). Ekran kapalı Android taramasında donanım/OEM filtreli tarama penceresi çok daha düşüktür ($d_{\text{bg}} \ll d_{\text{fg}}$).
- Gönüllü uygulaması kurulu olsa bile arka planda öldürülmüş, izni eksik veya ekran kapalı filtre sorunu yaşıyor olabilir (etkin olma oranı $a \in \{20\%, 50\%, 80\%\}$).
- Afet sonrası insanların büyük bölümü durağandır ($s \in \{0\%, 50\%, 80\%\}$), etkin menzil enkazda hızla düşer ($r_{\text{eff}} \in \{50, 30, 15, 8, 4\}\text{ m}$) ve afetzedenin pili bitince yayın tamamen durur.

---

## 2. Ayrık-Olay Yayın–Tarama Çakışma Modeli

İki cihaz $T$ saniye boyunca $r_{\text{eff}}$ menzili içinde kaldığında:

1. **Afetzede Yayın Olayları:**
   - Başlangıç fazı $t_0 \sim \text{Uniform}(0, T_a)$.
   - $k$-ıncı yayın zamanı: $t_k = t_{k-1} + T_a \cdot (1 + \epsilon_k)$, $\epsilon_k \sim \text{Uniform}(-0.10, +0.10)$, $t_k \le T$.
   - $T_a$, afetzedenin mevcut pil yüzdesine göre `:core` `PowerStateMachine` kademelerinden alınır (`1, 2, 5, 10, 20, 30 s`).

2. **Gönüllü Tarama Pencereleri:**
   - Tarama aralığı $T_s$ (ör. `10 s`), pencere $T_w = d \cdot T_s$, rastgele başlangıç fazı $\phi \sim \text{Uniform}(0, T_s)$.
   - Bir yayın anı $t_k$, $((t_k + \phi) \bmod T_s) < T_w$ koşulunu sağlıyorsa tarama penceresine denk gelir.

3. **Paket Alım Olasılığı ($p_r$):**
   - Tarama penceresine denk gelen bir yayın, radyo kaybı ve çarpışma sonrası $p_r = 1 - p_{\text{loss}}$ olasılığıyla başarıyla çözülür.
   - $T$ süresi içinde en az bir yayın pencereye denk gelip başarıyla alınırsa temas **duyuldu** kabul edilir.

---

## 3. Analitik / Yarı-Analitik Doğrulama Denklemi

Bağımsız faz varsayımı altında her bir yayının duyulma olasılığı $q = d \cdot p_r$ ve $T$ süresindeki beklenen yayın sayısı $K = T / T_a$ olduğundan, duyulma olasılığı analitik olarak yaklaşık:

$$P(\text{duyma} \mid T, T_a, d, p_r) \approx 1 - (1 - d \cdot p_r)^{T / T_a}$$

Simülatör v2 birim testleri (`SimV2Test`), ayrık-olay benzetimini bu analitik denklemle çeşitli $(T, T_a, d, p_r)$ kombinasyonlarında karşılaştırır ve bağıl hatanın **`< %5`** olduğunu doğrular. Ayrıca özel sınır durumunda ($d = 1, p_r = 1, T_a$ küçük, $T$ büyük, $a = 100\%$) v1 statik Poisson modeliyle ($P = 1 - \exp(-\lambda p \pi r^2)$) uyumu kanıtlar.

---

## 4. Ek Gerçekçilik Parametreleri (Tüm Değerler Hipotezdir)

| Parametre | Değer Aralığı (Config) | Açıklama |
|-----------|------------------------|----------|
| Kurulum oranı (`p`) | `{1, 3, 5, 10, 20}%` | Nüfus içinde uygulamayı kurmuş oran |
| Uygulama etkin olma (`a`) | `{20, 50, 80}%` | Kurulu cihazlarda arka plan/izin/filtre sağlamlık oranı |
| Görev döngüsü (`d`) | `{0.05, 0.15, 0.30, 0.50}` | Ekran kapalı/açık tarama penceresi oranı $T_w / T_s$ |
| Etkin menzil (`r_eff`) | `{50, 30, 15, 8, 4}` m | Açık alan / cep / tek duvar / enkaz sızıntı / ağır enkaz |
| Durağan insan oranı (`s`) | `{0, 50, 80}%` | Hareketsiz kalan gönüllü oranı |
| OEM süreç öldürme | `{0, 5, 20}%/saat` | Saatlik arka plan hizmeti ölüm olasılığı |
| Afetzede başlangıç pili | `{40, 20, 10}%` | `PowerStateMachine` ile tükenir; pil bitince yayın durur |
| Zaman ufku | `24 saat` | Teslim olasılığı "afetzede pili bitmeden önce" ölçülür |
| İnternet kapsaması | `{0, 10, 30}%` | Kenar vs dağınık; `0%` durumunda "ağ geçidi insana ulaşana kadar" |
| Eşzamanlı afetzede | `{1, 10, 100}` | Temas başı aktarım bütçesi (`maxRecordsPerContact`) etkisi |
| Sahte flood | `10.000` sahte ID | Gerçekçi koşullar altında `InMemoryMessageStore` etkisi |
