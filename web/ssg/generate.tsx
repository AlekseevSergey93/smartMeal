import { createHash, randomUUID } from 'node:crypto';
import { createReadStream, existsSync, readFileSync, writeFileSync, mkdirSync, linkSync, renameSync,
  symlinkSync, readlinkSync, rmSync, cpSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { createInterface } from 'node:readline';
import type { Locale, RecipeDetails } from '../src/api/types';
import i18n from '../src/i18n';
import { Cards, groups, infoPage, recipePage, renderPage, type Card } from './pages';

const [input, output, dist, base, contact] = process.argv.slice(2);
if (!contact || !/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(contact) || new URL(base).origin !== base || !base.startsWith('https://')) {
  throw Error('Usage: node generate.cjs snapshot.jsonl output dist https://host contact@email.domain');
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
  const match = path.match(/^\/(ru|en)\/recipes\/[a-z0-9-]+-([a-f0-9-]{36})$/);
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

async function* snapshot() {
  const stream = createReadStream(input);
  const lines = createInterface({ input: stream, crlfDelay: Infinity });
  for await (const line of lines) {
    const r: RecipeDetails = JSON.parse(line);
    if (!/^[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}$/.test(r.id)
        || (r.locale !== 'en' && r.locale !== 'ru') || r.status !== 'ACTIVE' || r.duplicateOf
        || !r.title.trim() || !r.imageUrl?.startsWith('/media/') || !r.ingredients.length
        || !r.steps.length || r.steps.some(s => !s.text.trim())
        || groups(r, r.locale).some(g => !/^\/(en|ru)\/(category|cuisine)\/[a-z_0-9]+$/.test(g.path))) {
      throw Error('Invalid publication record ' + r.id);
    }
    yield { r, lang: r.locale, line } as const;
  }
}

function page(path: string, feed: string, digest: string, render: () => Parameters<typeof renderPage>[0]) {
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

function sitemaps() {
  const xml = '<?xml version="1.0" encoding="UTF-8"?>\n';
  const ns = ' xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">';
  const parts: string[] = [];
  for (const [feed, paths] of feeds) {
    for (let start = 0; start < paths.length; start += 40000) {
      const name = '/sitemap-' + feed + '-' + (1 + start / 40000) + '.xml';
      const urls = paths.slice(start, start + 40000).map(path => '<url><loc>' + base + path + '</loc></url>');
      const content = xml + '<urlset' + ns + urls.join('\n') + '</urlset>';
      if (Buffer.byteLength(content) > 52428800) throw Error('Oversized sitemap');
      file(name, content);
      parts.push('<sitemap><loc>' + base + name + '</loc></sitemap>');
    }
  }
  file('/sitemap.xml', xml + '<sitemapindex' + ns + parts.join('\n') + '</sitemapindex>');
  file('/robots.txt', 'User-agent: *\nAllow: /\nSitemap: ' + base + '/sitemap.xml\n');
}

async function generate() {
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
    const all = { name: lang === 'ru' ? 'Рецепты' : 'Recipes', path: '/' + lang + '/recipes' };
    for (const group of [all, ...groups(card, lang)]) {
      if (!listings.has(group.path)) listings.set(group.path, { name: group.name, items: [] });
      listings.get(group.path)!.items.push(card);
    }
  }
  if (!cards.size) throw Error('Empty publication');
  mkdirSync(stage, { recursive: true });
  cpSync(join(dist, 'assets'), join(stage, 'assets'), { recursive: true });
  const switchLanguage = async (lang: Locale) => {
    if (i18n.language !== lang) await i18n.changeLanguage(lang);
  };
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
    for (const type of ['privacy', 'about'] as const) {
      const info = infoPage(lang, type, contact, langs.map(l => '/' + l + '/' + type));
      page(info.path, 'catalog-' + lang, hash(template + contact + langs.join()), () => info);
    }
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
  sitemaps();
  file('/hashes.json', JSON.stringify(hashes));
  const backup = join(root, 'previous');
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
