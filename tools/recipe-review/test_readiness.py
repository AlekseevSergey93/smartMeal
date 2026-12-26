import unittest

from readiness import changes, reason


class ReadinessTest(unittest.TestCase):
    def setUp(self):
        self.line = ['Корень сельдерея', 1, 'PIECE', 8, 'celery', False, 'Корень сельдерея, 1 штука', None]
        self.recipe = dict(id='one', status='IMPORTED', category='MAIN', items=[self.line])

    def test_imported_keeps_secondary_problems(self):
        self.line[3] = None
        self.recipe['category'] = None
        group, details = reason(self.recipe, {})
        self.assertIn('Нет категории', group)
        self.assertIn('Нет массы', details)

    def test_unknown_ingredient_does_not_hide_zero_amount(self):
        self.line[3:5] = [0, None]
        self.assertEqual('Нет привязки', reason(self.recipe, {})[0])

    def test_purchase_and_yield_are_visible_and_original_is_required(self):
        revised = self.line.copy()
        revised[3], revised[7] = 100, 80
        new = dict(self.recipe, items=[revised])
        self.assertIn('celery 100, для КБЖУ 80', changes(self.recipe, new))
        revised[6] = 'Другая строка'
        with self.assertRaises(ValueError):
            changes(self.recipe, new)
