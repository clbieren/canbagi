import { expect, test } from '@playwright/test';
import crypto from 'node:crypto';

function generateTotp(base32Secret: string): string {
  const alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567';
  const cleaned = base32Secret.replace(/=+$/, '').toUpperCase();
  let bits = '';
  for (const ch of cleaned) {
    const val = alphabet.indexOf(ch);
    if (val >= 0) bits += val.toString(2).padStart(5, '0');
  }
  const bytes: number[] = [];
  for (let i = 0; i + 8 <= bits.length; i += 8) {
    bytes.push(parseInt(bits.slice(i, i + 8), 2));
  }
  const key = Buffer.from(bytes);
  const counter = Math.floor(Date.now() / 1000 / 30);
  const msg = Buffer.alloc(8);
  msg.writeBigUInt64BE(BigInt(counter));
  const hmac = crypto.createHmac('sha1', key).update(msg).digest();
  const offset = hmac[hmac.length - 1] & 0x0f;
  return ((hmac.readUInt32BE(offset) & 0x7fffffff) % 1_000_000).toString().padStart(6, '0');
}

const ADMIN_SECRET = process.env.E2E_ADMIN_TOTP_SECRET || 'JBSWY3DPEHPK3PXPJBSWY3DPEHPK3PXP';
const VIEWER_SECRET = process.env.E2E_VIEWER_TOTP_SECRET || 'KRSXG5CTMVRXEZLUKRSXG5CTMVRXEZLU';

async function loginAs(page: import('@playwright/test').Page, user: string, pass: string, secret: string) {
  await page.goto('/');
  await page.getByLabel('Kullanıcı Adı').fill(user);
  await page.getByLabel('Parola').fill(pass);
  await page.getByLabel('6 Haneli TOTP Doğrulama Kodu (RFC 6238)').fill(generateTotp(secret));
  await page.getByRole('button', { name: 'Giriş Yap' }).click();
  await expect(page.getByText('CanBağı — Yetkili Karar Destek Paneli')).toBeVisible({ timeout: 10_000 });
}

