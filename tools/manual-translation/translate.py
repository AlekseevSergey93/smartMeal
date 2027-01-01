#!/usr/bin/env python3
"""Manual RU -> EN recipe translation without an LLM adapter (phase 23 stopgap).

  export   LIMIT_SCOPE BATCH OUT.json       next BATCH recipes without EN among the first LIMIT_SCOPE
  check    SRC.json DST.json                structural and number checks, exit 1 on errors
  sql      SRC.json DST.json OUT.sql        idempotent SQL: translation_cache + recipe_i18n + recipe_step_i18n
  bundle   OUT.sql                          self-contained SQL for prod: RU text fixes + all RU->EN cache rows
                                            + fill by hash
  pairs        LIMIT_SCOPE OUT.json         RU and EN texts of the translated recipes among the first LIMIT_SCOPE
  fixes-check  PAIRS.json FIXES.json        validates typo fixes proposed for PAIRS
  fixes-apply  PAIRS.json FIXES.json OUT.sql  appends the RU fixes to the fixes TSV and writes local SQL:
                                            RU fixes, EN fixes and cache rows for the corrected RU texts
  fixes-sql    OUT.sql                      SQL that applies every fix from the TSV (idempotent; after REPARSE
                                            the importer applies the same file itself)

Local database by default; override with PSQL="psql postgresql://..." to read another one.

The SQL only INSERTs with ON CONFLICT DO NOTHING and writes a row only while the Russian source
text is still the one that was translated, so it never overwrites existing translations and skips
recipes changed by REPARSE in the meantime. translation_cache uses the same key as
TranslationService (sha256 hex of the UTF-8 source text), so the TRANSLATE stage can restore these
translations later without an LLM.
"""
import json
import re
import subprocess
import os
import shlex
import sys
import hashlib
import difflib
import html
from pathlib import Path

PSQL = shlex.split(os.environ.get("PSQL", "docker exec -i smart-meal-postgres psql -U smart_meal -d smart_meal"))

CYRILLIC = re.compile(r"[А-Яа-яЁё]")
NUMBER = re.compile(r"\d+(?:[.,]\d+)?")

EXPORT_SQL = """
WITH scope AS (SELECT id, created_at FROM recipe WHERE source_locale = 'ru'
               ORDER BY created_at, id LIMIT {scope}),
     todo AS (SELECT s.* FROM scope s
              WHERE NOT EXISTS (SELECT 1 FROM recipe_i18n t WHERE t.recipe_id = s.id AND t.locale = 'en')
              ORDER BY s.created_at, s.id LIMIT {batch})
SELECT coalesce(json_agg(json_build_object(
         'id', r.id, 'title', t.title, 'description', t.description,
         'steps', (SELECT json_agg(json_build_object('id', s.id, 'n', s.number, 'text', i.text) ORDER BY s.number)
                   FROM recipe_step s JOIN recipe_step_i18n i ON i.step_id = s.id AND i.locale = 'ru'
                   WHERE s.recipe_id = r.id))
       ORDER BY r.created_at, r.id), '[]')
FROM todo r JOIN recipe_i18n t ON t.recipe_id = r.id AND t.locale = 'ru';
"""


def query(sql_text):
    return subprocess.run(PSQL + ["-XAt", "-v", "ON_ERROR_STOP=1", "-c", sql_text],
                          check=True, capture_output=True, text=True).stdout


def export(scope, batch, out):
    data = json.loads(query(EXPORT_SQL.format(scope=int(scope), batch=int(batch))))
    with open(out, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=1)
    print(f"exported {len(data)} recipes, {sum(len(r['steps'] or []) for r in data)} steps -> {out}")


def numbers(text):
    return {n.replace(",", ".") for n in NUMBER.findall(text or "")}


def pairs(src, dst):
    """Yields (where, source text, translated text) for every translatable field."""
    by_id = {r["id"]: r for r in dst}
    for r in src:
        t = by_id.get(r["id"])
        if t is None:
            yield r["id"], r["title"], None
            continue
        yield f"{r['id']} title", r["title"], t.get("title")
        if r["description"] is not None:
            yield f"{r['id']} description", r["description"], t.get("description")
        steps = {s["id"]: s.get("text") for s in t.get("steps") or []}
        for s in r["steps"] or []:
            yield f"{r['id']} step {s['n']}", s["text"], steps.get(s["id"])


