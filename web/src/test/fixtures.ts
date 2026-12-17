import type { MealPlanResponse, RecipeSummary, VariantResponse } from '../api/types';

export const recipe = (id: string, title: string): RecipeSummary => ({
  id, code: id, locale: 'en', title, cuisine: { code: 'GREEK', name: 'Greek' }, category: null, cookTimeMin: 20,
  difficulty: 'EASY', servings: 2, imageUrl: null, nutrition: { kcal: 500, protein: 30, fat: 20, carbs: 50, fiber: 5 },
  tags: [], status: 'ACTIVE',
});

const macros = { kcal: 1000, protein: 60, fat: 40, carbs: 100 };

export const variant = (variantNo: number, selected: boolean, manual = false): VariantResponse => ({
  dayNo: 1, variantNo, manual, selected, score: 0.9, withinTolerance: true, totals: macros, remaining: macros,
  estCostEur: manual ? null : 7.5,
  meals: manual ? [{
    mealNo: 1, slot: 'BREAKFAST', portionMultiplier: 1, nutrition: macros, costEur: null,
    recipe: recipe('r-manual', 'Manual omelette'),
  }] : [
    { mealNo: 1, slot: 'BREAKFAST', portionMultiplier: 1, nutrition: macros, costEur: 2.5,
      recipe: recipe(`r${variantNo}-1`, `Porridge ${variantNo}`) },
    { mealNo: 2, slot: 'DINNER', portionMultiplier: 1.25, nutrition: macros, costEur: 5,
      recipe: recipe(`r${variantNo}-2`, `Moussaka ${variantNo}`) },
  ],
});

export const plan = (variants: VariantResponse[], status: 'DRAFT' | 'CONFIRMED' = 'DRAFT'): MealPlanResponse => ({
  id: 'p1', status, startDate: '2026-12-15', days: 1, mealsPerDay: 2, target: { kcal: 2000, protein: 120, fat: 70, carbs: 220 },
  budgetEur: 20, cuisines: [],
  slots: [{ mealNo: 1, slot: 'BREAKFAST', kcalShare: 0.4 }, { mealNo: 2, slot: 'DINNER', kcalShare: 0.6 }],
  dayPlans: [{ dayNo: 1, date: '2026-12-15', variants }],
  selectedCostEur: 7.5, remainingBudgetEur: 12.5, createdAt: '2026-12-15T10:00:00Z', confirmedAt: null,
});
