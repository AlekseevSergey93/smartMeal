"""Diagnose EDA_RU NEEDS_REVIEW from export.sql. Does not connect to a database."""
import argparse
import csv
import html
import io
import json
import re
import zipfile
import zlib
from collections import Counter, defaultdict
from datetime import datetime
from decimal import Decimal as D, ROUND_HALF_UP
from pathlib import Path
from statistics import median
from typing import NamedTuple

REVIEW = 'NEEDS_REVIEW'
ACTIVE = 'ACTIVE'
STANDALONE = {'BREAKFAST', 'SOUP', 'MAIN', 'SALAD', 'SNACK', 'DESSERT'}
FOLDS = 5
MIN_SAMPLES = 5

# Proposed checks, never automatic corrections.
GROUPS = {
    'usda': ('Нет полного расчёта USDA', 'Сверить название, вид и состояние продукта с FoodData Central. Проверить КБЖУ на 100 г.'),
    'portion': ('Размер порции после пересчёта USDA', 'Сверить выход, единицы, массу съедобной части и число порций.'),
    'source': ('Неполный состав или неясный выход', 'Сверить список с названием и шагами. Уточнить продукты и количества, повторить разбор и проверить аллергены.'),
    'quantity': ('Аномальное количество', 'Сверить единицы и выход с шагами рецепта. Не заменять литры на миллилитры или штуки на граммы автоматически.'),
    'oil': ('Масло и фритюр', 'Проверить способ приготовления. Разделить расход масла для покупки и количество, оставшееся в блюде.'),
    'count': ('Вес штуки или части продукта', 'Завести вес для конкретного вида и части продукта. Проверить съедобную массу отдельно от веса для покупки.'),
    'pack': ('Куски и банки', 'Уточнить размер ломтика, массу упаковки и массу без заливки. Проверить, указаны ли граммы в шагах.'),
    'volume': ('Ложки и стаканы', 'Сверить массу этой меры для конкретного продукта с независимым справочником. Сохранить общие объёмы ложки и стакана.'),
    'dairy': ('Молочные продукты', 'Различать жирность сливок и творога, виды сыра и кисломолочные продукты. Не угадывать жирность при отсутствии процента.'),
    'meat': ('Мясо и птица', 'Разделить виды мяса, отрубы и состав фарша. Проверить наличие кожи и костей, жирность и запись FDC.'),
    'fish': ('Рыба и морепродукты', 'Разделить виды рыбы и морепродуктов. Проверить разделку, рассол и соответствие записи FDC.'),
    'state': ('Крупы, бобовые и макароны', 'По шагам определить сухой, варёный или консервированный продукт. Развести профили нутриентов для разных состояний.'),
    'pastry': ('Тесто', 'Проверить вид теста и КБЖУ сырого полуфабриката по упаковке, отдельно от готовой выпечки.'),
    'other': ('Другие продукты в граммах и миллилитрах', 'Сверить исходное название, выбранный продукт и его КБЖУ на 100 г. Для объёма проверить плотность.'),
    'multi': ('Сочетание нескольких ингредиентов', 'Проверить перечисленные строки вместе. После каждой правки пересчитать всю порцию и проверить БЖУ.'),
    'rare': ('Редкое сочетание продукта и меры', 'Проверить вес и сопоставление указанной строки вручную. Для общего правила нужны дополнительные примеры.'),
    'manual': ('Причина не установлена', 'Вручную сверить наиболее калорийные строки, количество порций, шаги, добавки без веса и КБЖУ источника.'),
}

# Independent reference scenarios in docs/recipe-review.md. Exact name + current code.
# First two proposals apply only to PIECE. Cream retains the current conversion to grams.
WEIGHTS_AND_CREAM = {
    ('Перепелиное яйцо', 'egg'): (9, 158),
    ('Помидоры черри', 'tomato'): (17, 18),
    ('Сливки 10%-ные', 'cream'): (None, 118),
    ('Сливки 20%-ные', 'cream'): (None, 203),
}
FIRST_PRODUCTS = {
    ('Говяжий фарш', 'minced_beef'): (None, 215),
    ('Батат', 'sweet_potato'): (None, 86),
    ('Томатная паста', 'tomato_paste'): (None, 82),
}
PRODUCTS = FIRST_PRODUCTS | {
    ('Желатин', 'gelatin'): (None, 335),
    ('Сыр рикотта', 'cream_cheese'): (None, 150),
}
SCENARIOS = WEIGHTS_AND_CREAM | PRODUCTS

