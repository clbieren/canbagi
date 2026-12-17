# Mimari Karar Kaydı (ADR) — CanBağı

Her önemli teknik karar burada kısa ADR formatında belgelenir.

---

## ADR-001: Proje Adı, Uygulama Kimliği ve Monorepo Yapısı
- **Durum:** Kabul edildi (Faz 0)
- **Karar:** Kullanıcıya görünen ad **CanBağı**, Android `applicationId` **`com.canbagi.app`**, klasör/kod/paket adları ASCII **`canbagi`** olacak. Faz 0 test uygulaması **"CanBağı Spike"** adını taşır. Tek depo (`/android`, `/server`, `/panel`, `/docs`, `/tools`) kullanılır.
- **Gerekçe:** Türkçe karakter kaynaklı derleme/araç sorunlarını önlemek ve istemci–sunucu–panel sözleşmelerini tek sürüm altında yönetmek.

## ADR-002: 112 Acil Arama Davranışı
- **Durum:** Kabul edildi (Faz 0)
- **Karar:** 112 kestirmesi yalnızca `Intent.ACTION_DIAL` ile telefon arayüzünü açar. `CALL_PHONE` izni ve `ACTION_CALL` kapsam dışıdır; uygulama hiçbir zaman otomatik arama başlatmaz. SOS anında BLE yayını 112 kestirmesinden bağımsız ve paralel başlar.
- **Gerekçe:** Yanlışlıkla otomatik 112 aramasını ve testlerde gerçek acil hat meşguliyetini önlemek; Android kısıtları ve paralel B planı ilkesiyle uyum.

## ADR-003: Faz 0 BLE Kütüphanesi Seçimi
- **Durum:** Kabul edildi (Faz 0) — Faz 2'de yeniden değerlendirilecek
- **Karar:** Faz 0 spike'ında doğrudan **yerel Android BLE API** (`android.bluetooth.le`, `BluetoothGatt`, `BluetoothGattServer`) kullanılır. Nordic Android-BLE-Library kullanımı Faz 2'de, Faz 0 cihaz matrisi ve GATT hata (133/status 8) ölçüm sonuçlarına göre karara bağlanır.
- **Gerekçe:** Cihaz/OEM ham davranışlarını, `onStartFailure` kodlarını, `Flags` ekleme davranışını ve GATT hata oranlarını araya soyutlama katmanı girmeden doğrudan gözlemlemek.

## ADR-004: Mini-Beacon Kısa Kimliği ve Sighting Eşleme Yaklaşımı (Faz 1 Taslak Notu)
- **Durum:** Taslak / Faz 1'de sözleşme ve birim testle kesinleşecek
- **Karar:** Mini-beacon içindeki 4 baytlık dönen kimlik `kisa_id = HMAC-SHA256(k_cihaz, message_id)[0..3]` olarak üretilir; dolayısıyla her SOS oturumunda değişir. Tam paket (Extended Adv veya GATT) çekilemeyen sighting kayıtları geçici olarak `(kisa_id, seq)` çiftiyle anahtarlanır. Sunucu tam paketteki `message_id`'yi aldığında aynı HMAC hesabıyla eşleştirme yapar. `seq` 1 bayt (mod-256) olduğu için başa dönme (wrap-around) durumu `age` alanıyla birlikte ele alınır.
- **Gerekçe:** Mini-beacon'ın 31 baytlık legacy sınırını aşmadan takip edilmeyi zorlaştırmak ve tam paketin alınamadığı kısa karşılaşmalarda sighting verisini kaybetmemek.

## ADR-005: Konum Hassasiyeti Politikası (`LOCATION_PRIVACY_MODE`)
- **Durum:** **KARAR BEKLİYOR** (Üretim varsayılanı KVKK değerlendirmesi sonrası kesinleşecek)
- **Karar:** Faz 1'de `LOCATION_PRIVACY_MODE` yapılandırma arayüzü iki modla hazırlanır: `PRECISE_PLAIN` ve `COARSE_PLAIN_PRECISE_SEALED`. Test/geliştirme sürümü varsayılanı `PRECISE_PLAIN` olur; üretim varsayılanı KVKK hukuk değerlendirmesinden sonra karara bağlanır.
- **Gerekçe:** Gönüllülerin açık koordinat görmesiyle doğabilecek gizlilik riski ile operasyonel fayda arasında politika değişikliğine açık bir mimari sağlamak.

