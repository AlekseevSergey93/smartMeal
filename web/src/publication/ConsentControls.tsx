import { useEffect, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { currentLanguage } from '../i18n';
import { connectGoogleCmp, type Ads } from './googleCmp';
import { setStatistics } from './measurement';

type Settings = { cmp: 'local' | 'google'; analytics: string; ads?: Ads };
type Choice = { version: number; stream: string; language: string; time: number; allow: boolean };

const KEY = 'smartmeal.analytics-consent';
const VERSION = 1;
const DAY = 86_400_000;
const LIFETIME = 180 * DAY;

function readChoice(stream: string): Choice | null {
  try {
    const saved: Choice = JSON.parse(localStorage.getItem(KEY) ?? 'null');
    if (saved?.version === VERSION && saved.stream === stream && typeof saved.allow === 'boolean'
        && ['ru', 'en'].includes(saved.language) && Number.isFinite(saved.time)
        && saved.time <= Date.now() && Date.now() - saved.time < LIFETIME) return saved;
  } catch { /* No valid consent if storage is unavailable or corrupt. */ }
  return null;
}

function LocalChoice({ stream }: { stream: string }) {
  const { t } = useTranslation();
  const [choice, setChoice] = useState(() => readChoice(stream));
  const [open, setOpen] = useState(!choice);
  const settings = useRef<HTMLButtonElement>(null);
  const panel = useRef<HTMLElement>(null);
  const openedByUser = useRef(false);
  useEffect(() => {
    if (open && openedByUser.current) panel.current?.focus();
  }, [open]);

  useEffect(() => {
    setStatistics(stream, choice?.allow === true);
    if (!choice) return;
    // Timers are limited to 2^31-1 ms. Recheck after suspended tabs resume.
    let timer: number;
    const schedule = () => {
      const remaining = choice.time + LIFETIME - Date.now();
      if (remaining <= 0) {
        setChoice(null);
        setOpen(true);
      } else timer = window.setTimeout(schedule, Math.min(remaining, 20 * DAY));
    };
    schedule();
    return () => clearTimeout(timer);
  }, [stream, choice]);

  useEffect(() => {
    const sync = () => {
      const saved = readChoice(stream);
      setChoice(saved);
      setOpen(!saved);
    };
    const storage = (e: StorageEvent) => { if (!e.key || e.key === KEY) sync(); };
    window.addEventListener('storage', storage);
    window.addEventListener('pageshow', sync);
    return () => {
      window.removeEventListener('storage', storage);
      window.removeEventListener('pageshow', sync);
    };
  }, [stream]);

  function close() {
    setOpen(false);
    if (openedByUser.current) settings.current?.focus();
    openedByUser.current = false;
  }

  function choose(allow: boolean) {
    const next = { version: VERSION, stream, language: currentLanguage(), time: Date.now(), allow };
    try {
      localStorage.setItem(KEY, JSON.stringify(next));
    } catch {
      // Retain the choice in memory only. Don't restore an old grant after a failed write.
      try { localStorage.removeItem(KEY); } catch { /* Storage is disabled. */ }
    }
    setChoice(next);
    close();
  }

  return <>
    <button type="button" ref={settings} className="link" aria-expanded={open}
            onClick={() => { openedByUser.current = true; setOpen(true); panel.current?.focus(); }}>
      {t('consent.settings')}
    </button>
    {open && <section className="analytics-choice" role="region" aria-labelledby="consent-title"
                      ref={panel} tabIndex={-1} onKeyDown={e => { if (e.key === 'Escape') close(); }}>
      <div className="row spread">
        <h2 id="consent-title">{t('consent.title')}</h2>
        <button type="button" className="link" onClick={close} aria-label={t('common.close')}>×</button>
      </div>
      {choice && <p><strong>{t(choice.allow ? 'consent.enabled' : 'consent.disabled')}</strong></p>}
      <p>{t('consent.text')}</p>
      <p>{t('consent.choice')}</p>
      <div className="row small">
        <a href={'/' + currentLanguage() + '/privacy'} target="_blank" rel="noreferrer">{t('consent.privacy')}</a>
        <a href="https://policies.google.com/technologies/partner-sites" target="_blank"
           rel="noreferrer">{t('consent.google')}</a>
      </div>
      <div className="choice-buttons">
        <button type="button" onClick={() => choose(false)}>{t('consent.decline')}</button>
        <button type="button" onClick={() => choose(true)}>{t('consent.accept')}</button>
      </div>
    </section>}
  </>;
}

// Both the React app and generated documents use the same origin and choice.
export function ConsentControls() {
  const { t } = useTranslation();
  const [config, setConfig] = useState<Settings>();
  const [googleReady, setGoogleReady] = useState(false);
  useEffect(() => {
    const controller = new AbortController();
    fetch('/publication.json', { cache: 'no-store', signal: controller.signal })
      .then(response => response.ok ? response.json() : null)
      .then(settings => { if (settings && !controller.signal.aborted) setConfig(settings); })
      .catch(() => { /* Optional configuration must not interrupt the site. */ });
    return () => controller.abort();
  }, []);

  useEffect(() => {
    if (config?.cmp === 'google') {
      return connectGoogleCmp(config.analytics, config.ads, () => setGoogleReady(true));
    }
  }, [config]);

  if (config?.cmp === 'local' && typeof config.analytics === 'string' && /^G-[A-Z0-9]+$/.test(config.analytics)) {
    return <LocalChoice stream={config.analytics} />;
  }
  if (googleReady) return <button type="button" className="link" onClick={() => window.googlefc?.showRevocationMessage?.()}>
    {t('consent.settings')}
  </button>;
  return null;
}