# These are observations about specific references in this snapshot. The lookup
# checks both code and source ID so a later correction removes the warning.
FDC_CHECKS = {
    ('minced_beef', '174493'): 'фарш индейки',
    ('sweet_potato', '168016'): 'замороженные изделия из батата',
    ('tomato_paste', '170054'): 'томатный соус',
    ('gelatin', '168775'): 'сухая смесь для желейного десерта',
    ('halloumi', '169081'): 'намазка на основе сливочного сыра',
    ('salad_dressing', '171412'): 'кокосовое масло (КБЖУ заправки заданы вручную)',
}


class Line(NamedTuple):
    name: str
    qty: float
    unit: str
    grams: float
    code: str
    taste: bool
    text: str
    edible: float = None

    @property
    def nutrition_grams(self):
        return self.grams if self.edible is None else self.edible

    @property
    def key(self):
        return (self.name.lower().replace('ё', 'е'), self.unit, self.code)


def frying_oil(i):
    return i.name.lower() == 'масло для фритюра'


def reviewed_gaps(filename='reviewed-recipe-gaps.tsv'):
    path = Path(__file__).resolve().parents[2] / 'application/src/main/resources' / filename
    gaps = {}
    for row in path.read_text(encoding='utf-8').splitlines():
        if not row.strip() or row.startswith('#'):
            continue
        url, names, reason = row.split('\t')
        expected = set(names.lower().replace('ё', 'е').split('|'))
        if url in gaps or not url or '' in expected or not reason:
            raise ValueError(f'Check reviewed recipe gaps for {url}')
        gaps[url] = expected, reason
    return gaps


def source_issue(r, gaps, holds=None):
    if holds and r['url'] in holds:
        ambiguous, reason = holds[r['url']]
        if any(i.text.lower().replace('ё', 'е') in ambiguous for i in r['items']):
            return reason
    if r['category'] in STANDALONE and r['total'] <= 0:
        return 'Нулевая калорийность самостоятельного блюда'
    if r['url'] in gaps:
        expected, reason = gaps[r['url']]
        weighed = {i.key[0] for i in r['items'] if not i.taste and i.grams and i.grams > 0}
        if expected - weighed:
            return reason
    return None


def status(total, source, items=(), issue=None):
    """Historical rule used by pre-V30 snapshots and simulations."""
    if issue or any(frying_oil(i) or extreme(i) for i in items):
        return REVIEW
    if source > 0 and (abs(total - source) / source).quantize(D('.0001'), ROUND_HALF_UP) > D('.25'):
        return REVIEW
    return ACTIVE


def usda_profiles(include_v31=True):
    path = Path(__file__).resolve().parents[2] / 'application/src/main/resources/usda-recipe-nutrients.tsv'
    profiles = {}
    for row in path.read_text(encoding='utf-8').splitlines():
        if row == '# V31' and not include_v31:
            break
        if not row or row.startswith('#'):
            continue
        code, names, _, kcal, p, f, c, fiber, _ = row.split('\t')
        for name in names.split('|'):
            key = code, name.strip().lower().replace('ё', 'е')
            if key in profiles:
                raise ValueError(f'Duplicate USDA mapping {key}')
            profiles[key] = tuple(map(D, (kcal, p, f, c, fiber or '0')))
    return profiles


