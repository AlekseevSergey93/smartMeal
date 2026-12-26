import unittest
from decimal import Decimal as D
from pathlib import Path
from tempfile import TemporaryDirectory

from review import (ACTIVE, REVIEW, SCENARIOS, Line, details, diagnose, fit, reviewed_gaps,
                    simulate, source_issue, split, status, usda_profiles, verify_usda, write_html)


class ReviewTest(unittest.TestCase):
    def setUp(self):
        self.foods = {'egg': {'kcal': 143, 'category': 'OTHER'}, 'sugar': {'kcal': 400, 'category': 'OTHER'}}
        self.egg = Line('Перепелиное яйцо', 2, 'PIECE', 50, 'egg', False, 'Перепелиное яйцо, 2 штуки')
        self.sugar = Line('Сахар', 20, 'G', 10, 'sugar', False, 'Сахар, 20 г')
        self.recipe = dict(src=55, total=111.5, servings=2, duplicate_of=None, items=[self.egg, self.sugar])

    def test_threshold_uses_unrounded_total_and_half_up_ratio(self):
        for kcal in ('125', '75', '125.0049', '74.9951'):
            self.assertEqual(ACTIVE, status(D(kcal), D(100)))
        for kcal in ('125.005', '74.995'):
            self.assertEqual(REVIEW, status(D(kcal), D(100)))
        self.assertEqual(ACTIVE, status(D('15'), D(0)))

    def test_usda_verification_uses_the_initial_deviation_and_checks_every_macro(self):
        pork = Line('Свиная вырезка', 100, 'G', 100, 'pork', False, 'Свиная вырезка, 100 г')
        foods = {'pork': dict(source='MANUAL', category='MEAT')}
        r = dict(id='sample', category='MAIN', items=[pork], usda_recalculated=True,
                 kcal=120, p=20.65, f=3.53, c=0, fiber=0)
        profiles = usda_profiles()
        self.assertEqual(D(120), verify_usda(r, foods, profiles, D('125.001'), D(100)))
        with self.assertRaisesRegex(ValueError, 'USDA p'):
            verify_usda(dict(r, p=1), foods, profiles, D(236), D(100))
        with self.assertRaisesRegex(ValueError, 'coverage'):
            verify_usda(r, foods, profiles, D(125), D(100))

    def test_incomplete_profiles_and_oversized_portions_remain_distinguishable(self):
        r = dict(id='missing', items=[self.egg], usda_recalculated=False)
        self.assertEqual(D(143), verify_usda(r, {'egg': dict(source='MANUAL')}, {}, D(143), D(100)))
        self.assertEqual([self.egg.key], r['missing_usda'])
        oil = self.egg._replace(name='Масло', code='oil', grams=100)
        r = dict(id='oil', items=[oil], category='MAIN', usda_recalculated=True,
                 kcal=884, p=0, f=100, c=0, fiber=0)
        foods = {'oil': dict(source='FDC', category='OIL', kcal=884, p=0, f=100, c=0, fiber=0)}
        verify_usda(r, foods, {}, D(884), D(100))
        self.assertIn('100.00 г', r['portion_issue'])

    def test_no_training_leak_from_reordered_or_scaled_composition(self):
        other = dict(self.recipe, servings=4, items=[self.sugar._replace(qty=40), self.egg._replace(qty=4)])
        duplicate = dict(self.recipe, items=[self.sugar], duplicate_of='existing')
        self.assertEqual([self.recipe], split([self.recipe, other, duplicate]))
        self.assertEqual(self.recipe['fold'], other['fold'])

    def test_quantity_checks_do_not_require_a_calorie_difference(self):
        oil = self.sugar._replace(name='Масло для фритюра', qty=None, grams=0, taste=True)
        bulk = self.egg._replace(qty=300, grams=1275)
        for line, group in [(oil, 'oil'), (bulk, 'quantity')]:
            recipe = dict(self.recipe, total=55, items=[line], review_amounts=True)
            self.assertEqual(REVIEW, status(D(55), D(55), [line]))
            self.assertEqual(group, diagnose(recipe, self.foods, {})[0])
        self.assertEqual(ACTIVE, status(D(55), D(55), [bulk._replace(grams=200)]))

    def test_report_supports_frying_oil_without_a_unit(self):
        oil = Line('Масло для фритюра', None, None, 0, 'oil', True, 'Масло для фритюра, по вкусу')
        foods = {code: dict(ru=code, category='OIL', kcal=884, weights={}, fdc=None)
                 for code in ('oil', 'sugar')}
        recipe = dict(self.recipe, items=[oil, self.sugar], review_amounts=True, title='Тест', category='MAIN',
                      kcal=55, total=55, p=0, f=0, c=0, url='', id='1',
                      nutrition={k + 'Content': '0 г' for k in ('fat', 'protein', 'carbohydrate')})
        row = details(recipe, foods, {})
        self.assertEqual('по вкусу', row['Единица'])
        self.assertEqual('Масло для фритюра', row['Причина статуса'])

    def test_zero_kcal_standalone_has_a_reason_even_with_zero_source(self):
        foods = {'salt': dict(ru='Соль', category='SPICE', kcal=0, weights={}, fdc=None)}
        salt = Line('Соль', 400, 'G', 100, 'salt', False, 'Соль, 400 г')
        recipe = dict(self.recipe, items=[salt], title='Тест', category='MAIN', review_amounts=True,
                      src=0, kcal=0, total=0, p=0, f=0, c=0, url='', id='1',
                      nutrition={k + 'Content': '0 г' for k in ('fat', 'protein', 'carbohydrate')})
        recipe['source_issue'] = source_issue(recipe, {})
        self.assertEqual(REVIEW, status(D(0), D(0), [salt], recipe['source_issue']))
        row = details(recipe, foods, {})
        self.assertIn('Нулевая калорийность', row['Причина статуса'])
        self.assertEqual('', row['Разница, %'])
        self.assertEqual('', row['Код продукта'])
        self.assertIsNone(source_issue(dict(recipe, category='DRINK'), {}))

    def test_source_review_requires_all_named_lines_weighed_for_that_url(self):
        gaps = reviewed_gaps()
        url = next(url for url in gaps if url.endswith('-58404'))
        oil = self.sugar._replace(name='Оливковое масло')
        fish = self.egg._replace(name='Сёмга')
        recipe = dict(self.recipe, url=url, category='SNACK', items=[oil])
        self.assertIsNone(source_issue(dict(recipe, url=url + '1'), gaps))
        for line in (fish._replace(grams=0), fish._replace(taste=True), fish._replace(name='Форель')):
            issue = source_issue(dict(recipe, items=[oil, line]), gaps)
            self.assertEqual(gaps[url][1], issue)
            self.assertEqual(REVIEW, status(D(55), D(55), [oil, line], issue))
        self.assertIsNone(source_issue(dict(recipe, items=[oil, fish]), gaps))

    def test_exact_source_hold_does_not_follow_changed_amount(self):
        holds = reviewed_gaps('reviewed-recipe-holds.tsv')
        url = next(url for url in holds if url.endswith('-175413'))
        leek = self.sugar._replace(text='Лук-порей, 25 головок')
        recipe = dict(self.recipe, url=url, category='SOUP', items=[leek])
        self.assertEqual(holds[url][1], source_issue(recipe, {}, holds))
        recipe['items'] = [leek._replace(text='Лук-порей, 25 г')]
        self.assertIsNone(source_issue(recipe, {}, holds))

    def test_usda_recalculation_uses_edible_weight_and_root_profile(self):
        item = Line('Корень сельдерея', 1, 'PIECE', 100, 'celery', False, 'Корень сельдерея, 1 штука', 80)
        recipe = dict(id='test', items=[item], category='MAIN', usda_recalculated=True,
                      kcal=33.60, p=1.20, f=0.24, c=7.36, fiber=1.44)
        foods = {'celery': dict(source='FDC', category='VEGETABLE', kcal=14)}
        self.assertEqual(D('33.6'), verify_usda(recipe, foods, usda_profiles(), D('33.6'), D(10)))
        self.assertEqual(100, item.grams)

    def test_bread_weight_comes_from_the_recipe_portion(self):
        foods = {'bread': dict(ru='Хлеб', category='GRAIN', kcal=238, weights={'PIECE': 80}, fdc=None)}
        bread = Line('Французский багет', 1, 'PIECE', 20.83, 'bread', False, 'Французский багет, 1 штука')
        recipe = dict(self.recipe, items=[bread], servings=12, title='Тест', category='SNACK',
                      kcal=49.58, total=49.5754, p=0, f=0, c=0, url='', id='1',
                      nutrition={k + 'Content': '0 г' for k in ('fat', 'protein', 'carbohydrate')})
        self.assertIn('около 250 г на штуку', details(recipe, foods, {})['Расчёт строки'])

    def test_recipe_specific_volumes_override_density_only_where_the_stored_weight_differs(self):
        for code, unit, grams, density, expected in (
                ('flour', 'GLASS', 32.5, .53, 'около 130 г на стакан'),
                ('flour', 'GLASS', 40, .53, 'около 160 г на стакан'),
                ('butter', 'TBSP', 3.55, .911, 'около 14.2 г на столовую ложку'),
                ('butter', 'TBSP', 3.42, .911, 'Масса единицы в SmartMeal — 13.665 г'),
                ('salmon', 'PIECE', 35, None, 'около 140 г на штуку')):
            with self.subTest(code=code, grams=grams):
                foods = {code: dict(ru=code, category='OTHER', kcal=100, weights={'PIECE': 300},
                                    density=density, fdc=None)}
                item = Line(code, 1, unit, grams, code, False, code)
                recipe = dict(self.recipe, items=[item], servings=4, title='Тест', category='MAIN',
                              kcal=grams, total=grams, p=0, f=0, c=0, url='', id='1',
                              nutrition={k + 'Content': '0 г' for k in ('fat', 'protein', 'carbohydrate')})
                self.assertIn(expected, details(recipe, foods, {})['Расчёт строки'])

    def test_small_sample_and_recurrent_differences(self):
        self.assertEqual('rare', diagnose(self.recipe, self.foods, {})[0])
        train = [dict(self.recipe, src=q*15, items=[self.egg._replace(qty=2*q, grams=50*q)])
                 for q in range(1, 7)]
        model = fit(train, self.foods)
        self.assertEqual((6, 15, 0), model[self.egg.key])
        self.assertEqual('count', diagnose(self.recipe, self.foods, model)[0])

    def test_multiple_terms_and_anomalies(self):
        third = self.sugar._replace(name='Пудра')
        recipe = dict(self.recipe, total=151.5, src=211.5, items=[self.egg, self.sugar, third])
        model = {self.egg.key: (10, 91.5, 0), self.sugar.key: (10, 6, 0), third.key: (10, 6, 0)}
        self.assertEqual('multi', diagnose(recipe, self.foods, model)[0])
        recipe['items'] = [self.sugar._replace(unit='KG', grams=50000, qty=100)]
        self.assertEqual('quantity', diagnose(recipe, self.foods, model)[0])

    def test_simulation_only_changes_the_named_product_and_measure(self):
        self.assertEqual(('Перепелиное яйцо', D('54.22'), ACTIVE), simulate(self.recipe, self.foods, SCENARIOS))
        for other in (self.egg._replace(unit='G'), self.egg._replace(name='Куриное яйцо')):
            self.assertIsNone(simulate(dict(self.recipe, items=[other]), self.foods, SCENARIOS))

    def test_html_data_cannot_close_script_tag(self):
        with TemporaryDirectory() as tmp:
            out = Path(tmp) / 'report.html'
            write_html(out, '20261220', [{'Название': '</script><img src=x>'}], [])
            self.assertNotIn('<img src=x>', out.read_text(encoding='utf-8'))


if __name__ == '__main__':
    unittest.main()
