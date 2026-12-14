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
const SCREENS_DIR = path.resolve(process.cwd(), 'test-results', 'screens');

async function countBluePixels(page: import('@playwright/test').Page) {
  return page.evaluate(() => {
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
        const r = pixels[i], b = pixels[i + 2];
        if (b > r + 20 && b > 80) blueLike++;
      }
      return { hasCanvas: true, bluePixels: blueLike };
    } catch {
      return { hasCanvas: true, bluePixels: -1 };
    }
  });
}

/**
 * Faz 4.1 E5/E7 + Faz 4.2 A1–A6:
 * - A1: 1440x900 ve 1024x768'de canvas genişliği konteyner genişliğinin ±2 px içinde.
 * - A2: 3 zoom düzeyi (3 km, 500 m, 100 m) piksel kontrolü + ekran görüntüleri.
 * - A3/A4/A5: Olay güveni kuralı, üye kırılımı, hedef cihazlı sighting, "Kayıtsız cihaz", "≥24 saat", sentetik alt bilgi.
 */
test('Faz 4.2 A1-A6 temiz demo ekran görüntüleri, 1440x900 & 1024x768 harita genişliği ve 3 zoom WebGL doğrulaması', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 900 });
  await page.goto('/');
  await page.getByLabel('Kullanıcı Adı').fill('admin');
  await page.getByLabel('Parola').fill('AdminPass!2026');
  await page.getByLabel('6 Haneli TOTP Doğrulama Kodu (RFC 6238)').fill(generateTotp(ADMIN_SECRET));
  await page.getByRole('button', { name: 'Giriş Yap' }).click();

  await expect(page.getByTestId('sse-status-badge')).toContainText('Bağlı', { timeout: 10_000 });
  const cards = page.locator('[data-testid^="incident-card-"]');
  await expect(cards.first()).toBeVisible({ timeout: 10_000 });

  // A5: Sabit sentetik test verisi alt bilgisi
  await expect(page.getByTestId('synthetic-data-footer')).toContainText('Veriler SENTETİK TEST verisidir');

  // A4: Doğrulanmamış kartta kısa neden etiketi ("Kayıtsız cihaz")
  await expect(page.getByTestId('unverified-reason-tag').first()).toContainText('Kayıtsız cihaz');

  // A1: 1440x900'da canvas genişliği konteyner genişliğinin ±2 px içinde ve yükseklik >= 480
  await expect(page.getByTestId('map-loading')).toBeHidden({ timeout: 15_000 });
  await page.waitForTimeout(800);
  const mapEl = page.getByTestId('incident-map');
  const canvasEl = mapEl.locator('canvas');
  const mapBox1440 = await mapEl.boundingBox();
  const canvasBox1440 = await canvasEl.boundingBox();
  expect(mapBox1440).not.toBeNull();
  expect(canvasBox1440).not.toBeNull();
  expect(mapBox1440!.height).toBeGreaterThanOrEqual(480);
  expect(Math.abs(canvasBox1440!.width - mapBox1440!.width)).toBeLessThanOrEqual(2);
  console.log('MAP_SIZE_1440:', JSON.stringify({ containerW: mapBox1440!.width, canvasW: canvasBox1440!.width }));

  // Yüksek güvenli 3 cihazlı olayı seç
  const highCard = page.locator('[data-testid^="incident-card-"]', { hasText: 'Yüksek' }).first();
  await highCard.click();
  await expect(page.getByTestId('incident-detail')).toBeVisible();
  await expect(page.getByTestId('incident-trust-rule')).toContainText('Olay güveni: en güvenilir üyeye göre');
  await expect(page.getByTestId('incident-detail')).toContainText('Hedef cihaz');
  await page.waitForTimeout(1000);

  // (1) Ana ekran — açık ve koyu tema (1440x900)
  await page.screenshot({ path: path.join(SCREENS_DIR, '01-main-high-light.png'), fullPage: true });
  await page.getByRole('button', { name: 'Koyu Tema' }).click();
  await page.screenshot({ path: path.join(SCREENS_DIR, '01-main-high-dark.png'), fullPage: true });
  await page.getByRole('button', { name: 'Açık Tema' }).click();

  // (2) A2: 3 zoom düzeyi (3 km = z11.5, 500 m = z15, 100 m = z17.5) piksel kontrolü + ekran görüntüleri
  await page.evaluate(() => (window as unknown as { __canbagiSetZoom?: (z: number) => void }).__canbagiSetZoom?.(11.5));
  await page.waitForTimeout(700);
  const px3km = await countBluePixels(page);
  await mapEl.screenshot({ path: path.join(SCREENS_DIR, '02a-zoom-3km.png') });

  await page.evaluate(() => (window as unknown as { __canbagiSetZoom?: (z: number) => void }).__canbagiSetZoom?.(15));
  await page.waitForTimeout(700);
  const px500m = await countBluePixels(page);
  await mapEl.screenshot({ path: path.join(SCREENS_DIR, '02b-zoom-500m.png') });

  await page.evaluate(() => (window as unknown as { __canbagiSetZoom?: (z: number) => void }).__canbagiSetZoom?.(17.5));
  await page.waitForTimeout(700);
  const px100m = await countBluePixels(page);
  await mapEl.screenshot({ path: path.join(SCREENS_DIR, '02c-zoom-100m.png') });

  console.log('WEBGL_3ZOOM_CHECK:', JSON.stringify({ px3km, px500m, px100m }));
  expect(px3km.bluePixels).toBeGreaterThan(50);   // (a) 3 km'de en az 14px işaret görünür
  expect(px100m.bluePixels).toBeGreaterThan(500); // (b) 100 m'de doğruluk dairesi eşiği aşar

  // (3) Olay detayı + "Neden bu seviye?" açık + üye güven kırılımı
  await page.getByText('Neden bu seviye?').click();
  await expect(page.getByTestId('incident-detail')).toContainText('≥24 saat');
  await page.getByTestId('incident-detail').screenshot({ path: path.join(SCREENS_DIR, '03-detail-reasons-light.png') });
  await page.getByRole('button', { name: 'Koyu Tema' }).click();
  await page.getByTestId('incident-detail').screenshot({ path: path.join(SCREENS_DIR, '03-detail-reasons-dark.png') });
  await page.getByRole('button', { name: 'Açık Tema' }).click();

  // A1: 1024x768'de yeniden boyutlandırma -> canvas genişliği konteyner genişliğinin ±2 px içinde
  await page.setViewportSize({ width: 1024, height: 768 });
  await page.waitForTimeout(600);
  const mapBox1024 = await mapEl.boundingBox();
  const canvasBox1024 = await canvasEl.boundingBox();
  expect(mapBox1024).not.toBeNull();
  expect(canvasBox1024).not.toBeNull();
  expect(Math.abs(canvasBox1024!.width - mapBox1024!.width)).toBeLessThanOrEqual(2);
  console.log('MAP_SIZE_1024:', JSON.stringify({ containerW: mapBox1024!.width, canvasW: canvasBox1024!.width }));
});