def verify_usda(r, foods, profiles, base, src):
    """Reproduce the selection from the original dictionary, independently of the stored flag."""
    fields = ('kcal', 'p', 'f', 'c', 'fiber')
    required = src > 0 and abs(base - src) > src * D('.25')
    rates, missing = {}, []
    totals = [D(0)] * len(fields)
    if required:
        for i in r['items']:
            if not i.grams or (i.taste and i.qty is None):
                continue
            food = foods[i.code]
            exact = profiles.get((i.code, i.key[0].strip()))
            if i.edible is not None or (i.code == 'sour_cream' and exact):
                nutrients = exact
            elif food['source'] == 'FDC':
                nutrients = [D(str(food[k] or 0)) for k in fields]
            else:
                nutrients = profiles.get((i.code, i.key[0].strip()), profiles.get((i.code, '*')))
            if not nutrients:
                missing.append(i.key)
                continue
            rates[i.key] = float(nutrients[0])
            totals = [t + D(str(i.nutrition_grams)) * v / 100 for t, v in zip(totals, nutrients)]
    use = required and not missing
    if r['usda_recalculated'] != use:
        raise ValueError(f"Check USDA coverage for {r['id']}")
    if missing:
        r['missing_usda'] = missing
    if not use:
        return base
    for k, total in zip(fields, totals):
        if total.quantize(D('.01'), ROUND_HALF_UP) != D(str(r[k])):
            raise ValueError(f"Check USDA {k} for {r['id']}")
    r.setdefault('usda_rates', {}).update(rates)
    r['total'] = float(totals[0])
    weights = [(i, D(str(i.nutrition_grams or 0))) for i in r['items']]
    grams = sum(g for _, g in weights)
    oil = sum(g for i, g in weights if foods[i.code]['category'] == 'OIL')
    suspect_weight = r['category'] in STANDALONE and (oil >= 100 or any(g >= 1000 for _, g in weights))
    if not (0 < totals[0] < 4000 and 1 <= grams < 2000) or suspect_weight:
        r['portion_issue'] = f'После пересчёта USDA {totals[0]:.2f} ккал и {grams:.2f} г на порцию'
        if suspect_weight:
            r['portion_issue'] += f', в том числе {oil:.2f} г жира для приготовления' if oil >= 100 else ', от 1 кг в одной строке'
    return totals[0]


def line_kcal(r, i, foods):
    return r.get('usda_rates', {}).get(i.key, foods[i.code]['kcal'])


def check(r, foods, profiles=None):
    raw = [' '.join(html.unescape(s).split()) for s in r['original']]
    src = D(str(r['src']))
    total = sum(D(str(i.grams)) * D(str(foods[i.code]['kcal'])) / 100 for i in r['items']
                if not (i.taste and i.qty is None))
    if total != D(str(r['total'])):
        raise ValueError(f"Check dictionary calculation for {r['id']}")
    for i in r['items']:
        if i.edible is not None:
            if not 0 < i.edible <= i.grams:
                raise ValueError(f"Check edible weight for {r['id']}")
            rate = profiles[i.code, i.key[0]][0]
            total += (D(str(i.edible)) * rate - D(str(i.grams)) * D(str(foods[i.code]['kcal']))) / 100
            r.setdefault('usda_rates', {})[i.key] = float(rate)
            r['total'] = float(total)
    if (r['url'] == 'https://eda.rambler.ru/recepty/vypechka-deserty/nezhnij-zavarnoj-tort-so-smetannim-kremom-37694'
            and len(r['items']) == len(raw) + 2):
        raw.extend(['Сметана жирностью выше 20%, 700 г', 'Сахар, 150 г'])
    items = r['items'] if r.get('review_amounts') else ()
    if r.get('usda_recalculated') is not None:
        total = verify_usda(r, foods, profiles, total, src)
        issue = r.get('source_issue') or r.get('missing_usda') or r.get('portion_issue')
        expected = status(total, D(0), items, issue)
    else:
        expected = status(total, src, items, r.get('source_issue'))
    if not (r['category'] and r['complete'] and r['items'] and r['title']
            and r['yield'] == str(r['servings']) and raw == [i.text for i in r['items']]
            and D(r['nutrition']['calories'].split()[0]) == src
            and total.quantize(D('.01'), ROUND_HALF_UP) == D(str(r['kcal'])) and expected == r['status']):
        raise ValueError(f"Check snapshot, source and threshold for {r['id']}")


def simulate(r, foods, rules):
    total = D(str(r['total']))
    changed = []
    for i in r['items']:
        rule = rules.get((i.name, i.code))
        if not rule or not i.grams:
            continue
        weight, kcal = rule
        old = grams = D(str(i.grams))
        if weight:
            if i.unit != 'PIECE':
                continue
            grams = (D(str(i.qty)) * weight / r['servings']).quantize(D('.01'), ROUND_HALF_UP)
        total += (grams * kcal - old * D(str(foods[i.code]['kcal']))) / 100
        changed.append(i.name)
    if changed:
        return ', '.join(changed), total.quantize(D('.01'), ROUND_HALF_UP), status(total, D(str(r['src'])))


def features(r):
    # Repeated occurrences of the same ingredient in one recipe are a single observation.
    amounts = Counter()
    for i in r['items']:
        if i.qty and i.unit != 'PINCH':
            amounts[i.key] += i.qty / r['servings']
    return amounts


