import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { expect, it, vi } from 'vitest';
import { mockFetch } from '../test/http';
import { ConsentControls } from './ConsentControls';
import { publishedPage } from './measurement';

it('waits for the Google CMP, checks analytics and ad purposes separately, and never duplicates slots', async () => {
  document.head.innerHTML = '<link rel="canonical" href="https://example.test/en/recipes/first">';
  document.body.innerHTML = '<main class="publication"><aside hidden data-placement="recipe"></aside></main>';
  publishedPage();
  mockFetch({
    'GET /publication.json': { cmp: 'google', analytics: 'G-TEST',
      ads: { enabled: true, client: 'ca-pub-0000000000000000', slots: { recipe: '12345' } } },
  });
  render(<ConsentControls />);
  await waitFor(() => expect(window.googlefc?.callbackQueue).toHaveLength(1));
  expect(screen.queryByRole('region')).toBeNull();
  expect(document.scripts).toHaveLength(0);
  const cmp = window.googlefc!;
  const update = () => act(() => cmp.callbackQueue![0].CONSENT_MODE_DATA_READY());
  const consent = { analyticsStoragePurposeConsentStatus: 0, adStoragePurposeConsentStatus: 1,
    adUserDataPurposeConsentStatus: 1, adPersonalizationPurposeConsentStatus: 2 };
  cmp.getGoogleConsentModeValues = () => consent;
  cmp.showRevocationMessage = vi.fn();
  update();
  expect(document.scripts).toHaveLength(0);
  fireEvent.click(screen.getByRole('button'));
  expect(cmp.showRevocationMessage).toHaveBeenCalledOnce();
  consent.analyticsStoragePurposeConsentStatus = 1;
  update();
  expect(document.scripts).toHaveLength(1);
  expect(document.scripts[0].src).toContain('gtag/js?id=G-TEST');
  expect(document.querySelector('aside')).toHaveAttribute('hidden');
  consent.adPersonalizationPurposeConsentStatus = 1;
  update();
  update();
  expect(document.scripts).toHaveLength(2);
  expect(document.scripts[1].src).toBe('https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js?client=ca-pub-0000000000000000');
  expect(document.scripts[1].async).toBe(true);
  expect(document.scripts[1].crossOrigin).toBe('anonymous');
  expect(document.querySelectorAll('ins.adsbygoogle')).toHaveLength(1);
  expect(window.adsbygoogle).toHaveLength(1);
  vi.unstubAllGlobals();
});
