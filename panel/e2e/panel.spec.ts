import { expect, test } from '@playwright/test';
import crypto from 'node:crypto';
import path from 'node:path';

/**
 * Standart RFC 6238 TOTP uretici (yalnizca E2E test istemcisi icin).
 */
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
  const code = ((hmac.readUInt32BE(offset) & 0x7fffffff) % 1_000_000).toString().padStart(6, '0');
  return code;
}

const ADMIN_SECRET = process.env.E2E_ADMIN_TOTP_SECRET || 'JBSWY3DPEHPK3PXPJBSWY3DPEHPK3PXP';
const VIEWER_SECRET = process.env.E2E_VIEWER_TOTP_SECRET || 'KRSXG5CTMVRXEZLUKRSXG5CTMVRXEZLU';
const SCREENS_DIR = path.resolve(process.cwd(), '..', 'docs', 'screens');

test.describe('CanBağı Faz 4 Yetkili Web Paneli E2E', () => {
  test('giris+TOTP, guvenlik basliklari, filtre, harita<->liste senkronu, durum guncelleme, SSE, XSS/localStorage ve ekran goruntuleri', async ({ page }) => {
    const consoleLogs: string[] = [];
    page.on('console', (msg) => consoleLogs.push(msg.text()));

    const resp = await page.goto('/');
    expect(resp).not.toBeNull();
    // B5: Guvenlik basliklari kontrolu
    const headers = resp!.headers();
    expect(headers['content-security-policy']).toContain("frame-ancestors 'none'");
    expect(headers['x-content-type-options']).toBe('nosniff');
    expect(headers['x-frame-options']).toBe('DENY');
    expect(headers['referrer-policy']).toBe('no-referrer');

    await expect(page.getByRole('heading', { name: 'Yetkili Operatör Girişi' })).toBeVisible();
    await page.screenshot({ path: path.join(SCREENS_DIR, '01-login.png'), fullPage: true });

    // Admin girisi + TOTP
    await page.getByLabel('Kullanıcı Adı').fill('admin');
    await page.getByLabel('Parola').fill('AdminPass!2026');
    await page.getByLabel('6 Haneli TOTP Doğrulama Kodu (RFC 6238)').fill(generateTotp(ADMIN_SECRET));
    await page.getByRole('button', { name: 'Giriş Yap' }).click();

    await expect(page.getByText('CanBağı — Yetkili Karar Destek Paneli')).toBeVisible();
    await expect(page.getByTestId('sse-status-badge')).toContainText('Bağlı', { timeout: 10_000 });

    // En az 1 olay karti gorunur
    const cards = page.locator('[data-testid^="incident-card-"]');
    await expect(cards.first()).toBeVisible({ timeout: 10_000 });
    await page.screenshot({ path: path.join(SCREENS_DIR, '02-incidents-light.png'), fullPage: true });

    // Koyu tema testi + ekran goruntusu
    await page.getByRole('button', { name: 'Koyu Tema' }).click();
    await page.screenshot({ path: path.join(SCREENS_DIR, '03-incidents-dark.png'), fullPage: true });
    await page.getByRole('button', { name: 'Açık Tema' }).click();

    // Harita <-> Liste senkronu: ilk olay secilince detay acilir
    await cards.first().click();
    await expect(page.getByTestId('incident-detail')).toBeVisible();
    await expect(page.getByTestId('incident-detail')).toContainText('Konum yaklaşık; doğrulama saha ekibine aittir.');

    // Durum guncelleme + zorunlu not (XSS payload dahil -> kacisli gorunmeli!)
    await page.getByTestId('btn-open-status-modal').click();
    await page.locator('#new-status-select').selectOption('kurtarıldı');
    await page.locator('#status-note-input').fill('<script>window.__xss=1</script> Saha ekibi doğruladı');
    await page.getByRole('button', { name: 'Onayla ve Kaydet' }).click();

    await expect(page.getByTestId('status-history-list')).toContainText('kurtarıldı');
    await expect(page.getByTestId('status-history-list')).toContainText('<script>window.__xss=1</script>');
    const xssTriggered = await page.evaluate(() => Boolean((window as unknown as Record<string, unknown>).__xss));
    expect(xssTriggered).toBe(false);
    await page.screenshot({ path: path.join(SCREENS_DIR, '04-detail-status.png'), fullPage: true });

    // Filtre testi (auto tetik)
    await page.getByLabel('Tetikleme Türü Filtresi').selectOption('auto');
    await expect(page.locator('[data-testid^="incident-card-"]').first()).toContainText('otomatik tetik');
    await page.getByLabel('Tetikleme Türü Filtresi').selectOption('');

    // Dogrulanmamis Sinyaller sekmesi
    await page.getByRole('tab', { name: 'Doğrulanmamış Sinyaller' }).click();
    await expect(page.getByText('Doğrulanmamış Sinyal').first()).toBeVisible();

    // Denetim Kaydi sekmesi (admin gorebilir)
    await page.getByRole('tab', { name: 'Denetim Kaydı' }).click();
    await expect(page.getByText('UPDATE_INCIDENT_STATUS').first()).toBeVisible();
    await page.screenshot({ path: path.join(SCREENS_DIR, '05-audit-admin.png'), fullPage: true });

    // localStorage ve console'da token veya koordinat bulunmadigini dogrula!
    const storageDump = await page.evaluate(() => JSON.stringify({ ls: localStorage, ss: sessionStorage }));
    expect(storageDump).not.toContain('38.5');
    expect(storageDump).not.toContain('35.5');
    expect(storageDump).not.toContain('csrf');
    const logsJoined = consoleLogs.join('\n');
    expect(logsJoined).not.toContain('38.5000');
    expect(logsJoined).not.toContain('35.5000');

    // Cikis yap -> Viewer roluyle gir -> durum degistiremez & Denetim Kaydi sekmesi gizli!
    await page.getByRole('button', { name: 'Çıkış' }).click();
    await expect(page.getByRole('heading', { name: 'Yetkili Operatör Girişi' })).toBeVisible();

    await page.getByLabel('Kullanıcı Adı').fill('viewer');
    await page.getByLabel('Parola').fill('ViewerPass!2026');
    await page.getByLabel('6 Haneli TOTP Doğrulama Kodu (RFC 6238)').fill(generateTotp(VIEWER_SECRET));
    await page.getByRole('button', { name: 'Giriş Yap' }).click();

    await expect(page.getByRole('tab', { name: 'Denetim Kaydı' })).toHaveCount(0);
    await page.locator('[data-testid^="incident-card-"]').first().click();
    await expect(page.getByTestId('btn-open-status-modal')).toHaveCount(0);
    await expect(page.getByTestId('viewer-readonly-notice')).toBeVisible();
  });
});