def check(src_path, dst_path):
    src, dst = load(src_path), load(dst_path)
    errors = []
    if [r["id"] for r in src] != [r["id"] for r in dst]:
        errors.append("recipe ids or order differ")
    for where, ru, en in pairs(src, dst):
        if ru is not None and not ru.strip() and en == ru:
            continue  # blank source text stays as-is, like TranslationService and the sql command do
        if not en or not en.strip():
            errors.append(f"{where}: missing translation")
            continue
        if CYRILLIC.search(en):
            errors.append(f"{where}: Cyrillic left: {en[:80]}")
        lost = numbers(html.unescape(ru)) - numbers(en)  # "&#189;" is ½, not the number 189
        if lost:
            errors.append(f"{where}: numbers lost {sorted(lost)}")
    for e in errors:
        print(e)
    fields = sum(1 for _ in pairs(src, dst))
    print(f"{len(src)} recipes, {fields} fields, {len(errors)} errors")
    return 1 if errors else 0


def lit(value):
    return "NULL" if value is None else "'" + value.replace("'", "''") + "'"


def sql(src_path, dst_path, out):
    src, dst = load(src_path), load(dst_path)
    by_id = {r["id"]: r for r in dst}
    rows = []
    for r in src:
        t = by_id[r["id"]]
        rows.append(f"('title', {lit(r['id'])}::uuid, {lit(r['title'])}, {lit(t['title'])})")
        rows.append(f"('description', {lit(r['id'])}::uuid, {lit(r['description'])}, {lit(t['description'])})")
        steps = {s["id"]: s["text"] for s in t["steps"] or []}
        for s in r["steps"] or []:
            rows.append(f"('step', {lit(s['id'])}::uuid, {lit(s['text'])}, {lit(steps[s['id']])})")
    with open(out, "w", encoding="utf-8") as f:
        f.write(f"""\\set ON_ERROR_STOP on
BEGIN;
CREATE TEMP TABLE tr (kind text, ref uuid, src text, dst text) ON COMMIT DROP;
INSERT INTO tr VALUES
{(","+chr(10)).join(rows)};

-- rows whose Russian source is still current
CREATE TEMP TABLE ok ON COMMIT DROP AS
SELECT tr.* FROM tr
LEFT JOIN recipe_i18n ri ON tr.kind IN ('title', 'description') AND ri.recipe_id = tr.ref AND ri.locale = 'ru'
LEFT JOIN recipe_step_i18n si ON tr.kind = 'step' AND si.step_id = tr.ref AND si.locale = 'ru'
WHERE (tr.kind = 'title' AND ri.title = tr.src)
   OR (tr.kind = 'description' AND ri.description IS NOT DISTINCT FROM tr.src)
   OR (tr.kind = 'step' AND si.text = tr.src);

INSERT INTO translation_cache (source_hash, source_locale, target_locale, translated_text, created_at)
SELECT DISTINCT ON (h) h, 'ru', 'en', dst, now()
FROM (SELECT encode(sha256(convert_to(src, 'UTF8')), 'hex') AS h, dst FROM ok
      WHERE src IS NOT NULL AND btrim(src) <> '' AND dst IS NOT NULL) x
ON CONFLICT DO NOTHING;

-- a recipe gets EN only when its title, description and every current step are translated
CREATE TEMP TABLE complete ON COMMIT DROP AS
SELECT t.ref AS recipe_id FROM ok t
JOIN ok d ON d.kind = 'description' AND d.ref = t.ref
WHERE t.kind = 'title'
  AND NOT EXISTS (SELECT 1 FROM recipe_step s JOIN recipe_step_i18n i ON i.step_id = s.id AND i.locale = 'ru'
                  WHERE s.recipe_id = t.ref
                    AND NOT EXISTS (SELECT 1 FROM ok o WHERE o.kind = 'step' AND o.ref = s.id));

INSERT INTO recipe_i18n (recipe_id, locale, title, description)
SELECT c.recipe_id, 'en', t.dst, d.dst FROM complete c
JOIN ok t ON t.kind = 'title' AND t.ref = c.recipe_id
JOIN ok d ON d.kind = 'description' AND d.ref = c.recipe_id
ON CONFLICT DO NOTHING;

INSERT INTO recipe_step_i18n (step_id, locale, text)
SELECT o.ref, 'en', o.dst FROM ok o
JOIN recipe_step s ON s.id = o.ref JOIN complete c ON c.recipe_id = s.recipe_id
WHERE o.kind = 'step'
ON CONFLICT DO NOTHING;

SELECT (SELECT count(*) FROM tr WHERE kind = 'title') AS recipes_in_batch,
       (SELECT count(*) FROM complete) AS recipes_written,
       (SELECT count(*) FROM tr) - (SELECT count(*) FROM ok) AS stale_fields;
COMMIT;
""")
    print(f"{len(rows)} fields -> {out}")


