// Contracts of the SmartMeal REST API (application/src/main/java/org/smart/meal/*/…Response|Request).
// BigDecimal values arrive as JSON numbers; ids are UUID strings; dates are ISO strings.

export type Locale = 'ru' | 'en';

// identity
export type Sex = 'MALE' | 'FEMALE';
export type ActivityLevel = 'SEDENTARY' | 'LIGHT' | 'MODERATE' | 'ACTIVE' | 'VERY_ACTIVE';
export type Goal = 'LOSE_WEIGHT' | 'MAINTAIN' | 'GAIN_MASS';
export type Allergen =
  | 'GLUTEN' | 'LACTOSE' | 'NUTS' | 'PEANUTS' | 'EGGS' | 'FISH'
  | 'SHELLFISH' | 'SOY' | 'SESAME' | 'CELERY' | 'MUSTARD';
export type IngredientCategory =
  | 'MEAT' | 'FISH' | 'DAIRY' | 'VEGETABLE' | 'FRUIT' | 'GRAIN' | 'SPICE' | 'OIL' | 'ALCOHOL' | 'OTHER';
export type Cuisine =
  | 'RUSSIAN' | 'GREEK' | 'ITALIAN' | 'FRENCH' | 'JAPANESE' | 'ASIAN'
  | 'MEXICAN' | 'AMERICAN' | 'MEDITERRANEAN' | 'OTHER';

export const SEXES: Sex[] = ['MALE', 'FEMALE'];
export const ACTIVITY_LEVELS: ActivityLevel[] = ['SEDENTARY', 'LIGHT', 'MODERATE', 'ACTIVE', 'VERY_ACTIVE'];
export const GOALS: Goal[] = ['LOSE_WEIGHT', 'MAINTAIN', 'GAIN_MASS'];
export const ALLERGENS: Allergen[] = [
  'GLUTEN', 'LACTOSE', 'NUTS', 'PEANUTS', 'EGGS', 'FISH', 'SHELLFISH', 'SOY', 'SESAME', 'CELERY', 'MUSTARD',
];

export interface TokenResponse {
  accessToken: string;
  tokenType: string;
  expiresInSeconds: number;
}

export interface UserResponse {
  id: string;
  email: string;
  locale: string;
}

export interface ProfileRequest {
  sex: Sex;
  birthDate: string;
  heightCm: number;
  weightKg: number;
  activityLevel: ActivityLevel;
  goal: Goal;
}

export interface ProfileResponse extends ProfileRequest {
  ageYears: number;
}

export interface Macros {
  kcal: number;
  protein: number;
  fat: number;
  carbs: number;
}

export interface DailyTargetResponse extends Macros {
  manual: boolean;
}

export type WineTier = 'ECONOMY' | 'STANDARD' | 'PREMIUM';

export interface PreferencesResponse {
  cuisines: Cuisine[];
  mealsPerDay: number;
  maxStores: number;
  visitPenaltyEur: number;
  wineTier?: WineTier;
}

export type PreferencesRequest = PreferencesResponse;

// catalog
export interface LocalizedCode {
  code: string;
  name: string;
}

export interface IngredientRef {
  id: string;
  code: string;
  name: string;
}

export interface PageResponse<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface PortionNutrition extends Macros {
  fiber: number | null;
}

export type Difficulty = 'EASY' | 'MEDIUM' | 'HARD';

export interface RecipeSummary {
  id: string;
  code: string;
  locale: string;
  title: string;
  cuisine: LocalizedCode | null;
  category: LocalizedCode | null;
  cookTimeMin: number | null;
  difficulty: Difficulty | null;
  servings: number;
  imageUrl: string | null;
  photoCredit?: {
    title: string;
    page: string;
    author: string;
    license: string;
    licenseUrl: string;
    provider: string;
  } | null;
  nutrition: PortionNutrition | null;
  tags: LocalizedCode[];
  status: string;
}

export interface RecipeIngredientView {
  ingredientCode: string | null;
  name: string;
  quantity: number | null;
  unit: string | null;
  grams: number | null;
  toTaste: boolean;
  staple: boolean;
  originalText: string;
}

export interface RecipeStepView {
  number: number;
  text: string;
  durationMin: number | null;
  imageUrl: string | null;
}

export interface RecipeDetails extends RecipeSummary {
  description: string | null;
  sourceKcal: number | null;
  equipment: LocalizedCode[];
  allergens: Allergen[];
  source: string;
  sourceUrl: string | null;
  duplicateOf: string | null;
  ingredients: RecipeIngredientView[];
  steps: RecipeStepView[];
}

export interface CatalogReferences {
  cuisines: LocalizedCode[];
  mealCategories: LocalizedCode[];
  tags: LocalizedCode[];
  equipment: LocalizedCode[];
  ingredientCategories: LocalizedCode[];
}

export interface RecipeSearchParams {
  q?: string;
  cuisine?: string;
  category?: string;
  tag?: string[];
  maxCookTime?: number;
  page?: number;
  size?: number;
}

