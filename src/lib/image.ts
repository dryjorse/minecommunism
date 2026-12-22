export const ICON_SIZE = 64;

/** Any picture the browser can open → a 64×64 PNG with a transparent background, base64 without the data: prefix. */
export async function toIcon(file: Blob): Promise<string> {
  let bmp: ImageBitmap;
  try {
    bmp = await createImageBitmap(file);
  } catch {
    throw new Error('Это не картинка, или её формат не поддерживается. Подойдут PNG, JPG, WebP и GIF.');
  }
  const k = ICON_SIZE / Math.max(bmp.width, bmp.height);
  const w = Math.max(1, Math.round(bmp.width * k)), h = Math.max(1, Math.round(bmp.height * k));
  const canvas = document.createElement('canvas');
  canvas.width = canvas.height = ICON_SIZE;
  const c = canvas.getContext('2d')!;
  // small pixel art (16×16 and so on) is enlarged without blur; big pictures are shrunk smoothly
  c.imageSmoothingEnabled = k < 1;
  c.imageSmoothingQuality = 'high';
  c.drawImage(bmp, Math.floor((ICON_SIZE - w) / 2), Math.floor((ICON_SIZE - h) / 2), w, h);
  bmp.close();
  return canvas.toDataURL('image/png').split(',')[1];
}