APPLY_SQL = """
INSERT INTO translation_cache (source_hash, source_locale, target_locale, translated_text, created_at)
SELECT source_hash, 'ru', 'en', translated_text, now() FROM stage
ON CONFLICT DO NOTHING;

-- every field of Russian recipes still without EN, with its translation from the cache (NULL = miss);
-- blank texts are kept as-is, like TranslationService does
CREATE TEMP TABLE f ON COMMIT DROP AS
WITH todo AS (
    SELECT r.id FROM recipe r
    WHERE r.source_locale = 'ru'
      AND NOT EXISTS (SELECT 1 FROM recipe_i18n e WHERE e.recipe_id = r.id AND e.locale = 'en')),
fields AS (
    SELECT t.recipe_id, 'title' AS kind, NULL::uuid AS step_id, t.title AS src
    FROM todo JOIN recipe_i18n t ON t.recipe_id = todo.id AND t.locale = 'ru'
    UNION ALL
    SELECT t.recipe_id, 'description', NULL, t.description
    FROM todo JOIN recipe_i18n t ON t.recipe_id = todo.id AND t.locale = 'ru'
    UNION ALL
    SELECT s.recipe_id, 'step', s.id, i.text
    FROM todo JOIN recipe_step s ON s.recipe_id = todo.id
    JOIN recipe_step_i18n i ON i.step_id = s.id AND i.locale = 'ru')
SELECT fields.*,
       CASE WHEN src IS NULL OR btrim(src) = '' THEN src ELSE c.translated_text END AS dst,
       src IS NULL OR btrim(src) = '' OR c.translated_text IS NOT NULL AS hit
FROM fields
LEFT JOIN translation_cache c ON c.source_locale = 'ru' AND c.target_locale = 'en'
     AND c.source_hash = encode(sha256(convert_to(fields.src, 'UTF8')), 'hex');

-- only recipes whose title, description and every step are in the cache
CREATE TEMP TABLE complete ON COMMIT DROP AS
SELECT recipe_id FROM f GROUP BY recipe_id
HAVING bool_and(hit) AND bool_or(kind = 'title');

INSERT INTO recipe_i18n (recipe_id, locale, title, description)
SELECT c.recipe_id, 'en', t.dst, d.dst FROM complete c
JOIN f t ON t.recipe_id = c.recipe_id AND t.kind = 'title'
JOIN f d ON d.recipe_id = c.recipe_id AND d.kind = 'description'
ON CONFLICT DO NOTHING;

INSERT INTO recipe_step_i18n (step_id, locale, text)
SELECT f.step_id, 'en', f.dst FROM f JOIN complete c ON c.recipe_id = f.recipe_id
WHERE f.kind = 'step'
ON CONFLICT DO NOTHING;

SELECT (SELECT count(*) FROM stage) AS cache_rows_in_bundle,
       (SELECT count(*) FROM complete) AS recipes_filled,
       (SELECT count(DISTINCT recipe_id) FROM f WHERE kind = 'title' AND hit)
         - (SELECT count(*) FROM complete) AS recipes_partially_in_cache,
       (SELECT count(*) FROM recipe_i18n WHERE locale = 'en') AS en_recipes_total;
"""


