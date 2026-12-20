/**
 * Client-side image downscale before upload (round 7 speed-up).
 *
 * Phone photos are often 3000-4000px / several MB. The backend caps its
 * working image at 1800px and the Vision image at 1600px anyway, so
 * uploading full size only costs upload time on mobile data plus decode
 * time/memory on the 0.15-CPU backend. Downscaling to <=1800px JPEG
 * (q0.85) in the browser keeps OCR/Vision quality (backend never uses
 * more) while shrinking the payload a lot.
 *
 * Safety: PDFs and non-images pass through unchanged; any failure
 * (decode/canvas/encode) returns the original file; if the compressed
 * result is not smaller, the original is kept.
 */

export const MAX_UPLOAD_LONGEST_SIDE = 1800;
export const UPLOAD_JPEG_QUALITY = 0.85;

export function scaledDimensions(
  width: number,
  height: number,
  maxLongestSide: number = MAX_UPLOAD_LONGEST_SIDE
): { width: number; height: number; scaled: boolean } {
  const longest = Math.max(width, height);
  if (!width || !height || longest <= maxLongestSide) {
    return { width, height, scaled: false };
  }
  const ratio = maxLongestSide / longest;
  return {
    width: Math.max(1, Math.round(width * ratio)),
    height: Math.max(1, Math.round(height * ratio)),
    scaled: true,
  };
}

export function isCompressibleImage(file: { type: string }): boolean {
  return file.type === 'image/jpeg' || file.type === 'image/jpg' || file.type === 'image/png';
}

export async function compressImageForUpload(file: File): Promise<File> {
  if (!isCompressibleImage(file)) return file;
  try {
    const bitmap = await createImageBitmap(file);
    const { width, height, scaled } = scaledDimensions(bitmap.width, bitmap.height);
    // Already small enough and already JPEG: nothing to gain.
    if (!scaled && file.type !== 'image/png') {
      bitmap.close?.();
      return file;
    }
    const canvas = document.createElement('canvas');
    canvas.width = width;
    canvas.height = height;
    const ctx = canvas.getContext('2d');
    if (!ctx) {
      bitmap.close?.();
      return file;
    }
    // White background so transparent PNGs don't turn black as JPEG.
    ctx.fillStyle = '#ffffff';
    ctx.fillRect(0, 0, width, height);
    ctx.drawImage(bitmap, 0, 0, width, height);
    bitmap.close?.();
    const blob = await new Promise<Blob | null>((resolve) =>
      canvas.toBlob(resolve, 'image/jpeg', UPLOAD_JPEG_QUALITY)
    );
    if (!blob || blob.size >= file.size) return file;
    const name = file.name.replace(/\.(png|jpe?g)$/i, '') + '.jpg';
    return new File([blob], name, { type: 'image/jpeg', lastModified: file.lastModified });
  } catch {
    return file;
  }
}
