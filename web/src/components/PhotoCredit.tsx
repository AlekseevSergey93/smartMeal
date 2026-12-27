import { useTranslation } from 'react-i18next';
import type { RecipeSummary } from '../api/types';

export function PhotoCredit({ recipe, detailed = false }: { recipe: Pick<RecipeSummary, 'imageUrl' | 'photoCredit'>; detailed?: boolean }) {
  const { t } = useTranslation();
  const credit = recipe.photoCredit;
  if (!recipe.imageUrl || !credit) return null;
  return (
    <div className="photo-credit muted small">
      {t('recipe.illustration')} ·{' '}
      <a href={credit.page} target="_blank" rel="noopener noreferrer" title={credit.title}>
        {credit.author}
      </a> ·{' '}
      <a href={credit.licenseUrl} target="_blank" rel="noopener noreferrer">{credit.license}</a>
      {detailed && <> · {credit.title.replace(/^File:/, '')} · {t('recipe.photoChanges')}</>}
      {detailed && credit.provider === 'Openverse' && <div>{t('recipe.openverse')}</div>}
    </div>
  );
}
