import { defineConfig, devices } from '@playwright/test';

export default defineConfig({
  fullyParallel: true,
  workers: 4,
  testDir: 'tests',
  outputDir: '/tmp/test-results',
  reporter: 'list',
  use: { baseURL: 'http://localhost/' },
  projects: [
    { name: 'chromium', use: devices['Desktop Chrome'] },
    { name: 'firefox', grep: /@every-browser/, use: devices['Desktop Firefox'] },
    { name: 'webkit', grep: /@every-browser/, use: { ...devices['Desktop Safari'], timezoneId: 'Pacific/Auckland' } },
  ],
});
