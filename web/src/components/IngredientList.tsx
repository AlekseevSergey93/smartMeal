import { useTranslation } from 'react-i18next';
import type { TFunction } from 'i18next';
import type { RecipeIngredientView } from '../api/types';
import { formatNumber, unitLabel } from '../lib/format';

export function amount(i: RecipeIngredientView, t: TFunction) {
  return i.toTaste ? t('recipe.toTaste') : [
    i.quantity !== null ? formatNumber(i.quantity, 2) : null,
    i.unit ? unitLabel(t, i.unit) : null,
    i.grams !== null && i.unit !== 'G' ? `(${t('macros.grams', { value: formatNumber(i.grams) })})` : null,
  ].filter(Boolean).join(' ');
}

export function IngredientList({ items }: { items: RecipeIngredientView[] }) {
  const { t } = useTranslation();
  return (
    <ul className="ingredients">
      {items.map((i, index) => (
        <li key={`${i.ingredientCode ?? i.originalText}-${index}`}>
          <span>{i.name}</span>
          <span className="muted">
            {amount(i, t)}
            {i.staple && <span className="chip small">{t('recipe.staple')}</span>}
          </span>
        </li>
      ))}
    </ul>
  );
}
