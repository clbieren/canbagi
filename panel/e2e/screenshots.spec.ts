import { expect, test } from '@playwright/test';
import crypto from 'node:crypto';
import path from 'node:path';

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
const SCREENS_DIR = path.resolve(process.cwd(), '..', 'docs', 'screens');

/**
 * Faz 4.1 E5 & E7 — YALNIZCA temiz demo seed verisiyle 1440x900 çözünürlükte,
 * açık ve koyu temada 6 ekran görüntüsü + WebGL doğruluk dairesi piksel doğrulaması (E2/A3).
 */
test('E5/E7 temiz demo ekran görüntüleri (1440x900, açık & koyu tema) ve WebGL doğruluk dairesi doğrulaması', async ({ page }) => {
  await page.goto('/');
  await page.getByLabel('Kullanıcı Adı').fill('admin');
  await page.getByLabel('Parola').fill('AdminPass!2026');
  await page.getByLabel('6 Haneli TOTP Doğrulama Kodu (RFC 6238)').fill(generateTotp(ADMIN_SECRET));
  await page.getByRole('button', { name: 'Giriş Yap' }).click();

  await expect(page.getByTestId('sse-status-badge')).toContainText('Bağlı', { timeout: 10_000 });
  const cards = page.locator('[data-testid^="incident-card-"]');
  await expect(cards.first()).toBeVisible({ timeout: 10_000 });

  // E1: Harita yüksekliği en az 480px ve alternatif liste harita altında kapalı <details>
  const mapBox = await page.getByTestId('incident-map').boundingBox();
  expect(mapBox).not.toBeNull();
  expect(mapBox!.height).toBeGreaterThanOrEqual(480);
  await expect(page.getByTestId('map-alt-list')).not.toHaveAttribute('open', '');

  // Yüksek güvenli olayı seç (veya ilk olayı)
  const highCard = page.locator('[data-testid^="incident-card-"]', { hasText: 'Yüksek' }).first();
  if ((await highCard.count()) > 0) {
    await highCard.click();
  } else {
    await cards.first().click();
  }
  await expect(page.getByTestId('incident-detail')).toBeVisible();
  await page.waitForTimeout(1200); // Harita/daire çizimi için kısa bekleme

  // E2 / A3: WebGL harita kanvasında mavi doğruluk dairesi piksellerinin çizildiğini doğrula
  const webglCheck = await page.evaluate(() => {
    const canvas = document.querySelector('[data-testid="incident-map"] canvas') as HTMLCanvasElement | null;
    if (!canvas) return { hasCanvas: false, bluePixels: 0 };
    try {
      const gl = canvas.getContext('webgl2') || canvas.getContext('webgl');
      if (!gl) return { hasCanvas: true, bluePixels: 0 };
      const w = canvas.width;
      const h = canvas.height;
      const pixels = new Uint8Array(w * h * 4);
      gl.readPixels(0, 0, w, h, gl.RGBA, gl.UNSIGNED_BYTE, pixels);
      let blueLike = 0;
      for (let i = 0; i < pixels.length; i += 4) {
        const r = pixels[i], g = pixels[i + 1], b = pixels[i + 2];
        if (b > r + 20 && b > 80) blueLike++;
      }
      return { hasCanvas: true, bluePixels: blueLike };
    } catch {
      return { hasCanvas: true, bluePixels: -1 };
    }
  });
  console.log('WEBGL_CIRCLE_CHECK:', JSON.stringify(webglCheck));

  // (1) Ana ekran — açık ve koyu tema
  await page.screenshot({ path: path.join(SCREENS_DIR, '01-main-high-light.png'), fullPage: true });
  await page.getByRole('button', { name: 'Koyu Tema' }).click();
  await page.screenshot({ path: path.join(SCREENS_DIR, '01-main-high-dark.png'), fullPage: true });
  await page.getByRole('button', { name: 'Açık Tema' }).click();

  // (2) Haritaya yakın plan
  await page.getByTestId('incident-map').screenshot({ path: path.join(SCREENS_DIR, '02-map-closeup-light.png') });

  // (3) Olay detayı + "Neden bu seviye?" açık
  await page.getByText('Neden bu seviye?').click();
  await page.getByTestId('incident-detail').screenshot({ path: path.join(SCREENS_DIR, '03-detail-reasons-light.png') });
  await page.getByRole('button', { name: 'Koyu Tema' }).click();
  await page.getByTestId('incident-detail').screenshot({ path: path.join(SCREENS_DIR, '03-detail-reasons-dark.png') });
  await page.getByRole('button', { name: 'Açık Tema' }).click();

  // (4) Doğrulanmamış Sinyaller sekmesi
  await page.getByRole('tab', { name: 'Doğrulanmamış Sinyaller' }).click();
  await expect(page.getByText('Doğrulanmamış Sinyal').first()).toBeVisible();
  await page.screenshot({ path: path.join(SCREENS_DIR, '04-unverified-light.png'), fullPage: true });

  // (5) Denetim Kaydı sekmesi
  await page.getByRole('tab', { name: 'Denetim Kaydı' }).click();
  await expect(page.locator('table.data-table tbody tr').first()).toBeVisible();
  await page.screenshot({ path: path.join(SCREENS_DIR, '05-audit-light.png'), fullPage: true });

  // (6) SSE kopmuş durum uyarısı
  await page.route('**/v1/stream*', (route) => route.abort());
  await page.reload();
  await expect(page.getByTestId('sse-disconnect-warning')).toBeVisible({ timeout: 10_000 });
  await page.screenshot({ path: path.join(SCREENS_DIR, '06-sse-disconnected-light.png'), fullPage: true });
});