## ADR-006: `BLUETOOTH_SCAN` ve `neverForLocation` Bayrağı
- **Durum:** Kabul edildi (Faz 0)
- **Karar:** Ana uygulamada `BLUETOOTH_SCAN` için `neverForLocation` bayrağı **kullanılmaz**. Faz 0 spike'ında iki derleme varyantı (`standard`: bayraksız, `nflTest`: `neverForLocation` bayraklı) ile gerçek cihazlarda manufacturer-data beacon'larının işletim sistemi tarafından süzülüp süzülmediği ölçülüp raporlanır.
- **Gerekçe:** Android 12+ cihazlarda `neverForLocation` bayrağının belirli beacon / manufacturer-data reklamlarını filtreleyebilmesi riskini doğrulamak ve konum temelli sighting akışıyla çelişmemek.

## ADR-007: Geçici Test Company ID Yapılandırması
- **Durum:** Kabul edildi (Faz 0)
- **Karar:** Bluetooth SIG resmi Company ID kaydı yapılana kadar geçici test Company ID değeri (`0xFFFF`) iş mantığına gömülmez; `BuildConfig` / `SpikeConfig` üzerinden yapılandırma sabiti olarak okunur.
- **Gerekçe:** Üretim öncesi tek noktadan değiştirilebilirlik ve test/üretim ayrımı.

## ADR-008: Gradle Sürüm Sapması (8.9 yerine 8.14) ve Araç Zinciri Sürümleri
- **Durum:** Kabul edildi (Düzeltme Turu 1)
- **Karar:** Android projesi **Gradle 8.14**, **AGP 8.7.3**, **Kotlin 2.0.21** ve **Jetpack Compose BOM 2024.12.01** sürümleriyle sabitlenmiştir. İlk planlanan Gradle 8.9 yerine 8.14 kullanımı bilinçli bir sapma olarak kayda geçirilmiştir.
- **Gerekçe:** Gradle 8.14, AGP 8.7.3 ve JDK 21 (Android Studio JBR 21.0.10) ile kararlı çalışmakta ve Gradle 8.x hattında geriye dönük uyumlu hata düzeltmeleri içermektedir. JDK 25 ile uyumsuz olduğundan geliştirici makinelerinde `JAVA_HOME` veya `~/.gradle/gradle.properties` üzerinden `jlink` içeren JDK 17/21 kullanılması zorunludur.

## ADR-009: Mini-Beacon Konum Çözünürlüğünün `1e-4°` (~11 m) Olarak Tutulması
- **Durum:** Kabul edildi (Protokol v1.1 — Düzeltme Turu 1)
- **Karar:** Mini-Beacon içindeki `lat`/`lon` alanları `1e-4°` (~11 m, 3 B signed int24 x 2 = 6 B) çözünürlükte tutulur. Bu, tasarım belgesindeki ~1.2–2.4 m hedefinden **bilinçli bir sapmadır**; ~1.1 cm (`1e-7°`) hassas koordinat Tam Paket (Extended Adv / GATT) içinde taşınır.
- **Gerekçe:**
  1. **31 B Legacy Advertising Bütçesi:** 3 B otomatik `Flags` + 4 B AD/CompanyID = 7 B çerçeve yükü sonrası kalan 24 B alanda `version_flags` (1 B), `people_battery` (1 B), `accuracy_log` (1 B), `kisa_id` (4 B), `seq` (1 B), `age_min` (2 B), `hmac_tag` (4 B) = 14 B sabit alan vardır. Kalan 10 B içinde 6 B (`int24 x 2`) kullanıldığında toplam 20 B yük (çerçeve ile 27 B ≤ 31 B, 4 B güvenlik payı) elde edilir.
  2. **Gizlilik:** Şifresiz yayınlanan Legacy Mini-Beacon'da ~11 m çözünürlük (ve `COARSE_PLAIN_PRECISE_SEALED` modunda `0.001°` ≈ 110 m kaba ızgara) sokak/bina içi tam nokta ifşasını azaltır.
