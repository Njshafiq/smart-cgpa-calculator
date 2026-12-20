import { scaledDimensions, isCompressibleImage, MAX_UPLOAD_LONGEST_SIDE } from '../utils/imageCompress';

console.log('--- Running Image Compress Tests ---');
let passed = 0;
function assert(cond: boolean, msg: string) {
  if (!cond) throw new Error(`Assertion failed: ${msg}`);
  passed++;
}

// Large phone photo scales to cap, aspect preserved
const a = scaledDimensions(4000, 3000);
assert(a.scaled && a.width === MAX_UPLOAD_LONGEST_SIDE && a.height === 1350, '4000x3000 -> 1800x1350');
// Portrait
const b = scaledDimensions(3000, 4000);
assert(b.scaled && b.height === 1800 && b.width === 1350, '3000x4000 -> 1350x1800');
// Already small: untouched
const c = scaledDimensions(1200, 900);
assert(!c.scaled && c.width === 1200 && c.height === 900, 'small image unchanged');
// Exactly at cap: untouched
assert(!scaledDimensions(1800, 1000).scaled, 'at-cap unchanged');
// Degenerate dims safe
assert(!scaledDimensions(0, 0).scaled, 'zero dims safe');

// Only jpeg/png compressible; PDF untouched
assert(isCompressibleImage({ type: 'image/jpeg' }), 'jpeg compressible');
assert(isCompressibleImage({ type: 'image/png' }), 'png compressible');
assert(!isCompressibleImage({ type: 'application/pdf' }), 'pdf not compressible');

console.log(`Image compress tests passed: ${passed}`);
