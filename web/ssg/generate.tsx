import { createHash, randomUUID } from 'node:crypto';
import { createReadStream, existsSync, readFileSync, writeFileSync, mkdirSync, linkSync, renameSync,
  symlinkSync, readlinkSync, rmSync, cpSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import type { Locale, RecipeDetails } from '../src/api/types';
import i18n, { LANGUAGES } from '../src/i18n';
import { Cards, groups, infoPage, recipePage, renderPage, type Card } from './pages';
import { writeSitemaps } from './sitemaps';

const [input, output, dist, base, contact] = process.argv.slice(2);
if (!contact || !/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(contact) || new URL(base).origin !== base || !base.startsWith('https://')) {
  throw Error('Usage: node generate.cjs (snapshot.jsonl | --privacy-only) output dist https://host contact@email.domain');
}
const privacyOnly = input === '--privacy-only';
const expected = process.env.SMARTMEAL_EXPECT_PAIRS;
if (expected !== undefined && !/^\d+$/.test(expected)) throw Error('Invalid pair count');
function supported(value: string): value is Locale {
  return LANGUAGES.some(lang => lang === value);
}
const started = Date.now();
const root = resolve(output);
const current = join(root, 'current');
const version = 'release-' + randomUUID();
const stage = join(root, version);
const manifest = JSON.parse(readFileSync(join(dist, '.vite/manifest.json'), 'utf8'));
const script: string = manifest['src/publication/client.tsx'].file;
const css: string[] = manifest['index.html'].css;
if (!script || !css?.length) throw Error('Missing publication assets');
const hash = (value: string | Buffer) => createHash('sha256').update(value).digest('hex');
const template = hash(readFileSync(process.argv[1])) + base + script + css.join();
const previous: Record<string, string> = existsSync(current)
  ? JSON.parse(readFileSync(join(current, 'hashes.json'), 'utf8')) : {};
// Keep indexed URLs when an editor changes the translated title.
const existing = new Map<string, string>();
for (const path of Object.keys(previous)) {
  const match = path.match(/^\/([a-z]{2})\/recipes\/[a-z0-9-]+-([a-f0-9-]{36})$/);
  if (match) existing.set(match[1] + '/' + match[2], path);
}
const hashes: Record<string, string> = {};
const cards = new Map<string, Card>();
const listings = new Map<string, { name: string; items: Card[] }>();
const feeds = new Map<string, string[]>();
const languages = new Set<Locale>();
let reused = 0;
const key = (lang: string, id: string) => lang + '/' + id;
const pagePath = (path: string, page: number) => page ? path + '/page/' + (page + 1) : path;
const size = 24;
const file = (path: string, data: string) => {
  const target = join(stage, path);
  mkdirSync(dirname(target), { recursive: true });
  writeFileSync(target, data);
};

// JSONL uses LF or CRLF. U+2028 and U+2029 inside recipe text are valid JSON,
// but node:readline treats them as additional record boundaries.
async function* lines() {
  let rest = '';
  for await (const chunk of createReadStream(input, { encoding: 'utf8' })) {
    const records = (rest + chunk).split('\n');
    rest = records.pop()!;
    for (const record of records) yield record.replace(/\r$/, '');
  }
  if (rest) yield rest;
}

async function* snapshot() {
  for await (const line of lines()) {
    const r: RecipeDetails = JSON.parse(line);
    if (!/^[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}$/.test(r.id)
        || !supported(r.locale) || r.status !== 'ACTIVE' || r.duplicateOf
        || !r.title.trim() || !r.imageUrl?.startsWith('/media/') || !r.ingredients.length
        || !r.steps.length || r.steps.some(s => !s.text.trim())
        || groups(r, r.locale).some(g => !/^\/[a-z]{2}\/(category|cuisine)\/[a-z_0-9]+$/.test(g.path))) {
      throw Error('Invalid publication record ' + r.id);
    }
    yield { r, lang: r.locale, line } as const;
  }
}

function page(path: string, feed: string, digest: string, render: () => Parameters<typeof renderPage>[0]) {
  if (Object.hasOwn(hashes, path)) throw Error('Duplicate page ' + path);
  const fileName = path + '.html';
  if (!feeds.has(feed)) feeds.set(feed, []);
  feeds.get(feed)!.push(path);
  hashes[path] = digest;
  if (previous[path] === digest && existsSync(join(current, fileName))) {
    mkdirSync(dirname(join(stage, fileName)), { recursive: true });
    linkSync(join(current, fileName), join(stage, fileName));
    reused++;
  } else {
    file(fileName, renderPage(render(), base, script, css));
  }
}

async function switchLanguage(lang: Locale) {
  if (i18n.language !== lang) await i18n.changeLanguage(lang);
}

async function generateCatalog() {
  // First pass keeps only navigation data in memory. Freeze slugs at first publication.
  for await (const { r, lang } of snapshot()) {
    const { id, title, imageUrl, photoCredit, category, cuisine } = r;
    if (cards.has(key(lang, id))) throw Error('Duplicate recipe ' + id);
    const english = title.normalize('NFKD').replace(/\p{Mark}/gu, '');
    const label = lang === 'en' && /[a-z]/i.test(english) ? english : r.code.replace(/_\d+$/, '');
    const slug = label.toLowerCase().replace(/[^a-z0-9]+/g, '-').slice(0, 72).replace(/^-|-$/g, '') || 'recipe';
    const path = existing.get(key(lang, id)) ?? ('/' + lang + '/recipes/' + slug + '-' + id);
    const card = { id, title, imageUrl, photoCredit, category, cuisine, lang, path };
    cards.set(key(lang, id), card);
    languages.add(lang);
    const all = { name: i18n.t('catalog.title', { lng: lang }), path: '/' + lang + '/recipes' };
    for (const group of [all, ...groups(card, lang)]) {
      if (!listings.has(group.path)) listings.set(group.path, { name: group.name, items: [] });
      listings.get(group.path)!.items.push(card);
    }
  }
  if (!cards.size) throw Error('Empty publication');
  if (expected !== undefined) {
    for (const [id, path] of existing) {
      if (cards.get(id)?.path !== path) throw Error('Published URL would disappear ' + path);
    }
    if (Number(expected) > 0) {
      const ids = new Set(Array.from(cards.values(), c => c.id));
      if (ids.size !== Number(expected)) throw Error('Expected ' + expected + ' recipes, found ' + ids.size);
      for (const id of ids) {
        if (!cards.has(key('ru', id)) || !cards.has(key('en', id))) throw Error('Incomplete pair ' + id);
      }
    }
  }
  mkdirSync(stage, { recursive: true });
  cpSync(join(dist, 'assets'), join(stage, 'assets'), { recursive: true });
  const nav = [...listings].filter(([url]) => !url.endsWith('/recipes')).map(([path, g]) => ({ path, name: g.name }));
  const langs = [...languages].sort();
  for (const [path, { name, items }] of listings) {
    const lang = items[0].lang;
    await switchLanguage(lang);
    const filters = nav.filter(g => g.path.startsWith('/' + lang + '/'));
    for (let start = 0; start < items.length; start += size) {
      const index = start / size;
      const slice = items.slice(start, start + size);
      const url = pagePath(path, index);
      const more = items.length > start + size;
      const title = name + (index ? ' · ' + (index + 1) : '');
      const alternates = index ? [] : langs.map(l => '/' + l + path.slice(3)).filter(p => listings.has(p));
      page(url, 'catalog-' + lang, hash(template + JSON.stringify([slice, title, filters, alternates, more])), () => ({
        title, path: url, alternates, description: name + ' · ' + slice.slice(0, 3).map(c => c.title).join(', '),
        children: <>
          <h1>{title}</h1>
          <nav className="row">{filters.map(g => <a className="chip" href={g.path} key={g.path}>{g.name}</a>)}</nav>
          <Cards items={slice} />
          <nav className="pager">
            {index > 0 && <a rel="prev" href={pagePath(path, index - 1)}>{i18n.t('common.prev')}</a>}
            {more && <a rel="next" href={pagePath(path, index + 1)}>{i18n.t('common.next')}</a>}
          </nav>
        </>,
      }));
    }
  }
  for (const lang of langs) {
    await switchLanguage(lang);
    const info = infoPage(lang, 'about', contact, langs.map(l => '/' + l + '/about'));
    page(info.path, 'catalog-' + lang, hash(template + contact + langs.join()), () => info);
    file('/published/' + lang + '.json', 'true');
  }

  let rendered = 0;
  for await (const { r, lang, line } of snapshot()) {
    const card = cards.get(key(lang, r.id))!;
    const alternates = langs.flatMap(l => cards.get(key(l, r.id))?.path ?? []);
    const related = groups(r, lang).flatMap(g => listings.get(g.path)!.items.slice(0, 5))
      .filter((c, i, all) => c.id !== r.id && all.indexOf(c) === i).slice(0, 4);
    await switchLanguage(lang);
    page(card.path, 'recipes-' + lang, hash(template + line + JSON.stringify([alternates, related])),
      () => recipePage(r, card.path, alternates, related));
    file('/published/' + lang + '/' + r.id + '.json', JSON.stringify(card.path));
    rendered++;
  }
  if (rendered !== cards.size) throw Error('Snapshot changed during generation');
  return rendered;
}

async function generate() {
  const backup = join(root, 'previous');
  if (privacyOnly && [current, backup, join(root, 'paused')].some(path => existsSync(path))) {
    throw Error('Generate the initial privacy pages in a fresh directory');
  }
  const rendered = privacyOnly ? 0 : await generateCatalog();
  // Both policy addresses must keep working, even for a single-language catalogue.
  const policies = LANGUAGES.map(l => '/' + l + '/privacy');
  for (const lang of LANGUAGES) {
    await switchLanguage(lang);
    const info = infoPage(lang, 'privacy', contact, policies);
    page(info.path, 'catalog-' + lang, hash(template + contact + policies.join()), () => info);
  }
  if (!privacyOnly) {
    writeSitemaps(base, feeds, file);
    linkSync(join(stage, 'sitemap.xml'), join(stage, 'roadmax.xml'));
  }
  file('/hashes.json', JSON.stringify(hashes));
  if (privacyOnly) {
    file('/privacy-only', 'true');
    // Create once, never replace a concurrent publication.
    symlinkSync(version, current);
    return;
  }
  if (process.env.SMARTMEAL_STAGE_ONLY === '1') {
    // The operator verifies files and sitemaps before switching the public symlink.
    console.log(JSON.stringify({ version, recipes: rendered, pages: Object.keys(hashes).length, reused,
      milliseconds: Date.now() - started, maxRSSKiB: process.resourceUsage().maxRSS }));
    return;
  }
  const obsolete = existsSync(backup) ? readlinkSync(backup) : null;
  const old = existsSync(current) ? readlinkSync(current) : null;
  if (old) {
    symlinkSync(old, stage + '.previous');
    renameSync(stage + '.previous', join(root, 'previous'));
  }
  symlinkSync(version, stage + '.new');
  renameSync(stage + '.new', current);
  // Only prune the superseded backup, after the new site is live.
  if (obsolete && obsolete !== old && /^release-[a-f0-9-]{36}$/.test(obsolete)) {
    try { rmSync(join(root, obsolete), { recursive: true }); }
    catch (error) { console.warn('Could not prune old backup', error); }
  }
  console.log({ version, recipes: rendered, pages: Object.keys(hashes).length, reused,
    milliseconds: Date.now() - started, maxRSSKiB: process.resourceUsage().maxRSS });
}

generate().catch(error => {
  if (!existsSync(current) || readlinkSync(current) !== version) rmSync(stage, { recursive: true, force: true });
  console.error(error);
  process.exitCode = 1;
});
