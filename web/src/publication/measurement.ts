type Settings = {
  cmp?: string;
  analytics?: string;
  ads?: { enabled: boolean; client: string; slots: Record<string, string> };
};
declare global {
  interface Window {
    Cookiebot?: { consent: { statistics: boolean; marketing: boolean }; renew(): void };
    dataLayer?: IArguments[];
    adsbygoogle?: object[];
  }
}

function script(src: string, attrs: Record<string, string> = {}) {
  const element = document.createElement('script');
  element.async = true;
  for (const [key, value] of Object.entries(attrs)) element.setAttribute(key, value);
  element.src = src;
  document.head.append(element);
}

let measuring = false;
let advertising = false;
let initialized = false;
function gtag(..._args: unknown[]) {
  (window.dataLayer ??= []).push(arguments);
}
export function event(name: 'change_servings' | 'open_planner' | 'sign_up') {
  if (measuring && window.Cookiebot?.consent.statistics) gtag('event', name);
}

function showAds(ads: NonNullable<Settings['ads']>) {
  const placements = document.querySelectorAll<HTMLElement>('[data-placement]');
  if (!placements.length || !/^ca-pub-\d{16}$/.test(ads.client)) return;
  for (const container of placements) {
    const slot = ads.slots?.[container.dataset.placement!];
    if (!/^\d+$/.test(slot)) continue;
    if (!advertising) {
      advertising = true;
      script('https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js?client=' + ads.client,
        { crossorigin: 'anonymous' });
    }
    const ad = document.createElement('ins');
    ad.className = 'adsbygoogle';
    ad.style.display = 'block';
    Object.assign(ad.dataset, { adClient: ads.client, adSlot: slot, adFormat: 'auto', fullWidthResponsive: 'true' });
    container.hidden = false;
    container.append(ad);
    (window.adsbygoogle ??= []).push({});
  }
}

// Only a public HTML document may have ad placements. Never enable ads in the SPA.
export async function connect(publicPage: boolean) {
  if (initialized) return;
  initialized = true;
  try {
    const response = await fetch('/publication.json', { cache: 'no-store' });
    if (!response.ok) return;
    const { cmp, analytics, ads }: Settings = await response.json();
    if (!cmp || !/^[a-f0-9-]{36}$/i.test(cmp)) return;
    const apply = () => {
      const consent = window.Cookiebot?.consent;
      if (!consent) return;
      if ((measuring && !consent.statistics) || (advertising && !consent.marketing)) {
        location.reload();
        return;
      }
      if (!measuring && consent.statistics && analytics && /^G-[A-Z0-9]+$/.test(analytics)) {
        measuring = true;
        gtag('consent', 'default', { analytics_storage: 'granted', ad_storage: 'denied',
          ad_user_data: 'denied', ad_personalization: 'denied' });
        gtag('js', new Date());
        gtag('config', analytics, { send_page_view: publicPage, allow_google_signals: false,
          allow_ad_personalization_signals: false });
        script('https://www.googletagmanager.com/gtag/js?id=' + analytics);
      }
      if (publicPage && !advertising && ads?.enabled === true && consent.marketing) showAds(ads);
    };
    for (const type of ['CookiebotOnConsentReady', 'CookiebotOnAccept', 'CookiebotOnDecline']) {
      window.addEventListener(type, apply);
    }
    const button = document.getElementById('consent');
    if (button) {
      button.hidden = false;
      button.onclick = () => window.Cookiebot?.renew();
    }
    script('https://consent.cookiebot.com/uc.js', { id: 'Cookiebot', 'data-cbid': cmp, 'data-framework': 'TCF' });
  } catch { /* Optional configuration must not interrupt the recipe or sign-up flow. */ }
}
