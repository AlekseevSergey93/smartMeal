// One release of 30,000 recipes per language fits in one part. The index URL stays fixed.
const perFile = 30_000;
const limit = 50 * 1024 * 1024;
const xml = '<?xml version="1.0" encoding="UTF-8"?>\n';
const ns = ' xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">';

export function writeSitemaps(base: string, feeds: Map<string, string[]>,
                              write: (path: string, contents: string) => void) {
  const parts: string[] = [];
  const seen = new Set<string>();
  const save = (path: string, contents: string) => {
    if (Buffer.byteLength(contents) > limit) throw Error('Oversized sitemap ' + path);
    write(path, contents);
  };
  for (const [feed, paths] of feeds) {
    if (!/^(recipes|catalog)-[a-z]{2}$/.test(feed)) throw Error('Unexpected feed ' + feed);
    for (let start = 0; start < paths.length; start += perFile) {
      const name = '/sitemap-' + feed + '-' + (1 + start / perFile) + '.xml';
      const urls = paths.slice(start, start + perFile).map(path => {
        if (!/^\/[a-z]{2}\/[a-z0-9_/-]+$/.test(path) || seen.has(path)) {
          throw Error('Invalid or duplicate sitemap path ' + path);
        }
        seen.add(path);
        return '<url><loc>' + base + path + '</loc></url>';
      });
      save(name, xml + '<urlset' + ns + urls.join('\n') + '</urlset>');
      parts.push('<sitemap><loc>' + base + name + '</loc></sitemap>');
    }
  }
  if (!parts.length || parts.length > 50_000) throw Error('Invalid sitemap index size');
  save('/sitemap.xml', xml + '<sitemapindex' + ns + parts.join('\n') + '</sitemapindex>');
  write('/robots.txt', 'User-agent: *\nAllow: /\nSitemap: ' + base + '/sitemap.xml\n');
}