FIXES_TSV = Path(__file__).resolve().parents[2] / "application/src/main/resources/recipe-text-fixes.tsv"
LOOKALIKES = str.maketrans("aceopxyAEKMHOPCTX", "асеорхуАЕКМНОРСТХ")  # Latin letters typed in Cyrillic words
FIELD = re.compile(r"^(title|description|step:[1-9]\d*)$")
TSV_HEADER = """# Typo fixes of recipe source texts, applied by RecipeTextFixes on every PARSE/REPARSE and by
# tools/manual-translation/translate.py (fixes-sql, bundle) to an existing database.
# source_url<TAB>field (title|description|step:N)<TAB>old fragment<TAB>new fragment
# A fragment is replaced only where it occurs exactly once. Escapes: \\\\ \\t \\n \\r
"""
ESCAPES = {"\\": "\\\\", "\t": "\\t", "\n": "\\n", "\r": "\\r"}

PAIRS_SQL = """
WITH scope AS (SELECT id, created_at FROM recipe WHERE source_locale = 'ru'
               ORDER BY created_at, id LIMIT {scope})
SELECT coalesce(json_agg(json_build_object(
         'id', r.id, 'url', r.source_url,
         'title', ru.title, 'title_en', en.title,
         'description', ru.description, 'description_en', en.description,
         'steps', (SELECT json_agg(json_build_object('id', s.id, 'n', s.number, 'text', i.text, 'en', e.text)
                                   ORDER BY s.number)
                   FROM recipe_step s
                   JOIN recipe_step_i18n i ON i.step_id = s.id AND i.locale = 'ru'
                   LEFT JOIN recipe_step_i18n e ON e.step_id = s.id AND e.locale = 'en'
                   WHERE s.recipe_id = r.id))
       ORDER BY sc.created_at, r.id), '[]')
FROM scope sc JOIN recipe r ON r.id = sc.id
JOIN recipe_i18n ru ON ru.recipe_id = r.id AND ru.locale = 'ru'
JOIN recipe_i18n en ON en.recipe_id = r.id AND en.locale = 'en';
"""


def pairs_export(scope, out):
    data = json.loads(query(PAIRS_SQL.format(scope=int(scope))))
    with open(out, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=1)
    print(f"exported {len(data)} recipes with RU and EN -> {out}")


def escape(text):
    return "".join(ESCAPES.get(c, c) for c in text)


def unescape(text):
    return re.sub(r"\\(.)", lambda m: {"t": "\t", "n": "\n", "r": "\r", "\\": "\\"}[m.group(1)], text)


def read_tsv():
    """Fix rows (url, field, old, new) in file order, the same parsing as RecipeTextFixes."""
    if not FIXES_TSV.exists():
        return []
    rows = []
    for line in FIXES_TSV.read_text(encoding="utf-8").splitlines():
        if not line.strip() or line.startswith("#"):
            continue
        fields = line.split("\t")
        if len(fields) != 4 or not all(fields) or not FIELD.match(fields[1]):
            raise SystemExit(f"invalid fix row: {line}")
        rows.append((fields[0], fields[1], unescape(fields[2]), unescape(fields[3])))
    return rows


def field_text(recipe, field, lang="ru"):
    suffix = "" if lang == "ru" else "_en"
    if field.startswith("step:"):
        n = int(field[5:])
        step = next((s for s in recipe["steps"] or [] if s["n"] == n), None)
        return None if step is None else step["text" if lang == "ru" else "en"]
    return recipe.get(field + suffix)


