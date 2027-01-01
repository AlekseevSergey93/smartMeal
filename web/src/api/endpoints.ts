import { request } from './client';
import type {
  AlternativeResponse,
  Allergen,
  CartOptionsResponse,
  CatalogReferences,
  DailyTargetResponse,
  GenerateMealPlanRequest,
  IngredientCategory,
  IngredientRef,
  Macros,
  MealPlanResponse,
  MatchStatus,
  MealPlanSummary,
  PageResponse,
  PreferencesRequest,
  PreferencesResponse,
  ProductMatchView,
  ProfileRequest,
  ProfileResponse,
  RecipeDetails,
  RecipeIngredientView,
  RecipeSearchParams,
  RecipeSummary,
  ShoppingListResponse,
  ShoppingListSummary,
  TokenResponse,
  UserResponse,
  VariantResponse,
} from './types';

export const authApi = {
  register: (email: string, password: string, locale: string) =>
    request<UserResponse>('POST', '/users', { email, password, locale }),
  login: (email: string, password: string) => request<TokenResponse>('POST', '/auth/login', { email, password }),
  /** Revokes the refresh token (cookie) on the server and clears it. */
  logout: () => request<void>('POST', '/auth/logout'),
};

export const meApi = {
  get: () => request<UserResponse>('GET', '/me'),
  changeLocale: (locale: string) => request<UserResponse>('PUT', '/me/locale', { locale }),
  profile: () => request<ProfileResponse>('GET', '/me/profile'),
  updateProfile: (profile: ProfileRequest) => request<ProfileResponse>('PUT', '/me/profile', profile),
  dailyTarget: () => request<DailyTargetResponse>('GET', '/me/daily-target'),
  overrideDailyTarget: (target: Macros) => request<DailyTargetResponse>('PUT', '/me/daily-target', target),
  resetDailyTarget: () => request<void>('DELETE', '/me/daily-target/override'),
  allergies: () => request<{ allergens: Allergen[] }>('GET', '/me/allergies'),
  replaceAllergies: (allergens: Allergen[]) =>
    request<{ allergens: Allergen[] }>('PUT', '/me/allergies', { allergens }),
  excludedIngredients: () => request<IngredientRef[]>('GET', '/me/excluded-ingredients'),
  replaceExcludedIngredients: (ingredientCodes: string[]) =>
    request<IngredientRef[]>('PUT', '/me/excluded-ingredients', { ingredientCodes }),
  excludedCategories: () => request<{ categories: IngredientCategory[] }>('GET', '/me/excluded-ingredient-categories'),
  replaceExcludedCategories: (categories: IngredientCategory[]) =>
    request<{ categories: IngredientCategory[] }>('PUT', '/me/excluded-ingredient-categories', { categories }),
  preferences: () => request<PreferencesResponse>('GET', '/me/preferences'),
  updatePreferences: (preferences: PreferencesRequest) =>
    request<PreferencesResponse>('PUT', '/me/preferences', preferences),
};

export const catalogApi = {
  search: (params: RecipeSearchParams) =>
    request<PageResponse<RecipeSummary>>('GET', '/recipes', undefined, { ...params }),
  get: (id: string) => request<RecipeDetails>('GET', `/recipes/${id}`),
  ingredients: (id: string, servings: number) =>
    request<RecipeIngredientView[]>('GET', `/recipes/${id}/ingredients`, undefined, { servings }),
  references: () => request<CatalogReferences>('GET', '/catalog/references'),
  searchIngredients: (q: string) =>
    request<PageResponse<IngredientRef>>('GET', '/ingredients', undefined, { q, size: 10 }),
};

const meal = (planId: string, dayNo: number, variantNo: number, mealNo: number) =>
  `/meal-plans/${planId}/days/${dayNo}/variants/${variantNo}/meals/${mealNo}`;

export const planApi = {
  generate: (body: GenerateMealPlanRequest) => request<MealPlanResponse>('POST', '/meal-plans', body),
  list: () => request<MealPlanSummary[]>('GET', '/meal-plans'),
  get: (planId: string) => request<MealPlanResponse>('GET', `/meal-plans/${planId}`),
  selectVariant: (planId: string, dayNo: number, variantNo: number) =>
    request<MealPlanResponse>('PUT', `/meal-plans/${planId}/days/${dayNo}/selected-variant`, { variantNo }),
  addManualVariant: (planId: string, dayNo: number) =>
    request<VariantResponse>('POST', `/meal-plans/${planId}/days/${dayNo}/variants`),
  alternatives: (planId: string, dayNo: number, variantNo: number, mealNo: number, limit = 12) =>
    request<AlternativeResponse[]>('GET', `${meal(planId, dayNo, variantNo, mealNo)}/alternatives`, undefined, {
      limit,
    }),
  setMeal: (planId: string, dayNo: number, variantNo: number, mealNo: number, recipeId: string,
            portionMultiplier?: number) =>
    request<VariantResponse>('PUT', meal(planId, dayNo, variantNo, mealNo), { recipeId, portionMultiplier }),
  removeMeal: (planId: string, dayNo: number, variantNo: number, mealNo: number) =>
    request<VariantResponse>('DELETE', meal(planId, dayNo, variantNo, mealNo)),
  confirm: (planId: string) => request<MealPlanResponse>('POST', `/meal-plans/${planId}/confirm`),
};

export const shoppingApi = {
  list: (mealPlanId?: string) =>
    request<ShoppingListSummary[]>('GET', '/shopping-lists', undefined, { mealPlanId }),
  get: (listId: string) => request<ShoppingListResponse>('GET', `/shopping-lists/${listId}`),
  setInclude: (listId: string, itemId: string, include: boolean) =>
    request<ShoppingListResponse>('PATCH', `/shopping-lists/${listId}/items/${itemId}`, { include }),
  chooseProduct: (listId: string, itemId: string, productId: string | null) =>
    request<CartOptionsResponse>('PUT', `/shopping-lists/${listId}/items/${itemId}/product`, { productId }),
  cartOptions: (listId: string) => request<CartOptionsResponse>('GET', `/shopping-lists/${listId}/cart-options`),
};

export const adminApi = {
  matches: (status: MatchStatus, page: number) =>
    request<PageResponse<ProductMatchView>>('GET', '/admin/pricing/matches', undefined, { status, page, size: 50 }),
  decide: (productId: string, status: 'CONFIRMED' | 'REJECTED', ingredientCode?: string) =>
    request<ProductMatchView>('PUT', `/admin/pricing/matches/${productId}`, { status, ingredientCode }),
};