def split(recipes):
    unique = {}
    for r in recipes:
        signature = str(sorted((k, round(q, 5)) for k, q in features(r).items()))
        r['fold'] = zlib.crc32(signature.encode()) % FOLDS
        if not r['duplicate_of'] and r['src'] > 0:
            unique.setdefault(signature, r)
    return list(unique.values())


def fit(train, foods):
    """Estimate kcal per source unit, using the median residual per unit in other dishes.
    These coefficients describe the publisher's totals, not nutritional ground truth.
    """
    base = defaultdict(list)
    occurrences = defaultdict(list)
    errors = []
    for j, r in enumerate(train):
        errors.append(r['src'])
        for i in r['items']:
            if i.qty and i.unit != 'PINCH':
                base[i.key].append(i.nutrition_grams * line_kcal(r, i, foods) / 100 * r['servings'] / i.qty)
        for key, q in features(r).items():
            occurrences[key].append((j, q))
    rates = {k: median(v) for k, v in base.items()}
    for k, entries in occurrences.items():
        for j, q in entries:
            errors[j] -= rates[k] * q
    keys = sorted((k for k in occurrences if len(occurrences[k]) >= MIN_SAMPLES),
                  key=lambda k: -len(occurrences[k]))
    for _ in range(15):
        for k in keys:
            entries = occurrences[k]
            change = max(-rates[k], median(errors[j] / q for j, q in entries))
            rates[k] += change
            for j, q in entries:
                errors[j] -= change * q
    return {k: (len(entries), rates[k], median(abs(errors[j] / q) for j, q in entries))
            for k, entries in occurrences.items()}


def family(key, foods):
    _, unit, code = key
    category = foods[code]['category']
    if unit in ('SLICE', 'CAN', 'PACKAGE'):
        return 'pack'
    if unit in ('TSP', 'TBSP', 'GLASS', 'CUP'):
        return 'volume'
    if unit not in ('G', 'KG', 'ML', 'L'):
        return 'count'
    if category in ('DAIRY', 'MEAT', 'FISH'):
        return category.lower()
    if code in ('bulgur', 'rice', 'oats', 'pasta', 'buckwheat', 'corn_grits', 'beans',
                'lentils', 'chickpeas', 'dry_peas', 'quinoa', 'millet', 'pearl_barley'):
        return 'state'
    if code in ('puff_pastry', 'bread_dough', 'shortcrust_pastry', 'filo_pastry'):
        return 'pastry'
    return 'other'


def extreme(i):
    if i.qty is None or i.grams is None:
        return False
    return ((i.unit in ('L', 'KG') and i.qty >= 10 and i.grams >= 2000)
            or (i.unit in ('HEAD', 'SLICE', 'TBSP', 'PIECE') and i.qty >= 100 and i.grams >= 1000)
            or (i.unit in ('CAN', 'GLASS') and i.qty >= 30 and i.grams >= 1000))


