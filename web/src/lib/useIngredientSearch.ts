import { useEffect, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { catalogApi } from '../api/endpoints';
import type { IngredientRef } from '../api/types';

export function useIngredientSearch(query: string) {
  const { i18n } = useTranslation();
  const [found, setFound] = useState<IngredientRef[]>([]);

  // Debounced search: one request after the user stops typing.
  useEffect(() => {
    const q = query.trim();
    setFound([]);
    if (q.length < 2) return;
    let active = true;
    const timer = setTimeout(() => {
      catalogApi.searchIngredients(q)
        .then((page) => active && setFound(page.content))
        .catch(() => active && setFound([]));
    }, 300);
    return () => {
      active = false;
      clearTimeout(timer);
    };
  }, [query, i18n.language]);

  return found;
}