def fixes_check(pairs_path, fixes_path, quiet=False):
    by_id = {r["id"]: r for r in load(pairs_path)}
    fixes = load(fixes_path)
    errors = []
    texts = {}  # (id, field, lang) -> text after the previous fixes of the same field
    for i, fx in enumerate(fixes):
        where = f"fix {i} {fx.get('id', '?')[:8]} {fx.get('field')}"
        r = by_id.get(fx.get("id"))
        if r is None or not FIELD.match(fx.get("field") or ""):
            errors.append(f"{where}: unknown recipe or field")
            continue
        old, new = fx.get("old") or "", fx.get("new") or ""
        key = (r["id"], fx["field"])
        text = texts.get(key + ("ru",), field_text(r, fx["field"]))
        if text is None:
            errors.append(f"{where}: no such field")
            continue
        if not old or old == new or text.count(old) != 1:
            errors.append(f"{where}: old fragment must occur exactly once: {old!r}")
            continue
        if old in new:
            errors.append(f"{where}: new fragment contains the old one (not idempotent): {new!r}")
        if numbers(html.unescape(old)) != numbers(new):
            errors.append(f"{where}: numbers changed {old!r} -> {new!r}")
        if "&" not in old and difflib.SequenceMatcher(None, old.translate(LOOKALIKES), new).ratio() < 0.5:
            errors.append(f"{where}: too large for a typo fix {old!r} -> {new!r}")
        if any(c in old + new for c in "\t\r"):
            errors.append(f"{where}: tab or CR in a fragment")
        texts[key + ("ru",)] = text.replace(old, new)
        if old in texts[key + ("ru",)]:
            errors.append(f"{where}: old fragment reappears in the fixed text (not idempotent), extend it: {old!r}")
        en_old, en_new = fx.get("en_old"), fx.get("en_new")
        if en_old or en_new:
            en = texts.get(key + ("en",), field_text(r, fx["field"], "en"))
            if not en_old or not en_new or en is None or en.count(en_old) != 1 or en_old in en_new:
                errors.append(f"{where}: en_old must occur exactly once in EN and not be inside en_new: {en_old!r}")
            elif CYRILLIC.search(en_new):
                errors.append(f"{where}: Cyrillic in en_new")
            else:
                texts[key + ("en",)] = en.replace(en_old, en_new)
    for e in errors:
        print(e)
    if not quiet:
        print(f"{len(fixes)} fixes in {len({f.get('id') for f in fixes})} recipes, {len(errors)} errors")
    return 1 if errors else 0


FIXES_SQL = """
-- typo fixes of source texts; a fragment is replaced only where it occurs exactly once, as RecipeTextFixes does
CREATE TEMP TABLE fx (ord int, url text, field text, old text, new text) ON COMMIT DROP;
INSERT INTO fx VALUES
{rows};
CREATE TEMP TABLE fx_done (ord int) ON COMMIT DROP;
DO $$
DECLARE x record; n int;
BEGIN
  FOR x IN SELECT * FROM fx ORDER BY ord LOOP
    IF x.field IN ('title', 'description') THEN
      EXECUTE format($q$UPDATE recipe_i18n t SET %1$I = replace(t.%1$I, $1, $2) FROM recipe r
                       WHERE r.id = t.recipe_id AND t.locale = r.source_locale AND r.source_url = $3
                         AND length(t.%1$I) - length(replace(t.%1$I, $1, '')) = length($1)$q$, x.field)
        USING x.old, x.new, x.url;
    ELSE
      UPDATE recipe_step_i18n i SET text = replace(i.text, x.old, x.new)
      FROM recipe_step s JOIN recipe r ON r.id = s.recipe_id
      WHERE i.step_id = s.id AND i.locale = r.source_locale AND r.source_url = x.url
        AND s.number = substr(x.field, 6)::int
        AND length(i.text) - length(replace(i.text, x.old, '')) = length(x.old);
    END IF;
    GET DIAGNOSTICS n = ROW_COUNT;
    IF n > 0 THEN INSERT INTO fx_done VALUES (x.ord); END IF;
  END LOOP;
END $$;
SELECT (SELECT count(*) FROM fx) AS fixes_in_file, (SELECT count(*) FROM fx_done) AS fixes_applied_now;
"""


def fixes_sql_text(rows):
    if not rows:
        return "-- no text fixes\n"
    values = ",\n".join(f"({i}, {lit(u)}, {lit(f)}, {lit(o)}, {lit(n)})" for i, (u, f, o, n) in enumerate(rows))
    return FIXES_SQL.format(rows=values)


def fixes_sql(out):
    rows = read_tsv()
    with open(out, "w", encoding="utf-8") as f:
        f.write("\\set ON_ERROR_STOP on\nBEGIN;\n" + fixes_sql_text(rows) + "COMMIT;\n")
    print(f"{len(rows)} fixes -> {out}")