def diagnose(r, foods, model):
    gap = r['src'] - r['total']
    amounts = features(r)
    kcal = Counter()
    lines = defaultdict(list)
    for i in r['items']:
        kcal[i.key] += i.nutrition_grams * line_kcal(r, i, foods) / 100
        lines[i.key].append(i)
    shifts = {}
    for k, q in amounts.items():
        n, rate, noise = model.get(k, (0, 0, 0))
        delta = q * rate - kcal[k]
        if n >= MIN_SAMPLES and abs(delta) > 3 * q * noise:
            shifts[k] = delta
    residual = gap - sum(shifts.values())
    lead = max(shifts, key=lambda k: shifts[k] / gap, default=None) if gap else None
    explained = abs(residual) <= min(abs(gap) / 2, r['src'] / 4)
    ranked = sorted(kcal, key=kcal.get, reverse=True)
    anomaly = next((k for k in ranked if (kcal[k] or r.get('review_amounts'))
                    and any(extreme(i) for i in lines[k])), None)
    fryer = next((i.key for i in r['items'] if frying_oil(i)), None)
    rare = next((k for k in ranked if kcal[k] >= .30 * r['total'] and
                 model.get(k, (0,))[0] < MIN_SAMPLES), None)
    if r.get('source_issue'):
        group, focus, basis = 'source', ranked[0], 'Проверка состава'
    elif anomaly:
        group, focus, basis = 'quantity', anomaly, 'Проверка количества'
    elif fryer and r.get('review_amounts'):
        group, focus, basis = 'oil', fryer, 'Масло для фритюра'
    elif r.get('portion_issue'):
        group, focus, basis = 'portion', ranked[0], 'Проверка порции'
    elif r.get('missing_usda'):
        group, focus, basis = 'usda', r['missing_usda'][0], 'Проверка USDA'
    elif explained and lead and abs(gap - shifts[lead]) <= abs(gap) / 2:
        focus = lead
        group = family(lead, foods)
        if foods[lead[2]]['category'] == 'OIL' and shifts[lead] < -.9 * kcal[lead]:
            group = 'oil'
        basis = 'Один основной вклад'
    elif explained and len(shifts) >= 2:
        group, focus, basis = 'multi', lead, 'Совместный вклад'
    elif rare:
        group, focus, basis = 'rare', rare, 'Мало наблюдений'
    else:
        group, focus, basis = 'manual', ranked[0], 'Проверить вручную'
    if group in ('rare', 'manual') and gap < 0:
        # Additional clue only when the statistical comparison was inconclusive.
        for k in ranked:
            if (foods[k[2]]['category'] == 'OIL' and kcal[k] >= 400
                    and abs(gap + kcal[k]) <= abs(gap) / 4
                    and re.search(r'фритюр|обжар|жарить|салфет|полотен', k[0] + ' ' + (r['steps'] or ''), re.I)):
                group, focus, basis = 'oil', k, 'Проверка по шагам'
                break
    return group, focus, basis, kcal, lines, shifts, residual


