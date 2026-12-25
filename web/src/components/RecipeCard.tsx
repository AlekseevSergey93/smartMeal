import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import type { RecipeSummary } from '../api/types';
import { MacroLine } from './ui';
import { PhotoCredit } from './PhotoCredit';

/** Recipe tile of the catalog, the menu and the replacement list; actions go to `footer`. */
export function RecipeCard({ recipe, footer, children }: {
  recipe: RecipeSummary;
  footer?: ReactNode;
  children?: ReactNode;
}) {
  const { t } = useTranslation();
  return (
    <article className="recipe-card">
      <Link to={`/recipes/${recipe.id}`} className="thumb">
        {recipe.imageUrl ? <img src={recipe.imageUrl} alt="" loading="lazy" /> : <span className="no-photo" />}
      </Link>
      <div className="body">
        <Link to={`/recipes/${recipe.id}`} className="title">{recipe.title}</Link>
        <PhotoCredit recipe={recipe} />
        <div className="muted small">
          {[recipe.cuisine?.name, recipe.category?.name,
            recipe.cookTimeMin ? `${recipe.cookTimeMin} ${t('common.min')}` : null]
            .filter(Boolean).join(' · ')}
        </div>
        {children ?? <MacroLine value={recipe.nutrition} compact />}
        {footer && <div className="row">{footer}</div>}
      </div>
    </article>
  );
}