// planning
export type MealPlanStatus = 'DRAFT' | 'CONFIRMED';
export type MealSlot = 'BREAKFAST' | 'LUNCH' | 'DINNER' | 'SNACK';

export interface GenerateMealPlanRequest {
  days: number;
  startDate?: string;
  mealsPerDay?: number;
  target?: Macros;
  budgetEur?: number;
  cuisines?: Cuisine[];
}

export interface MealPlanSummary {
  id: string;
  status: MealPlanStatus;
  startDate: string;
  days: number;
  mealsPerDay: number;
  createdAt: string;
  confirmedAt: string | null;
}

export interface SlotView {
  mealNo: number;
  slot: MealSlot;
  kcalShare: number;
}

export interface PlannedMealResponse {
  mealNo: number;
  slot: MealSlot;
  portionMultiplier: number;
  nutrition: Macros;
  costEur: number | null;
  recipe: RecipeSummary;
}

export interface VariantResponse {
  dayNo: number;
  variantNo: number;
  manual: boolean;
  selected: boolean;
  score: number | null;
  withinTolerance: boolean;
  totals: Macros;
  remaining: Macros;
  estCostEur: number | null;
  meals: PlannedMealResponse[];
}

export interface DayResponse {
  dayNo: number;
  date: string;
  variants: VariantResponse[];
}

export interface MealPlanResponse {
  id: string;
  status: MealPlanStatus;
  startDate: string;
  days: number;
  mealsPerDay: number;
  target: Macros;
  budgetEur: number | null;
  cuisines: Cuisine[];
  slots: SlotView[];
  dayPlans: DayResponse[];
  selectedCostEur: number | null;
  remainingBudgetEur: number | null;
  createdAt: string;
  confirmedAt: string | null;
}

export interface AlternativeResponse {
  portionMultiplier: number;
  nutrition: Macros;
  costEur: number | null;
  distance: number;
  recipe: RecipeSummary;
}

// shopping
export type ShoppingUnit = 'G' | 'KG' | 'ML' | 'L' | 'PCS';

export interface ShoppingListSummary {
  id: string;
  mealPlanId: string;
  startDate: string;
  days: number;
  createdAt: string;
}

export interface ShoppingItemResponse {
  id: string;
  ingredientCode: string | null;
  name: string;
  category: IngredientCategory | null;
  quantity: number | null;
  unit: ShoppingUnit | null;
  grams: number | null;
  amountIncomplete: boolean;
  staple: boolean;
  include: boolean;
}

export interface ShoppingListResponse extends ShoppingListSummary {
  items: ShoppingItemResponse[];
  staples: ShoppingItemResponse[];
}

// optimization
export interface ProductOption {
  productId: string;
  productName: string;
  packGrams: number | null;
  packMl: number | null;
  packPrice: number;
  packs: number;
  cost: number;
  wineTier: WineTier | null;
  pricePer750Ml: number | null;
}

export interface CartLineResponse {
  packMl?: number | null;
  neededMl?: number | null;
  remainingMl?: number | null;
  usedCost?: number | null;
  alternatives?: ProductOption[];
  shoppingItemId: string;
  itemName: string;
  grams: number | null;
  productId: string;
  productName: string;
  packGrams: number | null;
  packs: number;
  packPrice: number;
  cost: number;
  url: string | null;
}

export interface StoreCartResponse {
  storeCode: string;
  storeName: string;
  online: boolean;
  goods: number;
  storeCost: number;
  feesExcluded: boolean;
  lines: CartLineResponse[];
}

export interface MissingItemResponse {
  shoppingItemId: string;
  name: string;
  grams: number | null;
  reason: 'UNMATCHED' | 'NO_OFFER' | 'UNKNOWN_PACK' | 'MINIMUM_ORDER' | 'OTHER_STORES';
  stores: string[];
}

export interface CartOptionResponse {
  total: number;
  goods: number;
  storeCosts: number;
  savings: number | null;
  stores: StoreCartResponse[];
  missing: MissingItemResponse[];
}

export interface CartOptionsResponse {
  selections?: { shoppingItemId: string; itemName: string; productId: string; available: boolean }[];
  shoppingListId: string;
  maxStores: number;
  searchLimited: boolean;
  options: CartOptionResponse[];
  comparison: CartOptionResponse[];
  missing: MissingItemResponse[];
}

// pricing (admin moderation)
export type MatchStatus = 'AUTO' | 'PENDING' | 'CONFIRMED' | 'REJECTED';
export const MATCH_STATUSES: MatchStatus[] = ['PENDING', 'AUTO', 'CONFIRMED', 'REJECTED'];

export interface ProductMatchView {
  id: string;
  storeCode: string;
  externalId: string;
  nameOriginal: string;
  nameEn: string | null;
  brand: string | null;
  category: string | null;
  url: string | null;
  packQty: number | null;
  packUnit: string | null;
  regularPrice: number | null;
  promoPrice: number | null;
  promoLabel: string | null;
  promoUntil: string | null;
  effectivePrice: number | null;
  ingredientCode: string | null;
  ingredientName: string | null;
  recipeCount: number | null;
  confidence: number | null;
  status: MatchStatus;
}