def details(r, foods, model):
    group, key, basis, kcal, lines, shifts, residual = diagnose(r, foods, model)
    _, unit, code = key
    food = foods[code]
    n = model.get(key, (0,))[0]
    mapped = ' + '.join(i.text for i in lines[key])
    grams = sum(i.nutrition_grams for i in lines[key])
    rate = line_kcal(r, lines[key][0], foods)
    values = f"{grams:.2f} г на порцию × {rate:g} ккал / 100 г = {kcal[key]:.2f} ккал."
    weight = (food['weights'] or {}).get(unit)
    if weight is None and unit in ('PIECE', 'HEAD', 'CLOVE', 'SLICE'):
        weight = food['piece']
    if weight is None and unit in ('TBSP', 'TSP', 'GLASS') and food['density']:
        weight = food['density'] * {'TBSP': 15, 'TSP': 5, 'GLASS': 200}[unit]
    # Exact recipe names and steps may override the dictionary. Use the actual portion, allowing for
    # rounding to 0.01 g on the whole line and again on division by servings.
    measures = {'PIECE': 'штуку', 'GLASS': 'стакан', 'TBSP': 'столовую ложку'}
    quantity = sum(i.qty or 0 for i in lines[key])
    if any(i.edible is not None for i in lines[key]):
        values = f"Для закупки {sum(i.grams for i in lines[key]):.2f} г. Съедобная часть " + values
    elif (unit in measures and quantity > 0 and weight
            and abs(grams - weight * quantity / r['servings']) > .01 * len(lines[key])):
        decimals = 1 if unit == 'TBSP' else 0
        actual = f"{grams * r['servings'] / quantity:.{decimals}f}"
        values = f"В этом рецепте около {actual} г на {measures[unit]}. " + values
    elif weight:
        values = f'Масса единицы в SmartMeal — {weight:g} г. ' + values
    if group == 'source':
        reason = r['source_issue']
        mapped = 'Проверить весь состав'
        values = ''
    elif group == 'portion':
        reason = r['portion_issue']
    elif group == 'usda':
        reason = 'Нет профиля USDA для ' + ', '.join(dict.fromkeys(k[0] for k in r['missing_usda']))
    elif group == 'quantity':
        reason = 'Количество уже есть в исходной строке. Проверить масштаб и единицу.'
    elif basis == 'Масло для фритюра':
        reason = 'Из строки неизвестно, сколько масла осталось в готовой порции. Нужна проверка съеденной массы.'
    elif group == 'rare':
        reason = f"Строка даёт {100 * kcal[key] / r['total']:.0f}% калорий. В сравнении меньше пяти примеров. Причина не подтверждена."
    elif group == 'manual':
        reason = 'Это крупнейший вклад в расчёт. Причину расхождения выделить не удалось.'
    elif basis == 'Проверка по шагам':
        reason = 'В шагах есть признак жарки или удаления жира. В расчёт попало всё масло. Сколько осталось в блюде, неизвестно.'
    elif group == 'multi':
        reason = 'Разницу воспроизводит сочетание строк. Проверить как положительные, так и отрицательные вклады.'
    else:
        reason = f"По другим рецептам вклад этой строки у источника оценивается в {kcal[key]+shifts[key]:.2f} ккал."
    signal = basis in ('Один основной вклад', 'Совместный вклад')
    extra = sorted(shifts, key=lambda k: -abs(shifts[k])) if signal else []
    effects = ' | '.join(f"{lines[k][0].name} ({k[1]}) {shifts[k]:+.2f}" for k in extra)
    top = sorted(kcal, key=kcal.get, reverse=True)[:3]
    nutrients = r['nutrition']
    p, f, c = [float(nutrients[a + 'Content'].split()[0]) for a in ('protein', 'fat', 'carbohydrate')]
    flags = []
    if abs(r['total'] - r['src']) <= 10:
        flags.append('Разница до 10 ккал')
    if abs(4*p + 9*f + 4*c - r['src']) > max(25, .25*r['src']):
        flags.append('Проверить БЖУ источника')
    if signal and n < 8:
        flags.append('Только 5–7 примеров для основной строки')
    if signal and abs(residual) > .1*r['src']:
        flags.append('Остаток свыше 10%')
    taste = [i.name for i in r['items'] if i.taste and not i.grams and foods[i.code]['kcal'] >= 300
             and foods[i.code]['category'] != 'SPICE']
    if taste:
        flags.append('Без веса, по вкусу — ' + ', '.join(taste))
    for product in dict.fromkeys(i.code for i in r['items'] if i.grams):
        source_id = foods[product]['fdc']
        issue = FDC_CHECKS.get((product, source_id))
        if issue:
            flags.append(f'Проверить {product} — FDC {source_id} описывает {issue}')
    gap = r['total'] - r['src']
    causes = []
    if r.get('source_issue'):
        causes.append(r['source_issue'])
    if r.get('missing_usda'):
        causes.append('Расхождение свыше 25% без полного расчёта USDA')
    elif r.get('portion_issue'):
        causes.append(r['portion_issue'])
    elif r.get('usda_recalculated') is None and status(D(str(r['total'])), D(str(r['src']))) == REVIEW:
        causes.append('Расхождение свыше 25%')
    if r.get('review_amounts'):
        if any(extreme(i) for i in r['items']):
            causes.append('Аномальное количество')
        if any(frying_oil(i) for i in r['items']):
            causes.append('Масло для фритюра')
    return {
        'Название': r['title'], 'Группа': GROUPS[group][0], 'Основание': basis,
        'Причина статуса': ' | '.join(causes),
        'Категория': r['category'], 'Порций': r['servings'],
        'Еда, ккал': r['src'], 'SmartMeal, ккал': r['kcal'],
        'Разница, ккал': round(gap, 2), 'Разница, %': round(100 * gap / r['src'], 2) if r['src'] else '',
        'Строка для проверки': mapped, 'Продукт': '' if group == 'source' else food['ru'],
        'Код продукта': '' if group == 'source' else code,
        'Единица': '' if group == 'source' else unit or ('по вкусу' if any(i.taste for i in lines[key]) else ''),
        'Расчёт строки': values, 'Почему проверить': reason,
        'Как проверить': GROUPS[group][1], 'Других рецептов с такой строкой': '' if group == 'source' else n,
        'Вклады по модели, Еда минус SmartMeal, ккал': effects,
        'Остаток модели, ккал (абс.)': round(abs(residual), 2) if signal else '',
        'Крупнейшие вклады SmartMeal, ккал': ' | '.join(
            f"{lines[k][0].name} {kcal[k]:.2f}" for k in top if kcal[k]),
        'Дополнительно': ' | '.join(flags),
        'Б/Ж/У Еды, г': f'{p:g} / {f:g} / {c:g}',
        'Б/Ж/У SmartMeal, г': f"{r['p']:g} / {r['f']:g} / {r['c']:g}",
        'Все строки': ' | '.join(i.text for i in r['items']),
        'Ссылка': r['url'], 'ID': r['id'], 'Дубль рецепта': r['duplicate_of'] or '',
        'Самостоятельная категория без дубля': 'Да' if eligible(r) else 'Нет',
        'Сценарий, продукты': r.get('changes', ''), 'Сценарий, ккал': r.get('scenario_kcal', ''),
        'Статус в сценарии': r.get('scenario_status', ''),
    }