def sha(text):
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def fixes_apply(pairs_path, fixes_path, out):
    if fixes_check(pairs_path, fixes_path, quiet=True):
        raise SystemExit("fix the errors above first")
    by_id = {r["id"]: r for r in load(pairs_path)}
    fixes = load(fixes_path)
    existing = read_tsv()
    seen = {(u, f, o) for u, f, o, _ in existing}
    new_rows = []
    ru, en = {}, {}  # (id, field) -> corrected text
    for fx in fixes:
        r, field = by_id[fx["id"]], fx["field"]
        key = (r["id"], field)
        ru[key] = ru.get(key, field_text(r, field)).replace(fx["old"], fx["new"])
        en.setdefault(key, field_text(r, field, "en"))
        if fx.get("en_old"):
            en[key] = en[key].replace(fx["en_old"], fx["en_new"])
        if (r["url"], field, fx["old"]) not in seen:
            seen.add((r["url"], field, fx["old"]))
            new_rows.append((r["url"], field, fx["old"], fx["new"]))
    header = not FIXES_TSV.exists()
    with open(FIXES_TSV, "a", encoding="utf-8") as f:
        if header:
            f.write(TSV_HEADER)
        for u, fd, o, n in new_rows:
            f.write("\t".join((u, fd, escape(o), escape(n))) + "\n")
    cache, en_updates = [], []
    for (rid, field), text in ru.items():
        r = by_id[rid]
        if en[(rid, field)] is not None:
            cache.append(f"({lit(sha(text))}, {lit(en[(rid, field)])})")
        if en[(rid, field)] != field_text(r, field, "en"):
            if field.startswith("step:"):
                step = next(s for s in r["steps"] if s["n"] == int(field[5:]))
                en_updates.append(f"UPDATE recipe_step_i18n SET text = {lit(en[(rid, field)])} "
                                  f"WHERE step_id = {lit(step['id'])} AND locale = 'en' "
                                  f"AND text = {lit(field_text(r, field, 'en'))};")
            else:
                en_updates.append(f"UPDATE recipe_i18n SET {field} = {lit(en[(rid, field)])} "
                                  f"WHERE recipe_id = {lit(rid)} AND locale = 'en' "
                                  f"AND {field} = {lit(field_text(r, field, 'en'))};")
    with open(out, "w", encoding="utf-8") as f:
        f.write("\\set ON_ERROR_STOP on\nBEGIN;\n")
        f.write(fixes_sql_text([row for row in new_rows]))
        if cache:
            f.write("INSERT INTO translation_cache (source_hash, source_locale, target_locale, translated_text, "
                    "created_at)\nSELECT h, 'ru', 'en', t, now() FROM (VALUES\n" + ",\n".join(cache)
                    + ") v(h, t)\nON CONFLICT DO NOTHING;\n")
        f.write("\n".join(en_updates) + "\nCOMMIT;\n")
    print(f"{len(new_rows)} new fixes appended to {FIXES_TSV}, {len(cache)} cache rows, "
          f"{len(en_updates)} EN updates -> {out}")


def bundle(out):
    """One file for prod: COPY of every RU->EN cache row followed by the fill-by-hash SQL."""
    rows = query("COPY (SELECT source_hash, translated_text FROM translation_cache "
                 "WHERE source_locale = 'ru' AND target_locale = 'en' ORDER BY source_hash) "
                 "TO STDOUT WITH (FORMAT csv)")
    with open(out, "w", encoding="utf-8") as f:
        f.write("\\set ON_ERROR_STOP on\nBEGIN;\n"
                "CREATE TEMP TABLE stage (source_hash char(64) PRIMARY KEY, translated_text text NOT NULL)"
                " ON COMMIT DROP;\nCOPY stage FROM STDIN WITH (FORMAT csv);\n")
        f.write(rows)
        f.write("\\.\n")
        f.write(fixes_sql_text(read_tsv()))
        f.write(APPLY_SQL)
        f.write("COMMIT;\n")
    count = int(query("SELECT count(*) FROM translation_cache WHERE source_locale = 'ru' AND target_locale = 'en'"))
    print(f"{count} cache rows -> {out}")


def load(path):
    with open(path, encoding="utf-8") as f:
        return json.load(f)


if __name__ == "__main__":
    command, *args = sys.argv[1:]
    if command == "export":
        export(*args)
    elif command == "check":
        sys.exit(check(*args))
    elif command == "sql":
        sql(*args)
    elif command == "bundle":
        bundle(*args)
    elif command == "pairs":
        pairs_export(*args)
    elif command == "fixes-check":
        sys.exit(fixes_check(*args))
    elif command == "fixes-apply":
        fixes_apply(*args)
    elif command == "fixes-sql":
        fixes_sql(*args)
    else:
        sys.exit(__doc__)
