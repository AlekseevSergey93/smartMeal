import { strict as assert } from 'node:assert';
import { execFileSync } from 'node:child_process';
import { mkdtempSync, writeFileSync, readFileSync, readlinkSync, readdirSync, statSync, existsSync, rmSync } from 'node:fs';
import { join } from 'node:path';
import { tmpdir } from 'node:os';
import { JSDOM } from 'jsdom';
import { writeSitemaps } from './sitemaps.ts';

const dir = mkdtempSync(join(tmpdir(), 'smartmeal-publication-'));
const input = join(dir, 'snapshot.jsonl');
const current = join(dir, 'current');
const text = path => readFileSync(join(current, path), 'utf8');
const generate = (source, contact = 'team@example.org', env = process.env) =>
  execFileSync(process.execPath, ['dist-ssg/generate.cjs', source, dir, 'dist',
    'https://example.org', contact], { stdio: 'pipe', env });
const run = rows => {
  writeFileSync(input, rows.map(row => JSON.stringify(row)).join('\n'));
  generate(input);
};
function checkPolicy(lang) {
  const html = text(lang + '/privacy.html');
  const doc = new JSDOM(html).window.document;
  assert.equal(doc.documentElement.lang, lang);
  assert.equal(doc.querySelector('h1').textContent, lang === 'ru' ? 'Политика конфиденциальности' : 'Privacy policy');
  assert.equal(doc.querySelector('link[rel=canonical]').href, 'https://example.org/' + lang + '/privacy');
  for (const locale of ['en', 'ru']) {
    assert.ok(doc.querySelector('a[href="/' + locale + '/privacy"]'));
    assert.equal(doc.querySelector('link[hreflang="' + locale + '"]').href, 'https://example.org/' + locale + '/privacy');
  }
  assert.ok(doc.querySelector('a[href="mailto:team@example.org"]'));
  assert.ok(doc.querySelector('a.brand[href="/"]'));
  assert.ok(html.includes('Google Analytics') && html.includes('180') && html.includes('smartmeal_refresh'));
  assert.doesNotMatch(html, /cookiebot|googletagmanager|googlesyndication|G-ZBBCR70KVF|publication\.json/i);
  assert.equal(doc.querySelector('script, [src], link[rel=stylesheet], #consent, [data-placement]'), null);
  assert.match(doc.querySelector('meta[http-equiv="Content-Security-Policy"]').content, /default-src 'none'/);
  for (const a of doc.querySelectorAll('a[href^="/"]')) assert.match(a.getAttribute('href'), /^\/(?:[a-z]{2}\/privacy)?$/);
  return html;
}
const recipe = {
  status: 'ACTIVE', code: 'sup_123', title: 'Onion soup', locale: 'en', imageUrl: '/media/soup.webp',
  sourceUrl: 'https://source.example.org/recipes/onion-soup',
  cookTimeMin: 15, category: { code: 'SOUP', name: 'Soup' }, cuisine: { code: 'FRENCH', name: 'French' },
  allergens: [], equipment: [], ingredients: [{ name: 'Onion', quantity: 75, unit: 'G', grams: 75 }],
  steps: [{ number: 1, text: 'Mix \u2028 and \u2029 </script><script>bad()</script>' }],
};
const items = Array.from({ length: 25 }, (_, i) => ({
  ...recipe, id: '00000000-0000-0000-0000-' + String(i).padStart(12, '0'),
}));
const id = items[0].id;
const translation = { ...items[0], locale: 'ru', title: 'Суп', steps: [{ number: 1, text: 'Нарезать лук' }] };
try {
  const future = new Map(['ru', 'en', 'el'].map(lang =>
    ['recipes-' + lang, Array.from({ length: 60_000 }, (_, i) => '/' + lang + '/recipes/example-' + i)]));
  const files = new Map();
  writeSitemaps('https://example.org', future, (name, data) => files.set(name, data));
  assert.equal(files.get('/sitemap.xml').match(/<sitemap>/g).length, 6);
  for (const [feed, paths] of future) {
    const mapped = [1, 2].flatMap(n => {
      const source = files.get('/sitemap-' + feed + '-' + n + '.xml');
      assert.ok(Buffer.byteLength(source) < 52_428_800);
      return [...source.matchAll(/<loc>https:\/\/example\.org([^<]+)<\/loc>/g)].map(m => m[1]);
    });
    assert.deepEqual(mapped, paths);
  }
  assert.throws(() => writeSitemaps('https://example.org',
    new Map([['recipes-ru', ['/ru/recipes/a', '/ru/recipes/a']]]), () => {}));
  assert.throws(() => generate('--privacy-only', ''));
  assert.ok(!existsSync(current));
  writeFileSync(join(dir, 'ads.txt'), 'existing ads.txt');
  generate('--privacy-only');
  const initial = readlinkSync(current);
  assert.deepEqual(readdirSync(current).sort(), ['en', 'hashes.json', 'privacy-only', 'ru']);
  const policies = ['en', 'ru'].map(checkPolicy);
  assert.throws(() => run([]));
  assert.equal(readlinkSync(current), initial);
  run([...items, translation]);
  assert.equal(readlinkSync(join(dir, 'previous')), initial);
  assert.equal(readFileSync(join(dir, 'ads.txt'), 'utf8'), 'existing ads.txt');
  assert.deepEqual(['en', 'ru'].map(checkPolicy), policies);
  const catalog = readlinkSync(current);
  assert.throws(() => generate('--privacy-only'));
  assert.equal(readlinkSync(current), catalog);
  const path = JSON.parse(text('published/en/' + id + '.json'));
  assert.equal(path, '/en/recipes/onion-soup-' + id);
  const html = text(path + '.html');
  const ruPath = JSON.parse(text('published/ru/' + id + '.json'));
  for (const page of [html, text(ruPath + '.html')]) {
    assert.doesNotMatch(page, /source\.example\.org|Original recipe|Исходный рецепт/);
  }
  const doc = new JSDOM(html).window.document;
  assert.equal(doc.querySelector('h1').textContent, 'Onion soup');
  assert.equal(doc.querySelector('link[rel=canonical]').href, 'https://example.org' + path);
  assert.equal(doc.querySelectorAll('link[rel=alternate]').length, 2);
  assert.match(doc.querySelector('.ingredients').textContent, /Onion75 g/);
  assert.equal(doc.querySelector('.steps').textContent, recipe.steps[0].text);
  const ld = JSON.parse(doc.querySelector('script[type="application/ld+json"]').textContent);
  assert.equal(ld.recipeInstructions[0].text, recipe.steps[0].text);
  assert.equal(ld.recipeYield, '1');
  assert.ok(!html.includes('<script>bad()'));
  assert.ok(!html.includes('googlesyndication'));
  assert.ok(doc.querySelector('footer #consent'));
  assert.ok(doc.querySelector('script[type=module]'));
  assert.match(text('/en/recipes.html'), /href="\/en\/recipes\/page\/2"/);
  assert.match(text('/en/category/soup.html'), /Onion soup/);
  assert.match(text('/en/cuisine/french.html'), /Onion soup/);
  const xml = file => new JSDOM(text(file), { contentType: 'text/xml' }).window.document;
  const feeds = [...xml('sitemap.xml').querySelectorAll('loc')].map(loc => new URL(loc.textContent).pathname);
  assert.equal(text('roadmax.xml'), text('sitemap.xml'));
  assert.match(text('robots.txt'), /Sitemap: https:\/\/example.org\/sitemap.xml/);
  assert.throws(() => generate(input, undefined, { ...process.env, SMARTMEAL_EXPECT_PAIRS: '25' }));
  assert.equal(readlinkSync(current), catalog);
  const urls = feeds.flatMap(feed => [...xml(feed).querySelectorAll('loc')].map(loc => new URL(loc.textContent).pathname));
  assert.equal(urls.length, new Set(urls).size);
  for (const lang of ['en', 'ru']) assert.ok(urls.includes('/' + lang + '/privacy'));
  for (const url of urls) assert.ok(existsSync(join(current, url + '.html')));
  const inode = () => statSync(join(current, path + '.html')).ino;
  const first = inode();
  run([...items, translation]);
  assert.equal(inode(), first);
  const old = readlinkSync(current);
  writeFileSync(input, [items[0], translation].map(row => JSON.stringify(row)).join('\n'));
  assert.throws(() => generate(input, undefined, { ...process.env, SMARTMEAL_EXPECT_PAIRS: '1' }));
  assert.equal(readlinkSync(current), old);
  run([{ ...items[0], title: 'New soup' }]);
  assert.equal(readlinkSync(join(dir, 'previous')), old);
  assert.notEqual(inode(), first);
  assert.match(text(path + '.html'), /New soup/);
  assert.ok(!text(path + '.html').includes('hrefLang="ru"'));
  assert.ok(!existsSync(join(current, 'ru/recipes.html')));
  assert.deepEqual(['en', 'ru'].map(checkPolicy), policies);
  const active = readlinkSync(current);
  assert.throws(() => run([]));
  assert.throws(() => run([items[0], items[0]]));
  assert.throws(() => run([{ ...items[0], status: 'HIDDEN' }]));
  assert.equal(readlinkSync(current), active);
  console.log('Publication checks passed');
} finally {
  rmSync(dir, { recursive: true, force: true });
}