def eligible(r):
    return r['category'] in STANDALONE and not r['duplicate_of']


def scenarios(recipes, foods):
    results = defaultdict(list)
    tests = [(k[0], {k: v}) for k, v in SCENARIOS.items()]
    tests.extend([('weights', WEIGHTS_AND_CREAM), ('priority', FIRST_PRODUCTS),
                  ('products', PRODUCTS), ('all', SCENARIOS)])
    for label, rules in tests:
        counts = Counter()
        for r in recipes:
            trial = simulate(r, foods, rules)
            if not trial:
                continue
            names, kcal, new = trial
            counts[r['status'], new] += 1
            if label not in ('all', 'weights', 'priority'):
                continue
            if label == 'weights' and not (r['status'] == ACTIVE and new == REVIEW):
                continue
            row = {
                'Название': r['title'], 'Продукты': names, 'Категория': r['category'],
                'Статус': r['status'], 'Статус в сценарии': new, 'Еда, ккал': r['src'],
                'SmartMeal, ккал': r['kcal'], 'Сценарий, ккал': kcal,
                'Самостоятельная категория без дубля': 'Да' if eligible(r) else 'Нет',
                'Все строки': ' | '.join(i.text for i in r['items']), 'Ссылка': r['url'], 'ID': r['id'],
            }
            results[label].append(row)
            if label == 'all':
                r['changes'], r['scenario_kcal'], r['scenario_status'] = trial
        print(label, dict(counts))
    return results


def write_csv(path, rows):
    if not rows:
        return
    with path.open('w', encoding='utf-8-sig', newline='') as f:
        out = csv.writer(f, delimiter=';')
        out.writerow(rows[0].keys())
        for row in rows:
            out.writerow(["'" + s if isinstance(s, str) and s.lstrip().startswith(('=', '+', '-', '@'))
                          else s for s in row.values()])


def references(archives, recipes, foods):
    """Cross-check saved FDC IDs against the supplied USDA bulk CSV releases."""
    names = {}
    energy = defaultdict(dict)
    ids = {v['fdc'] for v in foods.values() if v['fdc']}
    for path in archives:
        with zipfile.ZipFile(path) as archive:
            for entry in archive.namelist():
                filename = Path(entry).name
                if filename not in ('food.csv', 'food_nutrient.csv'):
                    continue
                with io.TextIOWrapper(archive.open(entry), encoding='utf-8-sig') as file:
                    for row in csv.DictReader(file):
                        key = row['fdc_id']
                        if key not in ids:
                            continue
                        if filename == 'food.csv':
                            names[key] = row['description']
                        elif row['nutrient_id'] in ('1008', '2047', '2048'):
                            energy[key][row['nutrient_id']] = row['amount']
    if ids - names.keys():
        raise ValueError(f'Missing USDA records: {sorted(ids - names.keys())}')
    counts = Counter((r['status'], code) for r in recipes for code in {i.code for i in r['items'] if i.grams})
    result = []
    for code, food in foods.items():
        key = food['fdc']
        if not key:
            continue
        result.append({
            'Код': code, 'Продукт': food['ru'], 'Задано': food['source'], 'FDC ID': key,
            'Поисковый запрос': food['query'], 'Описание USDA': names[key],
            'Ккал в SmartMeal на 100 г': food['kcal'],
            **{f'Ккал FDC {n}': energy[key].get(n, '') for n in ('1008', '2047', '2048')},
            'Встречается в NEEDS_REVIEW с весом': counts[REVIEW, code],
            'Встречается в ACTIVE с весом': counts[ACTIVE, code],
            'Замечание': FDC_CHECKS.get((code, key), ''),
            'USDA': f'https://fdc.nal.usda.gov/food-details/{key}/nutrients',
        })
    return sorted(result, key=lambda row: (not bool(row['Замечание']), row['Код']))


