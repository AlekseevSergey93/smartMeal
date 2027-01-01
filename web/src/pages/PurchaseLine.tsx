import { useTranslation } from 'react-i18next';
import type { CartLineResponse } from '../api/types';
import { formatEur, formatNumber } from '../lib/format';

interface Props {
  line: CartLineResponse;
  busy: boolean;
  onChoose(itemId: string, productId: string | null): void;
}

export function PurchaseLine({ line, busy, onChoose }: Props) {
  const { t } = useTranslation();
  const alternatives = line.alternatives ?? [];
  const ml = (amount: number) => `${formatNumber(amount, 2)} ${t('enums.unit.ML')}`;
  function pack(product: Pick<CartLineResponse, 'packs' | 'packMl' | 'packGrams' | 'packPrice'>) {
    const quantity = product.packMl != null ? ml(product.packMl)
      : product.packGrams != null ? t('macros.grams', { value: formatNumber(product.packGrams, 2) })
        : formatEur(product.packPrice);
    return t('shopping.packs', { count: product.packs, pack: quantity });
  }

  return (
    <li className="purchase-line">
      <div className="row">
        <span className="grow">
          <b>{line.itemName}</b>
          <small className="muted"> — {line.productName}</small>
        </span>
        <span className="muted small">{pack(line)}</span>
        <b>{formatEur(line.cost)}</b>
        {line.url && <a href={line.url} target="_blank" rel="noreferrer">{t('shopping.link')}</a>}
      </div>
      {line.neededMl != null && line.remainingMl != null && (
        <div className="muted small">
          {t('shopping.consumption', { amount: ml(line.neededMl), price: formatEur(line.usedCost) })}
          {' · '}{t('shopping.leftover', { amount: ml(line.remainingMl) })}
        </div>
      )}
      {alternatives.length > 1 && (
        <details className="alternatives">
          <summary>
            {t('shopping.chooseProduct')}
            <small className="muted"> · {t('shopping.productCount', { count: alternatives.length })}</small>
          </summary>
          <fieldset disabled={busy}>
            <legend>{line.itemName}</legend>
            {alternatives.map(product => (
              <label className="inline product-option" key={product.productId}>
                <input type="radio" name={line.shoppingItemId} value={product.productId}
                       checked={product.productId === line.productId}
                       onChange={() => onChoose(line.shoppingItemId, product.productId)} />
                <span className="grow">
                  {product.productName}
                  <small className="muted">
                    {pack(product)}
                    {product.packs > 1 && ` · ${formatEur(product.packPrice)}`}
                    {product.wineTier && ` · ${t(`profile.wineTiers.${product.wineTier}`)}`}
                    {product.pricePer750Ml != null && ` · ${t('shopping.perBottle', { price: formatEur(product.pricePer750Ml) })}`}
                  </small>
                </span>
                <b>{formatEur(product.cost)}</b>
              </label>
            ))}
          </fieldset>
        </details>
      )}
    </li>
  );
}
