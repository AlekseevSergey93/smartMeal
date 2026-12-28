// Only the public HTML and catalog routes produce page views. The two other
// contexts allow successful actions, without exposing the current private URL.
type Page = { path: string; view: boolean; title: string };
type Action = 'change_servings' | 'open_planner' | 'sign_up' | 'generate_meal_plan'
  | 'confirm_meal_plan' | 'shopping_list_ready';

declare global {
  interface Window {
    dataLayer?: IArguments[];
    [key: `ga-disable-${string}`]: boolean | undefined;
  }
}

let page: Page | undefined;
let allowed = false;
let stream = '';
let loaded = false;
let lastView = '';

function gtag(..._args: unknown[]) {
  (window.dataLayer ??= []).push(arguments);
}

function referrerOrigin() {
  // A referrer can contain the previous search, a private ID, or a token.
  try {
    const url = new URL(document.referrer);
    return /^https?:$/.test(url.protocol) ? url.origin : '';
  } catch {
    return '';
  }
}

function sync() {
  if (!stream) return;
  window[`ga-disable-${stream}`] = !allowed || !page;
  if (!allowed || !page) return;

  // Set safe defaults *before* config, including for automatic GA events.
  if (!loaded) {
    gtag('consent', 'default', { analytics_storage: 'denied', ad_storage: 'denied',
      ad_user_data: 'denied', ad_personalization: 'denied' });
    gtag('consent', 'update', { analytics_storage: 'granted' });
    gtag('js', new Date());
  }
  gtag('set', { page_location: location.origin + page.path, page_title: page.title, page_referrer: referrerOrigin() });
  if (!loaded) {
    loaded = true;
    gtag('config', stream, { send_page_view: false, allow_google_signals: false,
      allow_ad_personalization_signals: false, cookie_domain: 'none', cookie_expires: 180 * 86400,
      cookie_update: false });
    const script = document.createElement('script');
    script.async = true;
    script.referrerPolicy = 'no-referrer';
    script.src = 'https://www.googletagmanager.com/gtag/js?id=' + stream;
    document.head.append(script);
  }
  if (page.view && lastView !== page.path) {
    lastView = page.path;
    gtag('event', 'page_view');
  }
}

export function setStatistics(id: string, grant: boolean) {
  if (typeof id !== 'string' || !/^G-[A-Z0-9]+$/.test(id) || (stream && stream !== id)) return;
  stream = id;
  if (allowed === grant) return;
  allowed = grant;
  if (!grant) {
    window[`ga-disable-${id}`] = true;
    if (loaded) gtag('consent', 'update', { analytics_storage: 'denied' });
    try {
      for (const name of ['_ga', '_ga_' + id.slice(2)]) {
        document.cookie = name + '=; Max-Age=0; Path=/; SameSite=Lax';
      }
    } catch { /* The browser may have blocked cookies. Tracking is already disabled. */ }
    return;
  }
  if (loaded) gtag('consent', 'update', { analytics_storage: 'granted' });
  sync();
}

function visit(next?: Page) {
  if (page?.path === next?.path) return;
  page = next;
  lastView = '';
  sync();
}

export function publishedPage() {
  const canonical = document.querySelector<HTMLLinkElement>('link[rel=canonical]');
  if (canonical) visit({ path: new URL(canonical.href).pathname, view: true, title: document.title });
}

export function appPage(pathname: string) {
  if (pathname === '/recipes') visit({ path: '/recipes', view: true, title: 'SmartMeal' });
  else if (pathname === '/register') visit({ path: '/register', view: false, title: 'SmartMeal' });
  else if (/^\/plans(\/[^/]+)?$/.test(pathname)) visit({ path: '/plans', view: false, title: 'SmartMeal' });
  else visit();
}

// Called only after the lookup for an existing static version has finished.
export function appRecipe(id: string) {
  if (/^[a-f0-9-]{36}$/.test(id)) visit({ path: '/recipes/' + id, view: true, title: 'SmartMeal' });
}

export function event(name: Action) {
  if (!allowed || !page || !loaded) return false;
  gtag('event', name);
  return true;
}
