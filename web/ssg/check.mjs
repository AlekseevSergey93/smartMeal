import { strict as assert } from 'node:assert';
import { execFileSync } from 'node:child_process';
import { mkdtempSync, writeFileSync, readFileSync, readlinkSync, statSync, existsSync, rmSync } from 'node:fs';
import { join } from 'node:path';
import { tmpdir } from 'node:os';
import { JSDOM } from 'jsdom';

const dir = mkdtempSync(join(tmpdir(), 'smartmeal-publication-'));
const input = join(dir, 'snapshot.jsonl');
const current = join(dir, 'current');
const text = path => readFileSync(join(current, path), 'utf8');
const run = rows => {
  writeFileSync(input, rows.map(row => JSON.stringify(row)).join('\n'));
  execFileSync(process.execPath, ['dist-ssg/generate.cjs', input, dir, 'dist',
    'https://example.org', 'team@example.org'], { stdio: 'pipe' });
};
const recipe = {
  status: 'ACTIVE', code: 'sup_123', title: 'Onion soup', locale: 'en', imageUrl: '/media/soup.webp',
  cookTimeMin: 15, category: { code: 'SOUP', name: 'Soup' }, cuisine: { code: 'FRENCH', name: 'French' },
  allergens: [], equipment: [], ingredients: [{ name: 'Onion', quantity: 75, unit: 'G', grams: 75 }],
  steps: [{ number: 1, text: 'Mix </script><script>bad()</script>' }],
};
const items = Array.from({ length: 25 }, (_, i) => ({
  ...recipe, id: '00000000-0000-0000-0000-' + String(i).padStart(12, '0'),
}));
const id = items[0].id;
const translation = { ...items[0], locale: 'ru', title: 'Суп', steps: [{ number: 1, text: 'Нарезать лук' }] };
try {
  run([...items, translation]);
  const path = JSON.parse(text('published/en/' + id + '.json'));
  assert.equal(path, '/en/recipes/onion-soup-' + id);
  const html = text(path + '.html');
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
  assert.match(text('/en/recipes.html'), /href="\/en\/recipes\/page\/2"/);
  assert.match(text('/en/category/soup.html'), /Onion soup/);
  assert.match(text('/en/cuisine/french.html'), /Onion soup/);
  const xml = file => new JSDOM(text(file), { contentType: 'text/xml' }).window.document;
  const feeds = [...xml('sitemap.xml').querySelectorAll('loc')].map(loc => new URL(loc.textContent).pathname);
  const urls = feeds.flatMap(feed => [...xml(feed).querySelectorAll('loc')].map(loc => new URL(loc.textContent).pathname));
  assert.equal(urls.length, new Set(urls).size);
  for (const url of urls) assert.ok(existsSync(join(current, url + '.html')));
  const inode = () => statSync(join(current, path + '.html')).ino;
  const first = inode();
  run([...items, translation]);
  assert.equal(inode(), first);
  const old = readlinkSync(current);
  run([{ ...items[0], title: 'New soup' }]);
  assert.equal(readlinkSync(join(dir, 'previous')), old);
  assert.notEqual(inode(), first);
  assert.match(text(path + '.html'), /New soup/);
  assert.ok(!text(path + '.html').includes('hrefLang="ru"'));
  assert.ok(!existsSync(join(current, 'ru/recipes.html')));
  const active = readlinkSync(current);
  assert.throws(() => run([]));
  assert.throws(() => run([items[0], items[0]]));
  assert.throws(() => run([{ ...items[0], status: 'HIDDEN' }]));
  assert.equal(readlinkSync(current), active);
  console.log('Publication checks passed');
} finally {
  rmSync(dir, { recursive: true, force: true });
}