- **Değerlendirilen Alternatifler:**
  - *int32 x 2 (`1e-7°`, 8 B):* Yük 22 B (çerçeve ile 29 B ≤ 31 B) olurdu; teknik olarak sığsa da 2 B pay daralır ve açık yayında gereksiz santimetre hassasiyeti ifşa edilirdi.
  - *int24 ölçek `4e4` (~2.7 m):* Ondalık dereceyle doğrudan okunabilirliği ve kaba ızgara (`0.001°` = tam 10 birim) hizalamasını bozardı; ~11 m enkaz/bina ölçeğinde ilk tespit için yeterlidir, hassas koordinat zaten Tam Paket'tedir.

## ADR-010: `k_cihaz` (HMAC Anahtarı) Sağlama (Provisioning) Politikası
- **Durum:** **Kabul edildi (Mimari Yön — Uygulama Faz 3'te)**
- **Sorun:** Protokol v1.1'de `kisa_id = HMAC-SHA256(k_cihaz, message_id)[0..3]` ve `hmac_tag` simetrik `k_cihaz` anahtarı kullanır. Android Keystore'da üretilen simetrik anahtar dışa aktarılamaz; çevrimdışı ilk kurulumda cihaz sunucuyla paylaşılan anahtar alamaz.
- **Karar (İki Yollu Mimari — Bu Turda Yalnızca Belge + TLV 0x05 Tanımı, Provisioning Faz 3'te):**
  1. **Önceden Çevrimiçi Kayıtlı Cihaz:** Uygulama kurulduğunda internet varken sunucu TLS üzerinden 32 B gizli `k_cihaz` anahtarı verir; uygulama bunu Android Keystore'a dışa aktarılamaz HMAC anahtarı olarak içe aktarır (`IMPORT_PURPOSE_SIGN`). Sunucu `kisa_id` ve HMAC etiketlerini tam doğrular.
  2. **Kayıtsız (Çevrimdışı İlk Kurulum) Cihaz:** Tam Paket'e **TLV `0x05`** (`UNREGISTERED_PUBKEY`, 33 B sıkıştırılmış P-256 açık anahtar) eklenir. Sunucu ECDSA imzasını bu anahtarla doğrular ve paketi **`"düşük güven / kayıtsız"`** etiketiyle işler. Mini-Beacon'daki HMAC etiketi bu durumda sunucu tarafından doğrulanamaz; yalnızca yerel/caydırıcı bütünlük kontrolü işlevi görür.

## ADR-011: Mini-Beacon Pil Alanının %6 Yerine %7 Adıma Çekilmesi (Sürüm Yükseltmesiz)
- **Durum:** Kabul edildi (Kapanış A1)
- **Karar:** Mini-Beacon 4-bit pil alanı `0..14` aralığında **`%7` adım** (`round(pct / 7.0).coerceIn(0, 14)` -> `%0..%98`, hata payı `±3,5` puan), `15` = bilinmiyor olarak güncellendi. Protokol sürümü (`version = 1`) yükseltilmedi.
- **Gerekçe:** Önceki `%6` adım `0..14` aralığında yalnızca `%0..%84` değerlerini temsil edebiliyor, `%85..%100` aralığını `%84`'e yığıyordu. Protokol henüz hiçbir fiziksel cihaza veya sunucuya dağıtılmadığı için sürüm yükseltmeye gerek yoktur.

## ADR-012: Çalışma Zamanı BLE Yayın Stratejisi Seçimi (Donanım Yeteneğine Göre)
- **Durum:** Kabul edildi (Faz 2 B2 — Faz 0 gerçek cihaz matrisi sonuçlarına göre güncellenebilir)
- **Karar:** Yayın stratejisi çalışma zamanında (`AdvertisingStrategySelector`) cihazın donanım yeteneklerine ve yapılandırma sırasına göre seçilir: Legacy 1M Mini-Beacon her zaman temel katmandır; cihaz destekliyorsa ek olarak Extended Coded PHY veya Extended LE 1M Tam Paket katmanı etkinleştirilir.
- **Gerekçe:** Giriş/eski cihazlarla uyumluluğu korurken BLE 5.0/Long Range donanımlı cihazlardan yararlanmak; Faz 0 Modül 2–3 gerçek cihaz ölçümlerinde OEM sorunları görülürse yalnızca yapılandırma sırası güncellenir.

## ADR-013: Sunucu Dili ve Çatısı — Kotlin / Ktor (Onaylı)
- **Karar:** Faz 3 sunucu modülü (`:server`) **Kotlin / Ktor** ile yazılır ve `:protocol` saf Kotlin JVM modülünü doğrudan bağımlılık olarak kullanır.
- **Gerekçe:** Mobil ve sunucu arasında protokol v1.1 ikili çözücülerini tek kaynakta tutarak şema sürüklenmesini (drift) sıfırlar.
- **Ortak Hata Riski ve Azaltma:** İstemci ve sunucunun aynı `:protocol` kodeğini paylaşmasından doğabilecek ortak hata (shared-bug) riski, (1) `docs/golden/golden_vectors.json` altın vektörleri, (2) yalnızca `docs/PROTOCOL_V1_1.md` + `docs/api/openapi.yaml` üzerinden yazılan bağımsız Python doğrulayıcısı ve HTTP sözleşme testi (`tools/verify_py/`) ile kapatılır.
- **Alternatifler:** Go veya Rust ile ayrı sunucu yazımı (çift kodek bakım maliyeti daha yüksek; v2 aşamasında yüksek ölçekli uç düğüm gerekirse yeniden değerlendirilir).

## ADR-014: Mini-Beacon Kaynaklı Çözülmemiş Sighting Politikası (Faz 3.1 A4)
- **Durum:** Kabul edildi
- **Karar:** Tam paketi henüz sunucuya ulaşmamış Mini-Beacon (`(kisa_id, seq)`) gözlemleri (`SightingRecord` / `ByTempKey`) kriptografik olarak kaynak cihazla eşleştirilemediği için doğrulanamaz kabul edilir:
  1. Bu gözlemler ayrı `unresolved_sightings` tablosunda/deposunda `(kisa_id, seq)` anahtarıyla saklanır; Mini-Beacon konumu sunucuda yalnızca "gözlemcilerin duyduğu iddia" (`claimed_location`) olarak tutulur.
  2. Tam paket sonradan geldiğinde `kisa_id` eşleşmesiyle ilgili `unresolved_sightings` kayıtları çözülerek normal `sightings` hattına aktarılır ve hedef tam paketin güven skoru yeniden hesaplanır.
  3. Çözülmemiş gözlemler hiçbir zaman `Düşük` veya üstü güven seviyesi almaz (`Doğrulanmamış` kalır) ve tek başına olay (`incident`) oluşturmaz.
  4. Aynı `(kisa_id, seq)` için yapılandırılabilir bölge yarıçapı (varsayılan `250 m`) ve zaman penceresi (varsayılan `60 dk`) içinde **en az 2 bağımsız gözlemci** bildirim yaparsa (aynı gözlemcinin tekrarı sayılmaz), panelde açıkça **`"Doğrulanmamış Sinyal"`** adayı olarak gösterilir.
  5. `sos_messages` tablosunda `kisa_id_hex` indeksi bulunur (`idx_sos_messages_kisa_id`).
- **Gerekçe:** Sahte Mini-Beacon taşkınlarının (flood) sahte olay yaratmasını ve güven skorunu şişirmesini engellerken, tam paketi henüz aktarılamamış gerçek sinyallerin çoklu bağımsız gözlemle karar destek göstergesi olarak görünür kalmasını sağlar.

## ADR-015: Operatör Kimlik Doğrulaması ve Gelecek OIDC/Keycloak Geçişi (Ertelendi — Yerel Argon2id+TOTP Aktif)
- **Durum:** Ertelendi (Faz 4.1 onayı: yerel Argon2id + RFC 6238 TOTP aktif kalır; Keycloak/OIDC gelecek sürüme bırakıldı)
- **Karar:** Faz 4 yetkili web panelinde operatör girişi Argon2id parola özetleme + RFC 6238 TOTP + `HttpOnly; Secure; SameSite=Strict` oturum çerezi + mutasyon isteklerinde CSRF jetonu ile uygulanır; kullanıcı oluşturma yalnızca CLI/seed üzerinden yapılır (UI'dan kullanıcı yönetimi yoktur).
- **Gelecek Yol Haritası:** Kurumsal üretim dağıtımında (AFAD/yetkili kurum) OIDC/Keycloak kimlik sağlayıcısına geçiş sonraki fazda değerlendirilecektir.

## ADR-016: KVKK Saklama ve Silme Süreleri — Hukuki Görüş Bekliyor (Faz 4.1 A5)
- **Durum:** Hukuki görüş bekliyor (ONAYLI DEĞİL; yapılandırılabilir başlangıç hipotezi)
- **Karar:** `RetentionJob` yapılandırılabilir saklama süreleriyle çalışır:
  - Kapanmış olaylardaki konum verilerinin anonimleştirilmesi: varsayılan **30 gün** (*"başlangıç hipotezi"*, onaylı hukuki süre DEĞİLDİR).
  - Kapanmış olay ve ilişkili mesaj/gözlem kayıtlarının kalıcı silinmesi: varsayılan **180 gün** (*"başlangıç hipotezi"*, onaylı hukuki süre DEĞİLDİR).
  - `audit_log` tablosu yasal denetim gereği silme kapsamı **DIŞINDADIR** (append-only) ve içinde ham koordinat/kişisel veri tutulmaz.
- **Gerekçe:** KVKK kapsamında saklama/anonimleştirme/imha mekanizmasının teknik olarak idempotent biçimde hazır olması, kesin gün sayılarının ise kurum hukuk birimi onayından sonra yalnızca yapılandırmadan güncellenmesi.


---

## ADR-010 Durum Güncellemesi (Faz 8 A1)
- **Durum:** **Uygulandı** (`AndroidKeystoreHmacStore` + `DeviceRegistrationClient`). Sunucudan dönen 32 B `k_cihaz`, `KeyProtection.Builder(PURPOSE_SIGN).setDigests(DIGEST_SHA256)` ile Android Keystore'a içe aktarılır ve içe aktarım sonrası ham dizi sıfırlanır (dışa aktarılamaz).

---

## ADR-017: İstemci Cihaz Kayıt Akışı ve Kayıtsız Mod (TLV 0x05)
- **Tarih:** 2026-11-28
- **Durum:** Kabul edildi (Faz 8 A1/A6)
- **Karar:** Uygulama ilk açılışta (sunucu URL'si tanımlıysa) Keystore P-256 açık anahtarının 33 B sıkıştırılmış biçimini `POST /v1/devices/register` ile kaydeder, dönen `device_id_hex` değerini yerel anahtarla doğrular ve 32 B `k_cihaz`'ı Android Keystore'a HMAC-SHA256 anahtarı olarak içe aktarır. Sunucuya ulaşılamazsa veya kayıt 429/hata ile başarısız olursa uygulama **kayıtsız modda** çalışmaya devam eder: SOS tam paketinde `TLV 0x05` (33 B sıkıştırılmış açık anahtar) taşınır ve sunucu bu kaydı `"kayıtsız/düşük güven"` olarak işaretler.
- **Gerekçe:** Afet anında önceden kayıt olamamış bir kullanıcının yardım çağrısı yapması engellenmemeli; ancak sahte kimlik taşkınlarına karşı kayıtsız cihazın güven seviyesi kayıtlı cihazın altında tutulmalıdır.

---

## ADR-018: Acil Durum Rızası — Tek Dokunuşlu Kısa Onay Seçeneği (**HUKUKİ GÖRÜŞ BEKLİYOR · KARAR BEKLİYOR · UYGULAMA YOK**)
- **Tarih:** 2026-11-28 (Faz 9.1 Görev 6)
- **Durum:** **ÖNERİ / KARAR BEKLİYOR (HUKUKİ GÖRÜŞ BEKLİYOR — kod uygulanmadı)**
- **Bağlam:** Mevcut tasarımda (Faz 9 Bölüm B) kullanıcı 7 adımlı kurulum sihirbazındaki KVKK TASLAK açık rızasını onaylamadan SOS BLE yayını ve sunucu yüklemesi başlatılamaz (yalnızca 112 `ACTION_DIAL` düğmesi çalışır). Gerçek bir deprem anında uygulamayı yeni açmış veya rızayı önceden vermemiş panik halindeki bir afetzede, uzun sihirbaz adımları nedeniyle SOS yayınına ulaşamayabilir.
- **Önerilen Seçenek (Karar Bekliyor):** Rıza verilmemişken SOS düğmesine basıldığında, tam sihirbaz yerine tek ekranlık / tek dokunuşlu kısa bir **"Acil Durum Rızası"** penceresi açılır (2–3 cümle özet: ad/telefon/TC toplanmaz, yalnızca cihaz kimliği + yardım sinyali + varsa konum yetkili sunucuya iletilir) ve *"Onayla ve SOS Başlat"* ile *"112'yi Ara"* seçenekleri sunulur; kabul kaydı ayrı bir `consentVersion = "kvkk-acil-v1"` ve zaman damgasıyla saklanır.
- **Artılar:**
  - Afet/panik anında yaşam kurtarıcı sinyalin uzun metinler yüzünden engellenmesi riskini azaltır.
  - Kullanıcının yine aktif ve açık irade beyanıyla (tek dokunuş onay) yayın başlatmasını korur; örtülü/sessiz rıza oluşmaz.
- **Eksiler ve KVKK Riskleri (`HUKUKİ GÖRÜŞ BEKLİYOR`):**
  - 6698 sayılı KVKK m. 3/1-a uyarınca açık rızanın **"bilgilendirmeye dayanan"** ve **"özgür iradeyle"** açıklanmış olması gerekir; panik anında kısaltılmış metnin yeterli aydınlatma sayılıp sayılmayacağı hukuki yorum gerektirir.
  - Alternatif hukuki dayanak (KVKK m. 5/2-b: *"fiili imkânsızlık nedeniyle rızasını açıklayamayacak durumda bulunan veya rızasına hukuki geçerlilik tanınmayan kişinin kendisinin ya da bir başkasının hayatı veya beden bütünlüğünün korunması için zorunlu olması"*) ancak yetkili hukukçu değerlendirmesiyle benimsenebilir.
  - Konum verisinin hassasiyeti nedeniyle kısa metinde saklama süresi (ADR-016) ve veri sorumlusu unvanı netleştirilmeden canlıya alınmamalıdır.
- **Öneri:** Mevcut 2-telefon test seansı boyunca **tam rıza kapısı korunsun (kod değiştirilmesin)**. Hukuki görüş alındıktan sonra pilot öncesinde tek dokunuşlu kısa acil rıza diyaloğu (tam metne bağlantı + `kvkk-acil-v1` sürüm kaydı ile) eklensin.
- **Uygulama Güncellemesi (2026-12-17):** Tek dokunuşlu acil durum rıza alt sayfası (`EmergencyConsentSheetOverlay`, sürüm `kvkk-acil-v1`) ve tam KVKK aydınlatma metni (m. 4, 5/1, 5/2-b, 8, 10, 11) kodlandı. Canlı dağıtım öncesi kurum hukuk birimi onayı tamamlanana kadar `"TASLAK: hukuki görüş bekliyor"` şeffaflık şeridi korunur.
