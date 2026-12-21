import unittest
from decimal import Decimal as D
from pathlib import Path
from tempfile import TemporaryDirectory

from review import ACTIVE, REVIEW, SCENARIOS, Line, details, diagnose, fit, simulate, split, status, write_html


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
