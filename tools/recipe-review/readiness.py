"""Compare two ordered readiness.sql exports and the corresponding Redis HGETALL dumps."""
import argparse
import csv
import json
from collections import Counter
from contextlib import ExitStack
from decimal import Decimal
from itertools import zip_longest
from pathlib import Path

from review import ACTIVE, REVIEW, STANDALONE, Line


def prices(path):
    lines = path.read_text().splitlines()
    result = dict(zip(lines[::2], lines[1::2]))
    if not result.pop('calculated-at', None) or len(lines) != 2 * (len(result) + 1):
        raise ValueError(f'Incomplete or duplicate Redis entries in {path}')
    return {key: Decimal(value) for key, value in result.items()}


def reason(recipe, review):
    if recipe['status'] == ACTIVE:
        return '', ''
    if recipe['status'] == REVIEW:
        row = review[recipe['id']]
        return row['Группа'], row['Почему проверить']
    problems = []
    if not recipe['category']:
        problems.append('Нет категории, фильтр напитков или брожения')
    for values in recipe['items']:
        item = Line(*values)
        if not item.code:
            problems.append(f'Нет привязки — {item.text}')
        elif item.grams is None:
            problem = 'Нет количества' if item.qty is None else 'Нет массы'
            problems.append(f'{problem} — {item.text}')
    if not problems:
        raise ValueError(f"Unexplained status for {recipe['id']}")
    return problems[0].split(' — ')[0], ' | '.join(problems)


def details(recipe, price):
    return [recipe['status'], recipe['category'], recipe['usda_recalculated'],
            *(recipe[k] for k in ('kcal', 'p', 'f', 'c', 'fiber')),
            ' | '.join(recipe['allergens'] or []), ' | '.join(recipe['tags'] or []), price]


def changes(old, new):
    lines = []
    for before, after in zip_longest(old['items'], new['items']):
        if before == after:
            continue
        if not after or (before and before[6] != after[6]):
            raise ValueError(f"Original ingredient lost for {old['id']}")
        item = Line(*after)
        prev = f"{before[4] or 'без кода'} {before[3] if before[3] is not None else 'без массы'}" if before else 'Из шага'
        lines.append(f'{item.text} ({prev} → {item.code} {item.grams}, для КБЖУ {item.nutrition_grams})')
    return ' | '.join(lines)


def split_reports(comparison, imported):
    with ExitStack() as stack:
        rows = csv.DictReader(stack.enter_context(comparison.open(encoding='utf-8-sig')), delimiter=';')

        def report(name):
            path = comparison.with_name(name + '.csv')
            stream = stack.enter_context(path.open('w', encoding='utf-8-sig', newline=''))
            writer = csv.DictWriter(stream, fieldnames=rows.fieldnames, delimiter=';')
            writer.writeheader()
            return writer

        known = {}
        if imported:
            with imported.open(encoding='utf-8-sig') as source:
                known = {row['ID']: None for row in csv.DictReader(source, delimiter=';')
                         if row['Проблемных строк'] == '1' and row['Причина'] == 'Без кода, граммы или килограммы'}
        active, remaining, changed = report('active'), report('remaining'), report('changes')
        pairs = [(key, key[:-2] + 'после') for key in rows.fieldnames if key.endswith(' до')]
        for row in rows:
            (active if row['Статус после'] == ACTIVE else remaining).writerow(row)
            if row['Изменения строк, г на порцию'] or any(row[a] != row[b] for a, b in pairs):
                changed.writerow(row)
            if row['ID'] in known and row['Статус до'] == 'IMPORTED':
                known[row['ID']] = row
        if imported:
            report('mass-known').writerows(row for row in known.values() if row)


def compare(args):
    with args.review.open(encoding='utf-8-sig') as source:
        review = {row['ID']: row for row in csv.DictReader(source, delimiter=';')}
    old_prices, new_prices = prices(args.old_prices), prices(args.new_prices)
    groups, moves = Counter(), Counter()
    fields = ['Статус', 'Категория', 'USDA', 'Ккал', 'Белки', 'Жиры', 'Углеводы', 'Клетчатка',
              'Аллергены', 'Теги', 'Цена EUR']
    args.output.mkdir(parents=True, exist_ok=True)
    comparison = args.output / 'comparison.csv'
    with args.before.open() as before, args.after.open() as after, comparison.open(
            'w', encoding='utf-8-sig', newline='') as out:
        writer = csv.writer(out, delimiter=';')
        writer.writerow(['ID', 'Рецепт', 'Порции', 'Ккал источника',
                         *(f'{name} {when}' for when in ('до', 'после') for name in fields),
                         'Изменения строк, г на порцию', 'Группа', 'Причина', 'Ссылка'])
        last = ''
        for old, new in zip_longest(map(json.loads, before), map(json.loads, after)):
            if not old or not new or old['id'] <= last or any(
                    old[k] != new[k] for k in ('id', 'duplicate_of', 'url', 'servings', 'src')):
                raise ValueError(f'Unexpected ID, source or duplicate after {last}')
            last = old['id']
            if new['duplicate_of']:
                continue
            group, why = reason(new, review)
            groups[group or ACTIVE] += 1
            if old['status'] != new['status']:
                moves[old['status'], new['status'], new['category'] in STANDALONE] += 1
            values = []
            for recipe, costs in ((old, old_prices), (new, new_prices)):
                price = costs.pop(last, None) if recipe['status'] == ACTIVE else None
                values.extend(details(recipe, price))
            writer.writerow([last, new['title'], new['servings'], new['src'], *values,
                             changes(old, new), group, why, new['url']])
    if old_prices or new_prices:
        raise ValueError('Redis contains recipes outside ACTIVE without duplicates')
    split_reports(comparison, args.imported)
    print(groups, moves)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--imported', type=Path, help='Phase 25.3 CSV for the historical mass-known sample')
    for name in ('before', 'after', 'old_prices', 'new_prices', 'review', 'output'):
        parser.add_argument(name, type=Path)
    compare(parser.parse_args())
