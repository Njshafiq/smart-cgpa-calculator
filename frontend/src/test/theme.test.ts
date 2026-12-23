// Dark theme logic tests (run via jiti like the other frontend tests).
import { resolveInitialTheme, nextTheme, THEME_STORAGE_KEY } from '../utils/theme';

let passed = 0;
let failed = 0;
function check(name: string, cond: boolean) {
  if (cond) {
    passed++;
    console.log(`ok - ${name}`);
  } else {
    failed++;
    console.error(`FAIL - ${name}`);
  }
}

check('stored dark wins over light system', resolveInitialTheme('dark', false) === 'dark');
check('stored light wins over dark system', resolveInitialTheme('light', true) === 'light');
check('no stored + dark system -> dark', resolveInitialTheme(null, true) === 'dark');
check('no stored + light system -> light', resolveInitialTheme(null, false) === 'light');
check('invalid stored falls back to system dark', resolveInitialTheme('blue', true) === 'dark');
check('invalid stored falls back to system light', resolveInitialTheme('', false) === 'light');
check('toggle dark -> light', nextTheme('dark') === 'light');
check('toggle light -> dark', nextTheme('light') === 'dark');
check('storage key stable', THEME_STORAGE_KEY === 'smart-cgpa-theme');

console.log(`theme tests: ${passed} passed, ${failed} failed`);
if (failed > 0) process.exit(1);
