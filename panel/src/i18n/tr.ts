/**
 * Faz 4 — Türkçe arayüz metinleri (i18n altyapısı hazır; yalnızca Türkçe).
 * Güvenlik ilkesi: "kesin yer", "öncelikli", "kurtarılmalı", "aciliyet" gibi karar dili KULLANILMAZ.
 */
export const tr = {
  appTitle: 'CanBağı — Yetkili Karar Destek Paneli',
  approxLocationWarning: 'Konum yaklaşık; doğrulama saha ekibine aittir.',
  peopleDuplicateWarning: 'Aynı kişi birden fazla cihazda sayılmış olabilir.',
  decisionSupportBanner:
    'Karar destek görünümüdür. Otomatik önceliklendirme veya ekip yönlendirmesi yapılmaz.',
  loginTitle: 'Yetkili Operatör Girişi',
  usernameLabel: 'Kullanıcı Adı',
  passwordLabel: 'Parola',
  totpLabel: '6 Haneli TOTP Doğrulama Kodu (RFC 6238)',
  loginButton: 'Giriş Yap',
  loginGenericError: 'Kimlik doğrulama başarısız. Bilgilerinizi ve TOTP kodunu kontrol edin.',
  logoutButton: 'Çıkış',
  themeToggleLight: 'Açık Tema',
  themeToggleDark: 'Koyu Tema',
  tabIncidents: 'Olaylar',
  tabUnverified: 'Doğrulanmamış Sinyaller',
  tabAudit: 'Denetim Kaydı',
  tabHealth: 'Sistem Sağlığı',
  sseConnected: 'Canlı Akış: Bağlı',
  sseReconnecting: 'Canlı Akış: Yeniden Bağlanıyor…',
  sseDisconnected: 'Canlı Akış Kopuk — Ekrandaki veriler bayatlamış olabilir!',
  staleBadge: 'BAYAT',
  autoTriggerBadge: 'otomatik tetik',
  unverifiedLabel: 'Doğrulanmamış Sinyal',
  whyTrustLevel: 'Neden bu seviye?',
  statusUpdateTitle: 'Olay Durumunu Güncelle',
  statusNoteLabel: 'Zorunlu Kısa Not (saha doğrulama gerekçesi)',
  statusConfirmWarning: 'Durum değişikliği geri alınamaz; değişiklik geçmiş çizelgesine kaydedilir.',
  exportGeoJson: 'GeoJSON Dışa Aktar',
  viewerReadOnlyNotice: 'İzleyici (viewer) rolü salt okunurdur; durum değişikliği yapılamaz.'
} as const;