def summarize(rows):
    groups = defaultdict(list)
    for row in rows:
        groups[row['Группа']].append(row)
    summary = []
    for name, members in sorted(groups.items(), key=lambda p: -len(p[1])):
        above = sum(r['Разница, ккал'] > 0 for r in members)
        below = sum(r['Разница, ккал'] < 0 for r in members)
        summary.append({
            'Группа': name, 'Всего': len(members), 'Доля, %': round(100 * len(members) / len(rows), 2),
            'Выше': above, 'Ниже': below, 'Совпадают': len(members) - above - below,
            'Самостоятельная категория без дубля': sum(r['Самостоятельная категория без дубля'] == 'Да' for r in members),
            'Как проверить': members[0]['Как проверить'],
        })
    return summary


def write_html(path, stamp, rows, summary):
    template = Path(__file__).with_name('report.html').read_text(encoding='utf-8')
    data = {
        'date': datetime.strptime(stamp, '%Y%m%d').strftime('%d.%m.%Y'),
        'columns': list(rows[0]) if rows else [],
        'values': [list(row.values()) for row in rows],
        'groups': summary,
    }
    # Keep untrusted recipe text inside the JSON block, including literal </script>.
    payload = json.dumps(data, ensure_ascii=False, default=str, separators=(',', ':')).replace('<', r'\u003c')
    path.write_text(template.replace('__DATA__', payload), encoding='utf-8')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('snapshot', type=Path)
    parser.add_argument('output', type=Path)
    parser.add_argument('date', help='Snapshot date, YYYYMMDD')
    parser.add_argument('--before-source-review', action='store_true',
                        help='Use for historical snapshots from before recipe source checks in phase 25.3')
    parser.add_argument('--usda', nargs='+', type=Path, help='Optional SR Legacy and Foundation CSV ZIP files')
    args = parser.parse_args()
    with args.snapshot.open(encoding='utf-8') as f:
        header = json.loads(next(f))
        foods = header['dictionary']
        profiles = usda_profiles(header.get('review_yields', False))
        review_amounts = header.get('review_amounts', False)
        gaps = reviewed_gaps() if header.get('review_sources') and not args.before_source_review else None
        holds = reviewed_gaps('reviewed-recipe-holds.tsv') if header.get('review_yields') else None
        recipes = []
        for line in f:
            r = json.loads(line)
            r['items'] = [Line(*i) for i in r['items']]
            r['review_amounts'] = review_amounts
            if gaps is not None:
                r['source_issue'] = source_issue(r, gaps, holds)
            check(r, foods, profiles)
            recipes.append(r)
    if len({r['id'] for r in recipes}) != len(recipes):
        raise ValueError('Duplicate IDs in export')
    # V24 already includes the corrections simulated for the original V23 snapshot.
    trials = defaultdict(list) if review_amounts else scenarios(recipes, foods)
    unique = split(recipes)
    print('Recipes', Counter(r['status'] for r in recipes), 'comparison set', len(unique))
    rows = []
    for fold in range(FOLDS):
        model = fit((r for r in unique if r['fold'] != fold), foods)
        rows.extend(details(r, foods, model) for r in recipes if r['fold'] == fold and r['status'] == REVIEW)
    rows.sort(key=lambda r: (r['Группа'], r['Код продукта'], r['Единица'], r['Ссылка']))
    print(Counter(r['Основание'] for r in rows))
    summary = summarize(rows)
    for g in summary:
        print(g['Группа'], g['Всего'], g['Выше'], g['Ниже'], g['Самостоятельная категория без дубля'])
    args.output.mkdir(parents=True, exist_ok=True)
    if args.usda:
        write_csv(args.output / f'needs-review-usda-{args.date}.csv', references(args.usda, recipes, foods))
    write_html(args.output / f'needs-review-{args.date}.html', args.date, rows, summary)
    for data in trials.values():
        # Show newly flagged ACTIVE recipes first, followed by newly eligible ones.
        data.sort(key=lambda r: (r['Статус'] == r['Статус в сценарии'], r['Статус'], r['Название']))
    risks = [r for r in trials['all'] if r['Статус'] == ACTIVE and r['Статус в сценарии'] == REVIEW]
    for suffix, data in [('', rows), ('-groups', summary), ('-simulation', trials['all']),
                         ('-first-four-at-risk', trials['weights']), ('-priority', trials['priority']),
                         ('-active-at-risk', risks)]:
        write_csv(args.output / f'needs-review{suffix}-{args.date}.csv', data)


if __name__ == '__main__':
    main()