test.describe('CanBağı Faz 4.1 Bağımsız E2E Senaryoları (A2 / E1 / E6)', () => {
  test('1) CSP ve güvenlik başlıkları + hatalı TOTP reddi', async ({ page }) => {
    const resp = await page.goto('/');
    const headers = resp!.headers();
    expect(headers['content-security-policy']).toContain("frame-ancestors 'none'");
    expect(headers['x-content-type-options']).toBe('nosniff');
    expect(headers['x-frame-options']).toBe('DENY');
    expect(headers['referrer-policy']).toBe('no-referrer');

    await page.getByLabel('Kullanıcı Adı').fill('admin');
    await page.getByLabel('Parola').fill('AdminPass!2026');
    await page.getByLabel('6 Haneli TOTP Doğrulama Kodu (RFC 6238)').fill('000000');
    await page.getByRole('button', { name: 'Giriş Yap' }).click();
    await expect(page.getByTestId('login-error')).toBeVisible();
  });

  test('2) E6 varsayılan Açık Olaylar / Kapatılanlar ayrımı + filtreler + BAYAT/auto/cihaz-kişi ayrımı', async ({ page }) => {
    await loginAs(page, 'admin', 'AdminPass!2026', ADMIN_SECRET);
    await expect(page.getByTestId('scope-open-btn')).toContainText('Açık Olaylar');
    await expect(page.getByTestId('scope-closed-btn')).toContainText('Kapatılanlar (2)');
    // Açık listede 6 açık olay, hiçbiri 0 cihaz değil
    const openCards = page.locator('[data-testid^="incident-card-"]');
    await expect(openCards).toHaveCount(6);
    await expect(page.locator('.incident-list')).toContainText('BAYAT');
    await expect(page.locator('.incident-list')).toContainText('otomatik tetik');
    await expect(page.locator('.incident-list')).toContainText('3 cihaz, bildirilen toplam 6 kişi');

    // Otomatik tetik filtresi
    await page.getByLabel('Tetikleme Türü Filtresi').selectOption('auto');
    await expect(openCards).toHaveCount(1);
    await page.getByLabel('Tetikleme Türü Filtresi').selectOption('');

    // Kapatılanlar sekmesine geçiş -> 2 kapalı olay, hiçbiri "0 cihaz" değil
    await page.getByTestId('scope-closed-btn').click();
    await expect(openCards).toHaveCount(2);
    expect(await page.locator('.incident-list').textContent()).not.toContain('0 cihaz');
  });

  test('3) E1 harita karo hatası uyarısı + harita<->liste alternatif senkronu', async ({ page }) => {
    await page.route('**/*tile.openstreetmap.org/**', (route) => route.abort());
    await loginAs(page, 'admin', 'AdminPass!2026', ADMIN_SECRET);
    await expect(page.getByTestId('map-tile-error')).toContainText('Harita karoları yüklenemedi; liste kullanılabilir', { timeout: 10_000 });
    // Harita altındaki alternatif liste açılarak seçim yapılabilir
    await page.getByTestId('map-alt-list').locator('summary').click();
    await page.locator('[data-testid^="map-cluster-"]').first().click();
    await expect(page.getByTestId('incident-detail')).toBeVisible();
  });

  test('4) Durum güncelleme + XSS (<script>/<img onerror>) kaçışı + localStorage/konsol temizliği', async ({ page }) => {
    const consoleLogs: string[] = [];
    page.on('console', (m) => consoleLogs.push(m.text()));
    await loginAs(page, 'admin', 'AdminPass!2026', ADMIN_SECRET);

    await page.locator('[data-testid^="incident-card-"]').first().click();
    await page.getByTestId('btn-open-status-modal').click();
    await page.locator('#new-status-select').selectOption('kurtarıldı');
    await page.locator('#status-note-input').fill('<script>window.__xss=1</script><img src=x onerror="window.__xss=2"> Doğrulandı');
    await page.getByRole('button', { name: 'Onayla ve Kaydet' }).click();

    await expect(page.getByTestId('status-history-list')).toContainText('<script>window.__xss=1</script>');
    const xss = await page.evaluate(() => (window as unknown as Record<string, unknown>).__xss);
    expect(xss).toBeUndefined();

    const storageDump = await page.evaluate(() => JSON.stringify({ ls: localStorage, ss: sessionStorage }));
    expect(storageDump).not.toContain('38.5');
    expect(storageDump).not.toContain('csrf');
    expect(consoleLogs.join('\n')).not.toContain('38.5000');
  });

  test('5) Viewer rolü durum değiştiremez ve Denetim Kaydı sekmesi gizlidir + Doğrulanmamış Sinyal sekmesi', async ({ page }) => {
    await loginAs(page, 'viewer', 'ViewerPass!2026', VIEWER_SECRET);
    await expect(page.getByRole('tab', { name: 'Denetim Kaydı' })).toHaveCount(0);
    await page.locator('[data-testid^="incident-card-"]').first().click();
    await expect(page.getByTestId('btn-open-status-modal')).toHaveCount(0);
    await expect(page.getByTestId('viewer-readonly-notice')).toBeVisible();

    await page.getByRole('tab', { name: 'Doğrulanmamış Sinyaller' }).click();
    await expect(page.getByText('Doğrulanmamış Sinyal').first()).toBeVisible();
  });

  test('6) SSE kopma uyarısı ve 401 oturum süresi dolunca giriş ekranına yönlendirme', async ({ page }) => {
    await page.route('**/v1/stream*', (route) => route.abort());
    await loginAs(page, 'admin', 'AdminPass!2026', ADMIN_SECRET);
    await expect(page.getByTestId('sse-disconnect-warning')).toBeVisible({ timeout: 10_000 });

    // Oturum süresi dolduğunda (401) otomatik giriş ekranına yönlendirme
    await page.route('**/v1/incidents*', (route) =>
      route.fulfill({ status: 401, contentType: 'application/json', body: '{"error_code":"ERR_UNAUTHORIZED","message":"expired"}' })
    );
    await page.getByRole('button', { name: 'Yenile' }).click();
    await expect(page.getByRole('heading', { name: 'Yetkili Operatör Girişi' })).toBeVisible({ timeout: 10_000 });
  });
});
