"""Verify the offline recipe profiles against original FoodData Central CSV archives."""
import argparse
import csv
import io
import zipfile
from decimal import Decimal
from pathlib import Path

TABLE = Path(__file__).resolve().parents[2] / 'application/src/main/resources/usda-recipe-nutrients.tsv'


def rows(archive, name):
    member = next(p for p in archive.namelist() if Path(p).name == name + '.csv')
    with archive.open(member) as f:
        reader = csv.reader(io.TextIOWrapper(f, encoding='utf-8-sig'))
        next(reader)
        yield from reader


def verify(archives):
    with TABLE.open(encoding='utf-8') as f:
        profiles = [r for r in csv.reader(f, delimiter='\t') if r and not r[0].startswith('#')]
    ids = {r[2] for r in profiles}
    descriptions, values = {}, {}
    for path in archives:
        with zipfile.ZipFile(path) as archive:
            for food in rows(archive, 'food'):
                if food[0] in ids:
                    descriptions[food[0]] = food[2].strip()
            # FNDDS 2021–2023 uses nutrient numbers in food_nutrient, not FDC nutrient IDs.
            keys = ('203', '204', '205', '208', '291') if any('survey_food' in name for name in archive.namelist()) else (
                '1003', '1004', '1005', '1008', '1079')
            for nutrient in rows(archive, 'food_nutrient'):
                if nutrient[1] in ids and nutrient[2] in keys:
                    values[nutrient[1], keys.index(nutrient[2])] = nutrient[3]
    for code, names, fdc, kcal, protein, fat, carbs, fiber, label in profiles:
        expected = [protein, fat, carbs, kcal, fiber]
        found = [values.get((fdc, k), '') for k in range(5)]
        if descriptions.get(fdc) != label or any(
                bool(actual) != bool(wanted) or actual and Decimal(actual) != Decimal(wanted)
                for actual, wanted in zip(found, expected)):
            raise ValueError(f'{code} ({names}), FDC {fdc}: {descriptions.get(fdc)} {found}, expected {label} {expected}')
    print(f'Verified {len(profiles)} profiles, {len(ids)} USDA FoodData Central records')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('archives', type=Path, nargs='+')
    verify(parser.parse_args().archives)
