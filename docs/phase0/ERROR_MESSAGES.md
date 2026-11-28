# CanBağı — Kullanıcı Hata Mesajları Tablosu (`ERROR_MESSAGES`)

**Kural (Faz 9.1 Görev 8):** Her mesaj ≤ 120 karakterdir, teknik jargon (`HTTP`, `JSON`, `Exception`, `SQL`, `TLV`, `Keystore`, `429`, `BLE` vb.) içermez ve panik anında kullanıcıya net bir **"ne yapmalıyım"** eylemi sunar. Kaynak: `UserErrorMessages.kt` · Doğrulama: `ErrorPathsAndMessagesTest`.

| Durum (`UserErrorCase`) | Kullanıcıya Gösterilen Mesaj | Karakter |
|---|---|---|
| Sunucuya ulaşılamıyor (`SERVER_UNREACHABLE`) | Sunucuya ulaşılamadı. İnternet bağlantısını kontrol edin; çağrınız telefonda saklanır. | 86 |
| Kayıt reddedildi 429 (`REGISTRATION_RATE_LIMITED_429`) | Çok sık deneme yapıldı. Bir dakika bekleyin ve yeniden deneyin. | 63 |
| Kayıt reddedildi 400 (`REGISTRATION_REJECTED_400`) | Cihaz kaydı kabul edilmedi. Sunucu adresini kontrol edin veya yerel modda devam edin. | 85 |
| Yükleme reddedildi — kalıcı (`UPLOAD_PERMANENT_REJECTED`) | Kayıt sunucu tarafından reddedildi. Tekrar gönderilmeyecek; yeni durum varsa tekrar deneyin. | 92 |
| Bluetooth kapalıyken SOS (`BLUETOOTH_OFF_ON_SOS`) | Bluetooth kapalı. Yardım yayını için Bluetooth'u açın veya 112'yi arayın. | 73 |
| İzin reddi / "bir daha sorma" (`PERMISSION_DENIED_PERMANENT`) | Gerekli izinler kapalı. Ayarlar'dan Bluetooth ve konum izinlerini açın. | 71 |
| Depolama dolu (`STORAGE_FULL`) | Telefon depolaması dolu. Eski dosyaları temizleyin, ardından uygulamayı yeniden deneyin. | 88 |
| Keystore hatası (`KEYSTORE_FAILURE`) | Güvenlik anahtarı açılamadı. Telefonu yeniden başlatın ve tekrar deneyin; acilse 112'yi arayın. | 95 |
| Rıza geri çekme sırasında aktif SOS (`CONSENT_REVOKED_DURING_SOS`) | Açık rıza geri çekildiği için yayın durduruldu. Yeniden yayın için rızayı onaylayın veya 112'yi arayın. | 103 |

## Afetzede Ekranı Durum ve Konum Metinleri (Faz 9.2 Görev 3)
| Durum | Kullanıcıya Gösterilen Metin (Ham Enum / Jargon YOK) |
|---|---|
| SOS Aktif Başlık | Yardım çağrınız yayınlanıyor · Yakındaki CanBağı kullanıcıları duyabilir. |
| Çağrı Durumları | `Çağrı hazır` / `Çağrı aktif` / `Gönderilmeyi bekliyor` / `İptal edildi` / `Kapatıldı` |
| Konum Alındı | `✓ Konum: alındı, yaklaşık 25 m, 2 dk önce` |
| Konum Alınıyor | `… Konum alınıyor…` |
| Konum Alınamadı | `! Konum alınamadı, çağrı konumsuz yayınlanıyor` |
| Eski Konum | `⚠ Konum eski (47 dk önce)` |
| Durdurma Onayı | `Yardım çağrısı durdurulsun mu? Yayın duracak.` (`Vazgeç` / `Onayla`) |
| Güç Önerisi | `Şebeke varsa önce 112'yi arayın (uçak modu 112'yi engeller). Şebeke yoksa: ekranı kapatın, uçak modu açıp Bluetooth'u açık bırakın, parlaklığı kısın.` |
