import { setStatistics } from './measurement';

export type Ads = { enabled: boolean; client: string; slots: Record<string, string> };

interface ConsentModeValues {
  analyticsStoragePurposeConsentStatus: number;
  adStoragePurposeConsentStatus: number;
  adUserDataPurposeConsentStatus: number;
  adPersonalizationPurposeConsentStatus: number;
}

declare global {
  interface Window {
    googlefc?: {
      callbackQueue?: { CONSENT_MODE_DATA_READY: () => void }[];
      getGoogleConsentModeValues?(): ConsentModeValues;
      showRevocationMessage?(): void;
    };
    adsbygoogle?: object[];
  }
}

// The Google Privacy & messaging tag must be provided separately at ad launch.
// A local analytics choice is never used as an advertising signal.
export function connectGoogleCmp(analytics: string, ads: Ads | undefined, ready: () => void) {
  const cmp = (window.googlefc ??= {});
  let active = true;
  let advertising = false;
  const apply = () => {
    if (!active) return;
    const values = window.googlefc?.getGoogleConsentModeValues?.();
    if (window.googlefc?.showRevocationMessage) ready();
    // googlefc.ConsentModePurposeStatusEnum.GRANTED = 1. Unknown, not applicable
    // and unconfigured purposes all stay off.
    setStatistics(analytics, values?.analyticsStoragePurposeConsentStatus === 1);
    const permission = values?.adStoragePurposeConsentStatus === 1
      && values.adUserDataPurposeConsentStatus === 1 && values.adPersonalizationPurposeConsentStatus === 1;
    if (advertising && !permission) location.reload();
    if (!advertising && permission && ads?.enabled === true) advertising = showAds(ads);
  };
  (cmp.callbackQueue ??= []).push({ CONSENT_MODE_DATA_READY: apply });
  return () => { active = false; };
}

function showAds(ads: Ads) {
  const placements = document.querySelectorAll<HTMLElement>('main.publication [data-placement]');
  if (!/^ca-pub-\d{16}$/.test(ads.client)) return false;
  let started = false;
  for (const container of placements) {
    const slot = ads.slots?.[container.dataset.placement!];
    if (!/^\d+$/.test(slot)) continue;
    if (!started) {
      started = true;
      const script = document.createElement('script');
      script.async = true;
      script.crossOrigin = 'anonymous';
      script.src = 'https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js?client=' + ads.client;
      document.head.append(script);
    }
    const ad = document.createElement('ins');
    ad.className = 'adsbygoogle';
    ad.style.display = 'block';
    Object.assign(ad.dataset, { adClient: ads.client, adSlot: slot, adFormat: 'auto', fullWidthResponsive: 'true' });
    container.hidden = false;
    container.append(ad);
    (window.adsbygoogle ??= []).push({});
  }
  return started;
}
